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
    static var identifier: String {
        Bundle.main.object(forInfoDictionaryKey: "ZedAppGroup") as? String ?? ""
    }

    static var container: URL {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: identifier)
            ?? FileManager.default.temporaryDirectory
    }

    static var tunnelDirectory: URL { container.appendingPathComponent("tunnel", isDirectory: true) }

    static var requestURL: URL { tunnelDirectory.appendingPathComponent("request.json") }
}

enum TunnelMessage {
    static let stats = "stats"
}
