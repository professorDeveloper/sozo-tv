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
        if source.browseOnly == true { return "Lists titles only; its videos are gone." }
        if let reason = Self.unplayable[source.id] { return reason }
        let onServer = source.mode == nil || source.mode == "server"
        if onServer { return nil }
        guard deviceResolvers else { return "Needs its script to run on the Apple TV, which this build leaves out." }
        if source.requiresCfBypass == true { return "Needs a web page to pass its site's check, and Apple TV has none." }
        if source.mode == "client" && source.extractor?.coversCatalogue != true { return "Works only in the phone app." }
        return nil
    }

    /// Sources that answer, but only with files AVPlayer does not open.
    static let unplayable: [String: String] = {
        let mkv = "Its files are MKV, a format Apple TV does not play."
        return ["hdhub4u": mkv, "fourkhdhub": mkv, "uhdmovies": mkv, "cinestream": mkv,
                "torastream": "Its videos are torrents.",
                "latanime": "Its videos open only inside web pages, which Apple TV does not have.",
                "vsmov": "Its video is packed inside pictures, which this app does not unpack."]
    }()
}

/// The reason a source gave for not playing, ready to show.
struct SourceFailure: LocalizedError, Equatable {
    let reason: String
    var errorDescription: String? { reason }
}

enum SourceReason {
    /// A sentence the script wrote for the viewer wins. A crash, or a note the script's author
    /// left for himself ("animedia: home returned no rows"), says less than what the network
    /// refused during the call.
    static func text(name: String, message: String, refusal: String?) -> String {
        let crashed = ["TypeError", "SyntaxError", "ReferenceError", "RangeError", "URIError"].contains(name)
        let sentence = message.replacingOccurrences(of: #"^\s*[A-Z][A-Z0-9_]{2,}:\s*"#, with: "", options: .regularExpression)
            .components(separatedBy: .newlines).joined(separator: " ").trimmingCharacters(in: .whitespaces)
        let note = sentence.range(of: #"^[A-Za-z0-9_.-]+: "#, options: .regularExpression) != nil
        if let refusal, crashed || note || sentence.isEmpty || name == "Timeout" { return refusal }
        if crashed || sentence.isEmpty { return unreadable }
        return sentence.count > 220 ? String(sentence.prefix(219)) + "…" : sentence
    }
    static let unreadable = "The source sent something this app could not read."
}
