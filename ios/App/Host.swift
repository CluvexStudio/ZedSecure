import Aether
import CFNetwork
import Foundation
import UIKit
import ZedScan
import Zedcore
import ZedShared

final class Host: NSObject, IosHost {
    static let shared = Host()

    let tunnel = TunnelController()
    private var keeper: AnyObject?

    func containerPath() -> String {
        AppGroup.container.path
    }

    func appVersion() -> String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0"
    }

    func startTunnel(request: String) {
        tunnel.start(request: request)
    }

    func stopTunnel() {
        tunnel.stop()
    }

    func measureOutboundDelay(configJson: String, url: String) -> Int64 {
        var delay: Int64 = -1
        var error: NSError?
        guard Libv2rayMeasureOutboundDelay(configJson, url, &delay, &error), error == nil else { return -1 }
        return delay
    }

    func coreVersion() -> String {
        Libv2rayCheckVersionX()
    }

    func cryptoAcceleration() -> String {
        ZediosCryptoAcceleration()
    }

    func share(text: String) {
        present(UIActivityViewController(activityItems: [text], applicationActivities: nil))
    }

    func shareFiles(paths: [String]) {
        let urls = paths.map { URL(fileURLWithPath: $0) }
        guard !urls.isEmpty else { return }
        present(UIActivityViewController(activityItems: urls, applicationActivities: nil))
    }

    func pickFile(callback: IosFileCallback) {
        let picker = FilePicker { name, path in
            self.keeper = nil
            callback.done(name: name, path: path)
        }
        keeper = picker
        present(picker.controller)
    }

    func scanQr(callback: IosTextCallback) {
        QrScanner.requestCamera { allowed in
            guard allowed else {
                callback.done(text: nil)
                return
            }
            self.present(QrScanner { text in callback.done(text: text) }, fullScreen: true)
        }
    }

    func pickQrImage(callback: IosTextCallback) {
        let picker = QrImagePicker { text in
            self.keeper = nil
            callback.done(text: text)
        }
        keeper = picker
        present(picker.controller)
    }

    func otherVpnActive() -> Bool {
        if tunnel.isConnected { return false }
        guard let settings = CFNetworkCopySystemProxySettings()?.takeRetainedValue() as? [String: Any],
              let scoped = settings["__SCOPED__"] as? [String: Any] else { return false }
        let markers = ["tap", "tun", "ppp", "ipsec", "utun"]
        return scoped.keys.contains { key in markers.contains { key.hasPrefix($0) } }
    }

    func toast(message: String) {
        DispatchQueue.main.async { Toast.show(message) }
    }

    private var scanFailure = ""

    func scannerAvailable() -> Bool {
        true
    }

    func scanStart(config: String) -> Int64 {
        var failure: UnsafeMutablePointer<CChar>?
        let scan = zedscan_start(config, nil, nil, &failure)
        if let failure {
            scanFailure = String(cString: failure)
            zedscan_string_free(failure)
        }
        guard let scan else { return 0 }
        scanFailure = ""
        return Int64(Int(bitPattern: scan))
    }

    func scanError() -> String {
        scanFailure
    }

    func scanPoll(handle: Int64, waitMs: Int32) -> String? {
        guard let scan = UnsafeMutableRawPointer(bitPattern: Int(handle)), let events = zedscan_poll(scan, waitMs) else { return nil }
        defer { zedscan_string_free(events) }
        return String(cString: events)
    }

    func scanStop(handle: Int64) {
        guard let scan = UnsafeMutableRawPointer(bitPattern: Int(handle)) else { return }
        zedscan_stop(scan)
    }

    func scanFree(handle: Int64) {
        guard let scan = UnsafeMutableRawPointer(bitPattern: Int(handle)) else { return }
        zedscan_free(scan)
    }

    func scanCountryGroups(geoip: String, codes: String) -> String? {
        guard let groups = zedscan_country_groups(geoip, codes) else { return nil }
        defer { zedscan_string_free(groups) }
        return String(cString: groups)
    }

    func aetherAvailable() -> Bool {
        true
    }

    func aetherStart(arguments: String, lines: IosTextCallback) -> String {
        AetherLines.shared.begin(lines)
        let reply = Host.aetherReply(aether_core_start(arguments))
        if !reply.contains("\"job\"") { AetherLines.shared.end() }
        return reply
    }

    func aetherPoll(job: Int64) -> String {
        Host.aetherReply(aether_job_poll(UInt64(job)))
    }

    func aetherStop(job: Int64) {
        _ = Host.aetherReply(aether_job_cancel(UInt64(job)))
        _ = Host.aetherReply(aether_job_free(UInt64(job)))
        AetherLines.shared.end()
    }

    private static func aetherReply(_ raw: UnsafeMutablePointer<CChar>?) -> String {
        guard let raw else { return "{\"ok\":false,\"error\":\"the core gave no reply\"}" }
        defer { aether_string_free(raw) }
        return String(cString: raw)
    }

    func open(_ url: URL) {
        if url.isFileURL {
            let copy = FileManager.default.temporaryDirectory.appendingPathComponent(url.lastPathComponent)
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            try? FileManager.default.removeItem(at: copy)
            guard (try? FileManager.default.copyItem(at: url, to: copy)) != nil else { return }
            IosApp.shared.openLockedFile(path: copy.path)
            return
        }
        _ = IosApp.shared.openLink(link: url.absoluteString)
    }

    private func present(_ controller: UIViewController, fullScreen: Bool = false) {
        DispatchQueue.main.async {
            guard let top = Host.topController() else { return }
            if fullScreen { controller.modalPresentationStyle = .fullScreen }
            if let popover = controller.popoverPresentationController {
                popover.sourceView = top.view
                popover.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 0, height: 0)
                popover.permittedArrowDirections = []
            }
            top.present(controller, animated: true)
        }
    }

    static func topController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = scenes.flatMap { $0.windows }.first { $0.isKeyWindow } ?? scenes.first?.windows.first
        var top = window?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }
}
