import Foundation
import Tor
import Zedcore

enum EngineName {
    static let xray = "xray"
    static let tor = "tor"
    static let psiphon = "psiphon"
    static let dnstt = "dnstt"
    static let masterdns = "masterdns"
    static let singbox = "singbox"
}

class TunnelEngine {
    let stage: TunnelStage

    init(stage: TunnelStage) {
        self.stage = stage
    }

    func start() throws {}

    func stop() {}

    static func make(for stage: TunnelStage) throws -> TunnelEngine {
        switch stage.engine {
        case EngineName.xray: return XrayEngine(stage: stage)
        case EngineName.tor: return TorEngine(stage: stage)
        case EngineName.psiphon: return PsiphonEngine(stage: stage)
        case EngineName.dnstt: return DnsttEngine(stage: stage)
        case EngineName.masterdns: return MasterDnsEngine(stage: stage)
        default: throw TunnelError.message("Unknown engine \(stage.engine)")
        }
    }

    func wait(seconds: Double, _ ready: () -> Bool, failure: () -> String? = { nil }) throws {
        let deadline = Date().addingTimeInterval(seconds)
        while Date() < deadline {
            if ready() { return }
            if let reason = failure() { throw TunnelError.message(reason) }
            Thread.sleep(forTimeInterval: 0.25)
        }
        throw TunnelError.message("\(stage.engine) not ready after \(Int(seconds)) s")
    }

    static func listening(port: Int) -> Bool {
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else { return false }
        defer { close(fd) }
        var address = sockaddr_in()
        address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = in_port_t(UInt16(port).bigEndian)
        address.sin_addr.s_addr = inet_addr("127.0.0.1")
        let result = withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                connect(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        return result == 0
    }
}

final class XrayEngine: TunnelEngine {
    private var core: Libv2rayCoreController?

    override func start() throws {
        guard let core = Libv2rayNewCoreController(nil) else { throw TunnelError.message("Xray carrier init failed") }
        try core.startLoop(stage.config, tunFd: 0)
        self.core = core
        try wait(seconds: 15, { TunnelEngine.listening(port: stage.port) })
    }

    override func stop() {
        try? core?.stopLoop()
        core = nil
    }
}

final class TorEngine: TunnelEngine {
    private var arguments: [UnsafeMutablePointer<CChar>?] = []
    private var control: Int32 = -1
    private var thread: Thread?
    private var transports = false

    private var torDirectory: String { AppGroup.container.appendingPathComponent("tor").path }
    private var logPath: String { torDirectory + "/tor.log" }

    override func start() throws {
        var torrc = stage.config
        if torrc.contains("%TOR_TRANSPORTS%") {
            ZediosSetTransportUpstream(stage.upstream > 0 ? "127.0.0.1:\(stage.upstream)" : "")
            var error: NSError?
            let ports = ZediosStartTransports(torDirectory + "/pt", &error)
            if let error { throw error }
            transports = true
            let map = (try? JSONSerialization.jsonObject(with: Data(ports.utf8))) as? [String: Int] ?? [:]
            let lines = map.keys.sorted().compactMap { name in map[name].map { "ClientTransportPlugin \(name) socks5 127.0.0.1:\($0)" } }
            torrc = torrc.replacingOccurrences(of: "%TOR_TRANSPORTS%", with: lines.joined(separator: "\n"))
        }
        let resources = Bundle.allFrameworks.first { $0.bundlePath.hasSuffix("/Tor.framework") }
        torrc = torrc
            .replacingOccurrences(of: "%TOR_GEOIP6%", with: resources?.path(forResource: "geoip6", ofType: nil) ?? "")
            .replacingOccurrences(of: "%TOR_GEOIP%", with: resources?.path(forResource: "geoip", ofType: nil) ?? "")
        let torrcPath = torDirectory + "/torrc"
        try? FileManager.default.createDirectory(atPath: torDirectory + "/data", withIntermediateDirectories: true)
        try? FileManager.default.removeItem(atPath: logPath)
        try torrc.write(toFile: torrcPath, atomically: true, encoding: .utf8)

        guard let configuration = tor_main_configuration_new() else { throw TunnelError.message("Tor init failed") }
        control = tor_main_configuration_setup_control_socket(configuration)
        let command: [String] = ["tor", "-f", torrcPath, "--ignore-missing-torrc"]
        arguments = command.map { strdup($0) }
        arguments.withUnsafeMutableBufferPointer { buffer in
            _ = tor_main_configuration_set_command_line(configuration, Int32(buffer.count), buffer.baseAddress)
        }
        let thread = Thread {
            _ = tor_run_main(configuration)
            tor_main_configuration_free(configuration)
        }
        thread.name = "tor"
        thread.stackSize = 1024 * 1024
        self.thread = thread
        thread.start()

        try wait(seconds: 180, {
            (try? String(contentsOfFile: logPath, encoding: .utf8))?.contains("Bootstrapped 100%") == true
        }, failure: {
            guard let log = try? String(contentsOfFile: logPath, encoding: .utf8), log.contains("[err]") else { return nil }
            return "Tor stopped: " + (log.components(separatedBy: "\n").last { $0.contains("[err]") } ?? "")
        })
    }

