import Foundation
import Network
import NetworkExtension
import Zedcore

final class SingBoxEngine: NSObject {
    private weak var provider: PacketTunnelProvider?
    private var server: LibboxCommandServer?
    private var client: LibboxCommandClient?
    private var monitor: NWPathMonitor?
    private let monitorQueue = DispatchQueue(label: "zedsecure.singbox.path")
    private let lock = NSLock()
    private var upTotal: Int64 = 0
    private var downTotal: Int64 = 0
    private var stopping = false

    private static var prepared = false

    init(provider: PacketTunnelProvider) {
        self.provider = provider
        super.init()
    }

    var totals: (up: Int64, down: Int64) {
        lock.lock()
        defer { lock.unlock() }
        return (upTotal, downTotal)
    }

    func start(config: String) throws {
        try SingBoxEngine.prepare()
        var error: NSError?
        guard let server = LibboxNewCommandServer(self, self, &error) else {
            throw error ?? TunnelError.message("sing-box init failed")
        }
        self.server = server
        try server.start()
        try server.startOrReloadService(config, options: LibboxOverrideOptions())
        connectClient()
    }

    func stop() {
        stopping = true
        try? client?.disconnect()
        client = nil
        if let server {
            try? server.closeService()
            server.close()
        }
        server = nil
        monitor?.cancel()
        monitor = nil
    }

    private func connectClient() {
        let options = LibboxCommandClientOptions()
        options.addCommand(Int32(LibboxCommandStatus))
        options.statusInterval = 1_000_000_000
        guard let client = LibboxNewCommandClient(self, options) else { return }
        self.client = client
        let thread = Thread { try? client.connect() }
        thread.name = "sing-box-status"
        thread.start()
    }

    private static func prepare() throws {
        guard !prepared else { return }
        let base = AppGroup.container.appendingPathComponent("sing-box", isDirectory: true)
        let work = base.appendingPathComponent("work", isDirectory: true)
        let temp = FileManager.default.temporaryDirectory.appendingPathComponent("sing-box", isDirectory: true)
        try? FileManager.default.createDirectory(at: work, withIntermediateDirectories: true)
        try? FileManager.default.createDirectory(at: temp, withIntermediateDirectories: true)
        let options = LibboxSetupOptions()
        options.basePath = base.path
        options.workingPath = work.path
        options.tempPath = temp.path
        options.logMaxLines = 3000
        options.oomKillerEnabled = true
        options.oomMemoryLimit = Int64(Limits.goMemoryBytes)
        options.crashReportSource = "zedsecure"
        options.appVersion = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
        var error: NSError?
        guard LibboxSetup(options, &error) else {
            throw error ?? TunnelError.message("sing-box setup failed")
        }
        prepared = true
    }

    static func networkSettings(_ options: LibboxTunOptionsProtocol) throws -> NEPacketTunnelNetworkSettings {
        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: "127.0.0.1")
        settings.mtu = NSNumber(value: options.getMTU())

        var v4Addresses: [String] = []
        var v4Masks: [String] = []
        each(options.getInet4Address()) {
            v4Addresses.append($0.address())
            v4Masks.append($0.mask())
        }
        var v6Addresses: [String] = []
        var v6Prefixes: [NSNumber] = []
        each(options.getInet6Address()) {
            v6Addresses.append($0.address())
            v6Prefixes.append(NSNumber(value: $0.prefix()))
        }

        if !v4Addresses.isEmpty {
            let ipv4 = NEIPv4Settings(addresses: v4Addresses, subnetMasks: v4Masks)
            if options.getAutoRoute() {
                var included: [NEIPv4Route] = []
                each(options.getInet4RouteAddress()) {
                    included.append(NEIPv4Route(destinationAddress: $0.address(), subnetMask: $0.mask()))
                }
                ipv4.includedRoutes = included.isEmpty ? [NEIPv4Route.default()] : included
                var excluded: [NEIPv4Route] = []
                each(options.getInet4RouteExcludeAddress()) {
                    excluded.append(NEIPv4Route(destinationAddress: $0.address(), subnetMask: $0.mask()))
                }
                if !excluded.isEmpty { ipv4.excludedRoutes = excluded }
            }
            settings.ipv4Settings = ipv4
        }

