import Foundation

/// Where Apple TV gets a source's titles or links from.
enum SourceRoute: Equatable { case server, device, deviceThenServer }

/// Which sources this build can use, and how. Everything here follows from the source list
/// and the build setting; nothing is switched from outside.
struct SourceRouting {
    /// SOZO_DEVICE_RESOLVERS in project.yml.
    let deviceResolvers: Bool
    #if SOZO_DEVICE_RESOLVERS
    static let current = SourceRouting(deviceResolvers: true)
    #else
    static let current = SourceRouting(deviceResolvers: false)
    #endif

    func catalogue(_ source: Provider) -> SourceRoute {
        source.extractor?.coversCatalogue == true ? route(source) : .server
    }
    func media(_ source: Provider) -> SourceRoute { route(source) }

    private func route(_ source: Provider) -> SourceRoute {
        guard deviceResolvers, let extractor = source.extractor, !extractor.name.isEmpty else { return .server }
        switch source.mode {
        case "client": return .device
        case "hybrid": return .deviceThenServer
        default: return .server
        }
    }

    func isAvailable(_ source: Provider) -> Bool { unavailableReason(source) == nil }

    /// Why a source is not offered on Apple TV, or nil when it is.
    func unavailableReason(_ source: Provider) -> String? {
        if source.browseOnly == true { return localized("Lists titles only; its videos are gone.") }
        if let reason = Self.unplayable(source.id) { return reason }
        let onServer = source.mode == nil || source.mode == "server"
        if onServer { return nil }
        guard deviceResolvers else { return localized("Needs its script to run on the Apple TV, which this build leaves out.") }
        if source.requiresCfBypass == true { return localized("Needs a web page to pass its site's check, and Apple TV has none.") }
        if source.mode == "client" && source.extractor?.coversCatalogue != true { return localized("Works only in the phone app.") }
        return nil
    }

    /// Sources that answer, but only with files AVPlayer does not open.
    static func unplayable(_ id: String) -> String? {
        switch id {
        case "hdhub4u", "fourkhdhub", "cinestream": localized("Its files are MKV, a format Apple TV does not play.")
        case "torastream": localized("Its videos are torrents.")
        case "latanime": localized("Its videos open only inside web pages, which Apple TV does not have.")
        case "vsmov": localized("Its video is packed inside pictures, which this app does not unpack.")
        default: nil
        }
    }
}

/// The reason a source gave for not playing, ready to show.
struct SourceFailure: LocalizedError, Equatable {
    let reason: String
    var errorDescription: String? { reason }
}
