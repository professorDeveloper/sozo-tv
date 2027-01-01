import Foundation

struct DeviceCode: Decodable {
    let deviceCode: String
    let userCode: String
    let expiresIn: Int
    let interval: Int
    enum CodingKeys: String, CodingKey {
        case deviceCode = "device_code", userCode = "user_code"
        case expiresIn = "expires_in", interval
    }
}

struct DeviceToken: Decodable {
    let status: String?
    let accessToken: String?
    let refreshToken: String?
    let sessionId: String?
}

struct HouseholdProfile: Codable, Identifiable, Hashable {
    let id: String
    var name: String
    var avatar: String?
    var color: String?
    var isKids: Bool
    var isDefault: Bool
    var hasPin: Bool
    var createdAt: String?

    init(id: String, name: String, avatar: String? = nil, color: String? = nil,
         isKids: Bool = false, isDefault: Bool = false, hasPin: Bool = false, createdAt: String? = nil) {
        self.id = id; self.name = name; self.avatar = avatar; self.color = color
        self.isKids = isKids; self.isDefault = isDefault; self.hasPin = hasPin; self.createdAt = createdAt
    }
    enum CodingKeys: String, CodingKey { case id, name, avatar, color, isKids, isDefault, hasPin, createdAt }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        avatar = try c.decodeIfPresent(String.self, forKey: .avatar)
        color = try c.decodeIfPresent(String.self, forKey: .color)
        isKids = try c.decodeIfPresent(Bool.self, forKey: .isKids) ?? false
        isDefault = try c.decodeIfPresent(Bool.self, forKey: .isDefault) ?? false
        hasPin = try c.decodeIfPresent(Bool.self, forKey: .hasPin) ?? false
        createdAt = try c.decodeIfPresent(String.self, forKey: .createdAt)
    }
}

struct ProfilesEnvelope: Decodable {
    let profiles: [HouseholdProfile]
    let activeProfileId: String?
    let max: Int
}

struct Provider: Decodable, Identifiable, Hashable {
    let id: String
    let name: String?
    let image: String?
    let browseOnly: Bool?
    var mode: String? = nil
    var category: String? = nil
    var lang: String? = nil
    var description: String? = nil
    var url: String? = nil
    var requiresCfBypass: Bool? = nil
    var extractor: SourceExtractor? = nil
}

/// The script the Sozo API serves for a source, and how much of the source it covers.
struct SourceExtractor: Decodable, Hashable {
    let name: String
    let version: Int
    let scope: String
    var coversCatalogue: Bool { scope == "all" }

    init(name: String, version: Int, scope: String) { self.name = name; self.version = version; self.scope = scope }
    private enum CodingKeys: String, CodingKey { case name, version, scope }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = (try? c.decode(String.self, forKey: .name)) ?? ""
        version = (try? c.decode(Int.self, forKey: .version)) ?? 0
        scope = (try? c.decode(String.self, forKey: .scope)) ?? "resolveMedia"
    }
}

/// Rows and header maps are filled in by each source, so one odd entry is skipped
/// instead of failing the whole answer.
struct LossyList<Element: Decodable>: Decodable {
    let items: [Element]
    private struct Row: Decodable {
        let value: Element?
        init(from decoder: Decoder) { value = try? Element(from: decoder) }
    }
    init(from decoder: Decoder) throws {
        items = try decoder.singleValueContainer().decode([Row].self).compactMap(\.value)
    }
}

struct LossyHeaders: Decodable {
    let values: [String: String]
    private struct Value: Decodable {
        let text: String?
        init(from decoder: Decoder) throws {
            let box = try decoder.singleValueContainer()
            text = (try? box.decode(String.self)) ?? (try? box.decode(Int.self)).map { String($0) }
        }
    }
    init(from decoder: Decoder) throws {
        values = try decoder.singleValueContainer().decode([String: Value].self).compactMapValues(\.text)
    }
}

struct ProviderCatalog: Decodable {
    let items: [Provider]
    enum CodingKeys: String, CodingKey { case items }
    init(from decoder: Decoder) throws {
        if let array = try? decoder.singleValueContainer().decode([Provider].self) { items = array }
        else { items = try decoder.container(keyedBy: CodingKeys.self).decode([Provider].self, forKey: .items) }
    }
}