        if !v6Addresses.isEmpty {
            let ipv6 = NEIPv6Settings(addresses: v6Addresses, networkPrefixLengths: v6Prefixes)
            if options.getAutoRoute() {
                var included: [NEIPv6Route] = []
                each(options.getInet6RouteAddress()) {
                    included.append(NEIPv6Route(destinationAddress: $0.address(), networkPrefixLength: NSNumber(value: $0.prefix())))
                }
                ipv6.includedRoutes = included.isEmpty ? [NEIPv6Route.default()] : included
                var excluded: [NEIPv6Route] = []
                each(options.getInet6RouteExcludeAddress()) {
                    excluded.append(NEIPv6Route(destinationAddress: $0.address(), networkPrefixLength: NSNumber(value: $0.prefix())))
                }
                if !excluded.isEmpty { ipv6.excludedRoutes = excluded }
            }
            settings.ipv6Settings = ipv6
        }

        if options.getAutoRoute() {
            let servers = strings(try options.getDNSServerAddress())
            if !servers.isEmpty {
                let dns = NEDNSSettings(servers: servers)
                dns.matchDomains = [""]
                dns.matchDomainsNoSearch = true
                settings.dnsSettings = dns
            }
        }

        if options.isHTTPProxyEnabled() {
            let proxy = NEProxySettings()
            let server = NEProxyServer(address: options.getHTTPProxyServer(), port: Int(options.getHTTPProxyServerPort()))
            proxy.httpServer = server
            proxy.httpsServer = server
            proxy.httpEnabled = true
            proxy.httpsEnabled = true
            let bypass = strings(options.getHTTPProxyBypassDomain())
            if !bypass.isEmpty { proxy.exceptionList = bypass }
            let match = strings(options.getHTTPProxyMatchDomain())
            if !match.isEmpty { proxy.matchDomains = match }
            settings.proxySettings = proxy
        }
        return settings
    }

    private static func each(_ iterator: LibboxRoutePrefixIteratorProtocol?, _ body: (LibboxRoutePrefix) -> Void) {
        guard let iterator else { return }
        while iterator.hasNext() {
            if let item = iterator.next() { body(item) }
        }
    }

    private static func strings(_ iterator: LibboxStringIteratorProtocol?) -> [String] {
        guard let iterator else { return [] }
        var out: [String] = []
        while iterator.hasNext() {
            let value = iterator.next()
            if !value.isEmpty { out.append(value) }
        }
        return out
    }

    private static func report(_ path: Network.NWPath, to listener: LibboxInterfaceUpdateListenerProtocol) {
        let physical = path.availableInterfaces.first { $0.type != .other } ?? path.availableInterfaces.first
        guard path.status != .unsatisfied, let interface = physical else {
            listener.updateDefaultInterface("", interfaceIndex: -1, isExpensive: false, isConstrained: false)
            return
        }
        listener.updateDefaultInterface(
            interface.name,
            interfaceIndex: Int32(interface.index),
            isExpensive: path.isExpensive,
            isConstrained: path.isConstrained
        )
    }

    private static func interfaceList() -> [LibboxNetworkInterface] {
        var head: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&head) == 0, let first = head else { return [] }
        defer { freeifaddrs(head) }
        var order: [String] = []
        var flags: [String: Int32] = [:]
        var addresses: [String: [String]] = [:]
        var cursor: UnsafeMutablePointer<ifaddrs>? = first
        while let entry = cursor {
            let name = String(cString: entry.pointee.ifa_name)
            if flags[name] == nil {
                order.append(name)
                flags[name] = Int32(bitPattern: entry.pointee.ifa_flags)
            }
            if let address = entry.pointee.ifa_addr, let text = cidr(address, entry.pointee.ifa_netmask) {
                addresses[name, default: []].append(text)
            }
            cursor = entry.pointee.ifa_next
        }
        return order.compactMap { name -> LibboxNetworkInterface? in
            guard !name.hasPrefix("utun"), !name.hasPrefix("lo"), let list = addresses[name], !list.isEmpty else { return nil }
            let item = LibboxNetworkInterface()
            item.name = name
            item.index = Int32(if_nametoindex(name))
            item.mtu = 1500
            item.flags = flags[name] ?? 0
            item.addresses = StringList(list)
            if name.hasPrefix("en") {
                item.type = LibboxInterfaceTypeWIFI
            } else if name.hasPrefix("pdp_ip") {
                item.type = LibboxInterfaceTypeCellular
            } else {
                item.type = LibboxInterfaceTypeOther
            }
            return item
        }
    }

    private static func cidr(_ address: UnsafeMutablePointer<sockaddr>, _ mask: UnsafeMutablePointer<sockaddr>?) -> String? {
        let family = Int32(address.pointee.sa_family)
        guard family == AF_INET || family == AF_INET6 else { return nil }
        var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
        let length = socklen_t(family == AF_INET ? MemoryLayout<sockaddr_in>.size : MemoryLayout<sockaddr_in6>.size)
        guard getnameinfo(address, length, &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 else { return nil }
        let text = String(cString: host).components(separatedBy: "%")[0]
        var bits = 0
        if let mask {
            if family == AF_INET {
                mask.withMemoryRebound(to: sockaddr_in.self, capacity: 1) {
                    bits = UInt32(bigEndian: $0.pointee.sin_addr.s_addr).nonzeroBitCount
                }
            } else {
                mask.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) {
                    var raw = $0.pointee.sin6_addr
                    bits = withUnsafeBytes(of: &raw) { $0.reduce(0) { $0 + $1.nonzeroBitCount } }
                }
            }
        } else {
            bits = family == AF_INET ? 32 : 128
        }
        return "\(text)/\(bits)"
    }
}

