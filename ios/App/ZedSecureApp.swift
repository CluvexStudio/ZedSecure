import SwiftUI
import UIKit
import ZedShared

@main
struct ZedSecureApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeRoot()
                .ignoresSafeArea()
                .onOpenURL { url in Host.shared.open(url) }
        }
    }
}

struct ComposeRoot: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosAppKt.MainViewController(host: Host.shared)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
