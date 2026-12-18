import CFNetwork
import Foundation
import UIKit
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