extension SingBoxEngine: LibboxPlatformInterfaceProtocol {
    func localDNSTransport() -> LibboxLocalDNSTransportProtocol? {
        nil
    }

    func usePlatformAutoDetectControl() -> Bool {
        true
    }

    func autoDetectControl(_ fd: Int32) throws {}

    func openTun(_ options: LibboxTunOptionsProtocol?, ret0_: UnsafeMutablePointer<Int32>?) throws {
        guard let options, let ret0_ else { throw TunnelError.message("openTun called without options") }
        guard let provider else { throw TunnelError.message("tunnel closing") }
        let settings = try SingBoxEngine.networkSettings(options)
        let done = DispatchSemaphore(value: 0)
        var applied: Error?
        provider.setTunnelNetworkSettings(settings) { error in
            applied = error
            done.signal()
        }
        done.wait()
        if let applied { throw applied }
        guard let fd = PacketTunnelProvider.tunnelDescriptor() else {
            throw TunnelError.message("utun interface not found")
        }
        ret0_.pointee = fd
    }

    func findConnectionOwner(
        _ ipProtocol: Int32,
        sourceAddress: String?,
        sourcePort: Int32,
        destinationAddress: String?,
        destinationPort: Int32
    ) throws -> LibboxConnectionOwner {
        throw TunnelError.message("connection owner lookup not supported on iOS")
    }

    func startDefaultInterfaceMonitor(_ listener: LibboxInterfaceUpdateListenerProtocol?) throws {
        guard let listener else { return }
        monitor?.cancel()
        let monitor = NWPathMonitor()
        self.monitor = monitor
        let first = DispatchSemaphore(value: 0)
        var reported = false
        monitor.pathUpdateHandler = { path in
            SingBoxEngine.report(path, to: listener)
            if !reported {
                reported = true
                first.signal()
            }
        }
        monitor.start(queue: monitorQueue)
        _ = first.wait(timeout: .now() + 2)
    }

    func closeDefaultInterfaceMonitor(_ listener: LibboxInterfaceUpdateListenerProtocol?) throws {
        monitor?.cancel()
        monitor = nil
    }

    func getInterfaces() throws -> LibboxNetworkInterfaceIteratorProtocol {
        InterfaceList(SingBoxEngine.interfaceList())
    }

    func underNetworkExtension() -> Bool {
        true
    }

    func underAppStore() -> Bool {
        true
    }

    func includeAllNetworks() -> Bool {
        false
    }

    func readWIFIState() -> LibboxWIFIState? {
        nil
    }

    func clearDNSCache() {}

    func send(_ notification: LibboxNotification?) throws {}

    func cancelNotification(_ identifier: String?, typeID: Int32) throws {}

    func startNeighborMonitor(_ listener: LibboxNeighborUpdateListenerProtocol?) throws {}

