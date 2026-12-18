import Foundation

struct TunnelStage: Codable {
    let engine: String
    let config: String
    let port: Int
    let upstream: Int
}

struct TunnelRequest: Codable {
    let remark: String
    let kind: String
    let engine: String
    let xray: String
    let socksPort: Int
    let socksUser: String
    let socksPass: String
    let engineConfig: String
    let enginePort: Int
    let engineUpstream: Int
    let carrier: TunnelStage?
    let mtu: Int
    let ipv6: Bool
    let ipv4Address: String
    let ipv4Hev: String
    let ipv6Address: String
    let ipv6Hev: String
    let dns: [String]
    let bypassLan: Bool
    let udpOverTcp: Bool
    let hevLogLevel: String
    let assetsDir: String
    let stateDir: String

    var engineStage: TunnelStage {
        TunnelStage(engine: engine, config: engineConfig, port: enginePort, upstream: engineUpstream)
    }
}

enum AppGroup {
    static let identifier: String = {
        let declared = Bundle.main.object(forInfoDictionaryKey: "ZedAppGroup") as? String ?? ""
        let candidates = [declared] + AppGroup.provisionedGroups()
        return candidates.first {
            !$0.isEmpty && FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: $0) != nil
        } ?? declared
    }()

    static let container: URL = {
        if let shared = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: AppGroup.identifier) {
            return shared
        }
        let local = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("ZedSecure", isDirectory: true)
        try? FileManager.default.createDirectory(at: local, withIntermediateDirectories: true)
        return local
    }()

    private static func provisionedGroups() -> [String] {
        guard let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
              let data = try? Data(contentsOf: url),
              let start = data.range(of: Data("<?xml".utf8)),
              let end = data.range(of: Data("</plist>".utf8), in: start.lowerBound..<data.endIndex),
              let plist = try? PropertyListSerialization.propertyList(
                  from: data.subdata(in: start.lowerBound..<end.upperBound), options: [], format: nil
              ) as? [String: Any],
              let entitlements = plist["Entitlements"] as? [String: Any],
              let groups = entitlements["com.apple.security.application-groups"] as? [String] else { return [] }
        return groups
    }

    static var tunnelDirectory: URL { container.appendingPathComponent("tunnel", isDirectory: true) }

    static var requestURL: URL { tunnelDirectory.appendingPathComponent("request.json") }
}

enum TunnelMessage {
    static let stats = "stats"
}