    override func stop() {
        if control >= 0 {
            close(control)
            control = -1
        }
        if transports {
            ZediosStopTransports()
            ZediosSetTransportUpstream("")
            transports = false
        }
        thread = nil
    }
}

final class PsiphonEngine: TunnelEngine {
    private let provider = PsiphonProvider()

    override func start() throws {
        var error: NSError?
        guard PsiStart(stage.config, "", "", provider, false, false, false, &error) else {
            throw error ?? TunnelError.message("Psiphon start failed")
        }
        try wait(seconds: 120, { provider.connected }, failure: { provider.failure })
    }

    override func stop() {
        PsiStop()
    }
}

final class PsiphonProvider: NSObject, PsiPsiphonProviderProtocol {
    private let lock = NSLock()
    private var isConnected = false
    private var lastFailure: String?

    var connected: Bool {
        lock.lock()
        defer { lock.unlock() }
        return isConnected
    }

    var failure: String? {
        lock.lock()
        defer { lock.unlock() }
        return lastFailure
    }

    func notice(_ noticeJSON: String?) {
        guard let noticeJSON,
              let object = (try? JSONSerialization.jsonObject(with: Data(noticeJSON.utf8))) as? [String: Any],
              let type = object["noticeType"] as? String else { return }
        let data = object["data"] as? [String: Any] ?? [:]
        lock.lock()
        defer { lock.unlock() }
        switch type {
        case "Tunnels":
            if let count = data["count"] as? Int { isConnected = count > 0 }
        case "Exiting":
            lastFailure = "Psiphon stopped"
        default:
            break
        }
    }

    func hasNetworkConnectivity() -> Int {
        1
    }

    func getNetworkID() -> String {
        "VPN"
    }

    func iPv6Synthesize(_ IPv4Addr: String?) -> String {
        IPv4Addr ?? ""
    }

    func hasIPv6Route() -> Int {
        0
    }

    func bind(toDevice fileDescriptor: Int, error: NSErrorPointer) -> String {
        ""
    }

    func getDNSServersAsString() -> String {
        "1.1.1.1,8.8.8.8"
    }
}

final class DnsttEngine: TunnelEngine {
    private var session: ZeddnsSession?

    override func start() throws {
        var error: NSError?
        guard let session = ZeddnsOpen(stage.config, &error) else {
            throw error ?? TunnelError.message("DNS tunnel start failed")
        }
        self.session = session
        try wait(seconds: 30, { session.active() || TunnelEngine.listening(port: stage.port) }, failure: {
            let reason = session.failure()
            return reason.isEmpty ? nil : reason
        })
    }

    override func stop() {
        session?.close()
        session = nil
    }
}

final class MasterDnsEngine: TunnelEngine {
    override func start() throws {
        guard let data = stage.config.data(using: .utf8),
              let paths = (try? JSONSerialization.jsonObject(with: data)) as? [String: String],
              let config = paths["config"], let resolvers = paths["resolvers"], let log = paths["log"] else {
            throw TunnelError.message("MasterDNS config incomplete")
        }
        MasterdnsStop()
        var error: NSError?
        guard MasterdnsStart(config, resolvers, log, &error) else {
            throw error ?? TunnelError.message("MasterDNS start failed")
        }
        try wait(seconds: 120, { TunnelEngine.listening(port: stage.port) }, failure: {
            MasterdnsIsRunning() ? nil : "MasterDNS stopped"
        })
    }

    override func stop() {
        MasterdnsStop()
    }
}
