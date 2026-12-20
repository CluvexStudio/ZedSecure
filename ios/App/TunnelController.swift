import Foundation
import NetworkExtension
import ZedShared

final class TunnelController {
    private var manager: NETunnelProviderManager?
    private var observer: NSObjectProtocol?
    private var statsTimer: Timer?
    private var lastStatus: NEVPNStatus = .invalid

    private static let extensionIdentifier: String = {
        if let plugins = Bundle.main.builtInPlugInsURL,
           let items = try? FileManager.default.contentsOfDirectory(at: plugins, includingPropertiesForKeys: nil) {
            for item in items where item.pathExtension == "appex" {
                guard let bundle = Bundle(url: item),
                      let info = bundle.object(forInfoDictionaryKey: "NSExtension") as? [String: Any],
                      info["NSExtensionPointIdentifier"] as? String == "com.apple.networkextension.packet-tunnel",
                      let identifier = bundle.bundleIdentifier else { continue }
                return identifier
            }
        }
        return (Bundle.main.bundleIdentifier ?? "") + ".tunnel"
    }()

    var isConnected: Bool { manager?.connection.status == .connected }

    init() {
        observer = NotificationCenter.default.addObserver(forName: .NEVPNStatusDidChange, object: nil, queue: .main) { [weak self] note in
            guard let connection = note.object as? NEVPNConnection else { return }
            self?.report(connection)
        }
        load { _ in }
    }

    deinit {
        if let observer { NotificationCenter.default.removeObserver(observer) }
    }

    func start(request: String) {
        do {
            try FileManager.default.createDirectory(at: AppGroup.tunnelDirectory, withIntermediateDirectories: true)
            try Data(request.utf8).write(to: AppGroup.requestURL, options: .atomic)
        } catch {
            fail(error)
            return
        }
        load { existing in
            let manager = existing ?? NETunnelProviderManager()
            let configuration = (manager.protocolConfiguration as? NETunnelProviderProtocol) ?? NETunnelProviderProtocol()
            configuration.providerBundleIdentifier = TunnelController.extensionIdentifier
            configuration.serverAddress = "ZedSecure"
            configuration.disconnectOnSleep = false
            manager.protocolConfiguration = configuration
            manager.localizedDescription = "ZedSecure"
            manager.isEnabled = true
            manager.saveToPreferences { error in
                if let error {
                    DispatchQueue.main.async { self.fail(error) }
                    return
                }
                manager.loadFromPreferences { error in
                    DispatchQueue.main.async {
                        if let error {
                            self.fail(error)
                            return
                        }
                        self.manager = manager
                        do {
                            try manager.connection.startVPNTunnel()
                        } catch {
                            self.fail(error)
                        }
                    }
                }
            }
        }
    }

    func stop() {
        guard let manager else {
            IosApp.shared.onTunnelStatus(status: Int32(NEVPNStatus.disconnected.rawValue), message: nil)
            return
        }
        manager.connection.stopVPNTunnel()
    }

    private func load(_ done: @escaping (NETunnelProviderManager?) -> Void) {
        NETunnelProviderManager.loadAllFromPreferences { managers, _ in
            DispatchQueue.main.async {
                let mine = managers?.first {
                    ($0.protocolConfiguration as? NETunnelProviderProtocol)?.providerBundleIdentifier == TunnelController.extensionIdentifier
                }
                if let mine {
                    self.manager = mine
                    self.report(mine.connection)
                }
                done(mine)
            }
        }
    }

    private func fail(_ error: Error) {
        IosApp.shared.onTunnelStatus(status: Int32(NEVPNStatus.disconnected.rawValue), message: error.localizedDescription)
    }

    private func report(_ connection: NEVPNConnection) {
        let status = connection.status
        let wasActive = lastStatus == .connecting || lastStatus == .connected || lastStatus == .reasserting
        lastStatus = status
        if status == .connected { startStats() } else { stopStats() }
        if status == .disconnected, wasActive, #available(iOS 16.0, *) {
            connection.fetchLastDisconnectError { error in
                DispatchQueue.main.async {
                    IosApp.shared.onTunnelStatus(status: Int32(status.rawValue), message: error?.localizedDescription)
                }
            }
            return
        }
        IosApp.shared.onTunnelStatus(status: Int32(status.rawValue), message: nil)
    }

    private func startStats() {
        guard statsTimer == nil else { return }
        statsTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.pollStats() }
    }

    private func stopStats() {
        statsTimer?.invalidate()
        statsTimer = nil
    }

    private func pollStats() {
        guard let session = manager?.connection as? NETunnelProviderSession else { return }
        try? session.sendProviderMessage(Data(TunnelMessage.stats.utf8)) { data in
            guard let data, let text = String(data: data, encoding: .utf8) else { return }
            let parts = text.split(separator: ",").compactMap { Int64($0) }
            guard parts.count == 2 else { return }
            DispatchQueue.main.async { IosApp.shared.onTunnelStats(totalUp: parts[0], totalDown: parts[1]) }
        }
    }
}
