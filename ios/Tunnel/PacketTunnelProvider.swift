import Foundation
import HevSocks5Tunnel
import NetworkExtension
import Zedcore

final class PacketTunnelProvider: NEPacketTunnelProvider {
    private var request: TunnelRequest?
    private var core: Libv2rayCoreController?
    private var carrier: TunnelEngine?
    private var engine: TunnelEngine?
    private var singBox: SingBoxEngine?
    private var hevThread: Thread?
    private let queue = DispatchQueue(label: "zedsecure.tunnel")

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        let request: TunnelRequest
        do {
            request = try JSONDecoder().decode(TunnelRequest.self, from: Data(contentsOf: AppGroup.requestURL))
        } catch {
            completionHandler(TunnelError.message("Cannot read tunnel request: \(error.localizedDescription)"))
            return
        }
        self.request = request
        ZediosLimitMemory(Int64(Limits.goMemoryBytes), Limits.goGcPercent)
        Libv2rayInitCoreEnv(request.assetsDir, "")
        try? FileManager.default.createDirectory(atPath: request.stateDir, withIntermediateDirectories: true)

        if request.engine == EngineName.singbox {
            queue.async {
                do {
                    let engine = SingBoxEngine(provider: self)
                    self.singBox = engine
                    try engine.start(config: request.engineConfig)
                    completionHandler(nil)
                } catch {
                    self.shutdown()
                    completionHandler(error)
                }
            }
            return
        }