    func closeNeighborMonitor(_ listener: LibboxNeighborUpdateListenerProtocol?) throws {}

    func registerMyInterface(_ name: String?) {}

    func usePlatformShell() -> Bool {
        false
    }

    func checkPlatformShell() throws {
        throw TunnelError.message("shell not supported on iOS")
    }

    func openShellSession(
        _ user: LibboxPlatformUser?,
        command: String?,
        environ: LibboxStringIteratorProtocol?,
        term: String?,
        rows: Int32,
        cols: Int32
    ) throws -> LibboxShellSessionProtocol {
        throw TunnelError.message("shell not supported on iOS")
    }

    func lookupUser(_ username: String?) throws -> LibboxPlatformUser {
        throw TunnelError.message("user lookup not supported on iOS")
    }

    func lookupSFTPServer(_ error: NSErrorPointer) -> String {
        error?.pointee = TunnelError.message("SFTP server not supported on iOS") as NSError
        return ""
    }

    func readSystemSSHHostKey(_ error: NSErrorPointer) -> String {
        error?.pointee = TunnelError.message("SSH host key not available on iOS") as NSError
        return ""
    }

    func tailscaleHostname() -> String {
        "iphone"
    }

    func usePlatformBridge() -> Bool {
        false
    }

    func createBridge(_ options: LibboxBridgeOptions?) throws -> LibboxBridgeSessionProtocol {
        throw TunnelError.message("bridge not supported on iOS")
    }

    func usePlatformAutoRedirect() -> Bool {
        false
    }

    func createAutoRedirect(_ options: Data?, handler: LibboxAutoRedirectHandlerProtocol?) throws -> LibboxAutoRedirectSessionProtocol {
        throw TunnelError.message("auto-redirect not supported on iOS")
    }
}

extension SingBoxEngine: LibboxCommandServerHandlerProtocol {
    func serviceStop() throws {
        guard !stopping else { return }
        provider?.engineStopped("sing-box stopped")
    }

    func serviceReload() throws {}

    func getSystemProxyStatus() throws -> LibboxSystemProxyStatus {
        LibboxSystemProxyStatus()
    }

    func setSystemProxyEnabled(_ enabled: Bool) throws {}

    func triggerNativeCrash() throws {}

    func writeDebugMessage(_ message: String?) {}

    func connectSSHAgent(_ ret0_: UnsafeMutablePointer<Int32>?) throws {
        throw TunnelError.message("SSH agent not supported on iOS")
    }
}

extension SingBoxEngine: LibboxCommandClientHandlerProtocol {
    func connected() {}

    func disconnected(_ message: String?) {}

    func setDefaultLogLevel(_ level: Int32) {}

    func clearLogs() {}

    func writeLogs(_ messageList: LibboxLogIteratorProtocol?) {}

    func writeStatus(_ message: LibboxStatusMessage?) {
        guard let message else { return }
        lock.lock()
        upTotal = message.uplinkTotal
        downTotal = message.downlinkTotal
        lock.unlock()
    }

    func writeGroups(_ message: LibboxOutboundGroupIteratorProtocol?) {}

    func writeOutbounds(_ message: LibboxOutboundGroupItemIteratorProtocol?) {}

    func initializeClashMode(_ modeList: LibboxStringIteratorProtocol?, currentMode: String?) {}

    func updateClashMode(_ newMode: String?) {}

    func write(_ events: LibboxConnectionEvents?) {}
}

final class StringList: NSObject, LibboxStringIteratorProtocol {
    private let values: [String]
    private var position = 0

    init(_ values: [String]) {
        self.values = values
    }

    func len() -> Int32 {
        Int32(values.count)
    }

    func hasNext() -> Bool {
        position < values.count
    }

    func next() -> String {
        defer { position += 1 }
        return values[position]
    }
}

final class InterfaceList: NSObject, LibboxNetworkInterfaceIteratorProtocol {
    private let values: [LibboxNetworkInterface]
    private var position = 0

    init(_ values: [LibboxNetworkInterface]) {
        self.values = values
    }

    func hasNext() -> Bool {
        position < values.count
    }

    func next() -> LibboxNetworkInterface? {
        guard position < values.count else { return nil }
        defer { position += 1 }
        return values[position]
    }
}