struct MediaCard: Decodable, Identifiable, Hashable {
    var id: String { "\(provider ?? "")|\(contentUrl ?? slug ?? title ?? "")" }
    let provider: String?
    let title: String?
    let contentUrl: String?
    let slug: String?
    let thumbnail: String?
    let type: String?
    var banner: String? = nil
}

struct HomeSection: Decodable, Identifiable {
    var id: String { key ?? label ?? items.map(\.id).joined(separator: "|") }
    let key: String?
    let label: String?
    let items: [MediaCard]
}

struct HomePayload: Decodable {
    let banner: [MediaCard]?
    let sections: [HomeSection]
}

struct CatalogPage: Decodable {
    let items: [MediaCard]
    let hasMore: Bool?
    let totalPages: Int?
}

struct Episode: Decodable, Identifiable {
    var id: String {
        if let mediaRef, !mediaRef.isEmpty { return mediaRef }
        return "season-\(season ?? -1)-episode-\(episode ?? 0)-\(label ?? "")"
    }
    let episode: Int?
    let label: String?
    let mediaRef: String?
    let image: String?
    var season: Int? = nil
    var availableLangs: [String]? = nil
}

struct EpisodesEnvelope: Decodable {
    let episodes: [Episode]?
    let videoSources: [VideoSource]?
    let subtitles: [SubtitleTrack]?
}

struct MediaDetail: Decodable {
    let title: String?
    let description: String?
    let thumbnail: String?
    let banner: String?
    let genres: [String]?
    let year: FlexibleString?
    let isSerial: Bool?
}

enum FlexibleString: Decodable {
    case value(String)
    init(from decoder: Decoder) throws {
        let box = try decoder.singleValueContainer()
        if let s = try? box.decode(String.self) { self = .value(s) }
        else if let n = try? box.decode(Int.self) { self = .value(String(n)) }
        else { self = .value("") }
    }
    var text: String { if case .value(let value) = self { value } else { "" } }
}

struct VideoSource: Decodable, Identifiable, Hashable {
    var id: String { videoUrl }
    let quality: String?
    let videoUrl: String
    let type: String?
    let isDefault: Bool?
    let headers: [String: String]?
    /// false when the source or the server already found the link dead for viewers.
    var accessible: Bool? = nil
    /// The language it was asked for in, when the episode has more than one.
    var audio: String? = nil
}

extension VideoSource {
    private enum CodingKeys: String, CodingKey { case quality, videoUrl, type, isDefault, headers, accessible }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        quality = try? c.decodeIfPresent(String.self, forKey: .quality)
        videoUrl = URL.absoluteWeb(try c.decode(String.self, forKey: .videoUrl))
        type = try? c.decodeIfPresent(String.self, forKey: .type)
        isDefault = try? c.decodeIfPresent(Bool.self, forKey: .isDefault)
        headers = (try? c.decodeIfPresent(LossyHeaders.self, forKey: .headers))?.values
        accessible = try? c.decodeIfPresent(Bool.self, forKey: .accessible)
    }
}

struct SubtitleTrack: Decodable, Identifiable, Hashable {
    var id: String { file }
    let label: String?
    let file: String
    var cipher: SubtitleCipher? = nil
    var language: String? = nil
    /// From the account's subtitle service, not from the video's own source.
    var isFound = false
}

extension SubtitleTrack {
    private enum CodingKeys: String, CodingKey { case label, lang, file, url, src, cipher }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        label = (try? c.decodeIfPresent(String.self, forKey: .label)) ?? (try? c.decodeIfPresent(String.self, forKey: .lang))
        // The server sends `file`; a source's own script may say `url` or `src`.
        let named = [CodingKeys.file, .url, .src].lazy.compactMap { try? c.decode(String.self, forKey: $0) }.first { !$0.isEmpty }
        guard let named else { throw DecodingError.valueNotFound(String.self, .init(codingPath: c.codingPath, debugDescription: "subtitle address")) }
        file = URL.absoluteWeb(named)
        cipher = try? c.decodeIfPresent(SubtitleCipher.self, forKey: .cipher)
        language = try? c.decodeIfPresent(String.self, forKey: .lang)
    }
}