        setTunnelNetworkSettings(networkSettings(for: request)) { error in
            if let error {
                completionHandler(error)
                return
            }
            self.queue.async {
                do {
                    try self.launch(request)
                    completionHandler(nil)
                } catch {
                    self.shutdown()
                    completionHandler(error)
                }
            }
        }
    }

    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        queue.async {
            self.shutdown()
            completionHandler()
        }
    }

    override func handleAppMessage(_ messageData: Data, completionHandler: ((Data?) -> Void)?) {
        guard String(data: messageData, encoding: .utf8) == TunnelMessage.stats else {
            completionHandler?(nil)
            return
        }
        if let singBox {
            let totals = singBox.totals
            completionHandler?(Data("\(totals.up),\(totals.down)".utf8))
            return
        }
        var txPackets = 0
        var txBytes = 0
        var rxPackets = 0
        var rxBytes = 0
        hev_socks5_tunnel_stats(&txPackets, &txBytes, &rxPackets, &rxBytes)
        completionHandler?(Data("\(txBytes),\(rxBytes)".utf8))
    }

    func engineStopped(_ reason: String) {
        queue.async {
            self.shutdown()
            self.cancelTunnelWithError(TunnelError.message(reason))
        }
    }

    private func launch(_ request: TunnelRequest) throws {
        if let stage = request.carrier {
            let carrier = try TunnelEngine.make(for: stage)
            self.carrier = carrier
            try carrier.start()
        }
        if request.engine != EngineName.xray {
            let engine = try TunnelEngine.make(for: request.engineStage)
            self.engine = engine
            try engine.start()
        }
        guard let core = Libv2rayNewCoreController(nil) else { throw TunnelError.message("Xray core init failed") }
        try core.startLoop(request.xray, tunFd: 0)
        self.core = core
        guard let fd = PacketTunnelProvider.tunnelDescriptor() else {
            throw TunnelError.message("utun interface not found")
        }
        startHev(config: hevConfig(for: request), fd: fd)
    }

    private func shutdown() {
        if hevThread != nil {
            hev_socks5_tunnel_quit()
            hevThread = nil
        }
        if let core {
            try? core.stopLoop()
            self.core = nil
        }
        engine?.stop()
        engine = nil
        carrier?.stop()
        carrier = nil
        singBox?.stop()
        singBox = nil
        ZediosFreeMemory()
    }

    private func startHev(config: String, fd: Int32) {
        let thread = Thread {
            let bytes = Array(config.utf8)
            bytes.withUnsafeBufferPointer { buffer in
                _ = hev_socks5_tunnel_main_from_str(buffer.baseAddress, UInt32(buffer.count), fd)
            }
        }
        thread.name = "hev"
        thread.stackSize = 512 * 1024
        hevThread = thread
        thread.start()
    }

    private func hevConfig(for request: TunnelRequest) -> String {
        var lines = [
            "tunnel:",
            "  mtu: \(request.mtu)",
            "  ipv4: \(request.ipv4Hev)",
        ]
        if request.ipv6 { lines.append("  ipv6: '\(request.ipv6Hev)'") }
        lines += [
            "socks5:",
            "  port: \(request.socksPort)",
            "  address: 127.0.0.1",
            "  udp: '\(request.udpOverTcp ? "tcp" : "udp")'",
            "  username: '\(request.socksUser)'",
            "  password: '\(request.socksPass)'",
            "misc:",
            "  task-stack-size: \(Limits.hevTaskStack)",
            "  tcp-buffer-size: \(Limits.hevTcpBuffer)",
            "  udp-recv-buffer-size: \(Limits.hevUdpBuffer)",
            "  log-level: \(["debug", "info", "warn", "error"].contains(request.hevLogLevel) ? request.hevLogLevel : "warn")",
        ]
        return lines.joined(separator: "\n") + "\n"
    }

    private func networkSettings(for request: TunnelRequest) -> NEPacketTunnelNetworkSettings {
        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: "127.0.0.1")
        settings.mtu = NSNumber(value: request.mtu)
        let ipv4 = NEIPv4Settings(addresses: [request.ipv4Address], subnetMasks: ["255.255.255.252"])
        ipv4.includedRoutes = [NEIPv4Route.default()]
        if request.bypassLan {
            ipv4.excludedRoutes = [
                NEIPv4Route(destinationAddress: "10.0.0.0", subnetMask: "255.0.0.0"),
                NEIPv4Route(destinationAddress: "172.16.0.0", subnetMask: "255.240.0.0"),
                NEIPv4Route(destinationAddress: "192.168.0.0", subnetMask: "255.255.0.0"),
                NEIPv4Route(destinationAddress: "169.254.0.0", subnetMask: "255.255.0.0"),
                NEIPv4Route(destinationAddress: "224.0.0.0", subnetMask: "240.0.0.0"),
            ]
        }
        settings.ipv4Settings = ipv4
        if request.ipv6 {
            let ipv6 = NEIPv6Settings(addresses: [request.ipv6Address], networkPrefixLengths: [126])
            ipv6.includedRoutes = [NEIPv6Route.default()]
            if request.bypassLan {
                ipv6.excludedRoutes = [
                    NEIPv6Route(destinationAddress: "fe80::", networkPrefixLength: 10),
                    NEIPv6Route(destinationAddress: "fc00::", networkPrefixLength: 7),
                ]
            }
            settings.ipv6Settings = ipv6
        }
        let servers = request.dns.isEmpty ? ["1.1.1.1", "8.8.8.8"] : request.dns
        let dns = NEDNSSettings(servers: servers)
        dns.matchDomains = [""]
        settings.dnsSettings = dns
        return settings
    }

    static func tunnelDescriptor() -> Int32? {
        var info = ctl_info()
        withUnsafeMutablePointer(to: &info.ctl_name) {
            $0.withMemoryRebound(to: CChar.self, capacity: MemoryLayout.size(ofValue: $0.pointee)) {
                _ = strcpy($0, "com.apple.net.utun_control")
            }
        }
        for fd: Int32 in 0...1024 {
            var address = sockaddr_ctl()
            var result: Int32 = -1
            var length = socklen_t(MemoryLayout.size(ofValue: address))
            withUnsafeMutablePointer(to: &address) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    result = getpeername(fd, $0, &length)
                }
            }
            if result != 0 || address.sc_family != AF_SYSTEM { continue }
            if info.ctl_id == 0 {
                result = ioctl(fd, CTLIOCGINFO, &info)
                if result != 0 { continue }
            }
            if address.sc_id == info.ctl_id { return fd }
        }
        return nil
    }
}

enum Limits {
    static let goMemoryBytes = 30 * 1024 * 1024
    static let goGcPercent = 50
    static let hevTaskStack = 24576
    static let hevTcpBuffer = 65536
    static let hevUdpBuffer = 131072
}

enum TunnelError: LocalizedError {
    case message(String)

    var errorDescription: String? {
        switch self {
        case .message(let text): return text
        }
    }
}