/// Key for subtitles whose cue text lines are each encrypted (KissKH `.txt1`).
struct SubtitleCipher: Decodable, Hashable, Sendable {
    let alg: String
    let key: String
    let iv: String
    let scope: String?
    let encoding: String?
}

struct MediaEnvelope: Decodable {
    /// Inherit response format for signed URLs without file extensions.
    var playbackSources: [VideoSource] {
        var sources = (videoSources ?? []).map { source in
            VideoSource(quality: source.quality, videoUrl: source.videoUrl, type: source.type ?? type,
                        isDefault: source.isDefault, headers: source.headers, accessible: source.accessible, audio: source.audio)
        }
        if let videoUrl, !videoUrl.isEmpty {
            sources.append(VideoSource(quality: "Auto", videoUrl: videoUrl, type: type, isDefault: true, headers: headers))
        }
        return sources
    }
    let videoUrl: String?
    let type: String?
    let headers: [String: String]?
    let videoSources: [VideoSource]?
    let subtitles: [SubtitleTrack]?
    var skip: SkipTimes? = nil
}

extension MediaEnvelope {
    private enum CodingKeys: String, CodingKey { case videoUrl, type, headers, videoSources, subtitles, skip }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        videoUrl = try? c.decodeIfPresent(String.self, forKey: .videoUrl)
        type = try? c.decodeIfPresent(String.self, forKey: .type)
        headers = (try? c.decodeIfPresent(LossyHeaders.self, forKey: .headers))?.values
        videoSources = try c.decodeIfPresent(LossyList<VideoSource>.self, forKey: .videoSources)?.items
        subtitles = (try? c.decodeIfPresent(LossyList<SubtitleTrack>.self, forKey: .subtitles))?.items
        skip = try? c.decodeIfPresent(SkipTimes.self, forKey: .skip)
    }
}

/// Where the opening and the credits are, when the source or the server says so. Seconds.
struct SkipTimes: Decodable, Equatable {
    struct Span: Decodable, Equatable {
        let start: Double
        let end: Double
        /// Shorter ones are mistakes, not openings.
        var isUsable: Bool { start.isFinite && end.isFinite && start >= 0 && end - start >= 5 }
    }
    var intro: Span?
    var credits: Span?

    init(intro: Span? = nil, credits: Span? = nil) { self.intro = intro; self.credits = credits }
    private enum CodingKeys: String, CodingKey { case intro, outro }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func span(_ key: CodingKeys) -> Span? { (try? c.decode(Span.self, forKey: key)).flatMap { $0.isUsable ? $0 : nil } }
        intro = span(.intro); credits = span(.outro)
    }
}

extension URL {
    /// Some sources copy `//host/file` straight out of a page.
    static func absoluteWeb(_ text: String) -> String { text.hasPrefix("//") ? "https:" + text : text }

    /// Reads an address the way a browser does: spaces and the like are encoded, and what is
    /// already encoded stays as it is. `URL(string:)` would turn its `%20` into `%2520`.
    init?(sourceAddress text: String, relativeTo base: URL? = nil) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let authority = trimmed.range(of: #"^([A-Za-z][A-Za-z0-9+.\-]*:)?//[^/?#\\]*"#, options: .regularExpression)?.upperBound ?? trimmed.startIndex
        let bytes = Array(trimmed[authority...].utf8), hex = Set("0123456789abcdefABCDEF".utf8)
        let kept = Set("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~:/?#@!$&'()*+,;=".utf8)
        var rest = "", fragment = false
        for (index, byte) in bytes.enumerated() {
            let escape = byte == UInt8(ascii: "%") && index + 2 < bytes.count && hex.contains(bytes[index + 1]) && hex.contains(bytes[index + 2])
            let secondHash = byte == UInt8(ascii: "#") && fragment
            if byte == UInt8(ascii: "#") { fragment = true }
            if escape || (kept.contains(byte) && !secondHash) { rest.unicodeScalars.append(Unicode.Scalar(byte)) }
            else { rest += String(format: "%%%02X", byte) }
        }
        self.init(string: trimmed[..<authority] + rest, relativeTo: base)
    }
}
