import Foundation

/// A subtitle file found on the account's subtitle service.
struct OnlineSubtitle: Identifiable, Equatable {
    var id: String { url }
    let url: String
    /// Two letters where the language has such a code, else what the service said.
    let language: String
    /// Which of several files in this language: 1, 2…
    var variant = 1
    var hearingImpaired = false

    /// "Russian · 2" in the app's language.
    var title: String {
        let name = AppLanguage.name(of: language) ?? (language.isEmpty ? localized("Subtitle") : language.uppercased())
        return variant > 1 ? "\(name) · \(variant)" : name
    }
    var track: SubtitleTrack { SubtitleTrack(label: title, file: url, language: language, isFound: true) }
}

struct OnlineSubtitles: Decodable {
    let items: [OnlineSubtitle]

    private enum CodingKeys: String, CodingKey { case items }
    private struct Row: Decodable {
        let file: String
        let language: String
        let hearingImpaired: Bool
        private enum CodingKeys: String, CodingKey { case file, url, language, lang, hearingImpaired }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            file = try (try? c.decode(String.self, forKey: .file)) ?? c.decode(String.self, forKey: .url)
            language = (try? c.decode(String.self, forKey: .language)) ?? (try? c.decode(String.self, forKey: .lang)) ?? ""
            hearingImpaired = (try? c.decode(Bool.self, forKey: .hearingImpaired)) ?? false
        }
    }
    init(from decoder: Decoder) throws {
        let rows = try decoder.container(keyedBy: CodingKeys.self).decode(LossyList<Row>.self, forKey: .items).items
        var seen = Set<String>(), count: [String: Int] = [:]
        items = rows.compactMap { row in
            guard let url = URL(string: row.file), SidecarSubtitles.isRemoteURL(url), !PlaybackSourcePolicy.isUnencrypted(url), seen.insert(row.file).inserted else { return nil }
            let language = SubtitleSearch.code(row.language)
            count[language, default: 0] += 1
            return OnlineSubtitle(url: row.file, language: language, variant: count[language] ?? 1, hearingImpaired: row.hearingImpaired)
        }
    }
}

struct SubtitleQuota: Decodable, Equatable {
    var enabled = false
    var remaining = 0
}
struct TranslatedSubtitle: Decodable { let url: String }

/// What is playing, as a subtitle search needs it.
struct SubtitleSubject: Equatable {
    let title: String
    let isSerial: Bool
    var season: Int?
    var episode: Int?
    /// Known when the source names its titles by IMDb number.
    var imdbID: String?
    var year: Int?

    /// Sources add the year, the dub or the episode in brackets, which finds nothing.
    static func searchable(_ title: String) -> String {
        title.replacingOccurrences(of: #"\([^)]*\)|\[[^\]]*\]"#, with: " ", options: .regularExpression)
            .split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }
    static func imdbID(in reference: String?) -> String? {
        guard let reference, let range = reference.range(of: #"(?<![A-Za-z0-9])tt\d{5,10}(?![A-Za-z0-9])"#, options: .regularExpression) else { return nil }
        return String(reference[range])
    }
}

enum SubtitleSearch {
    static func query(_ subject: SubtitleSubject, imdbID: String, want: String) -> [URLQueryItem] {
        // An empty language asks for all of them; the server looks further for the wanted one.
        var items = [URLQueryItem(name: "id", value: imdbID), .init(name: "type", value: subject.isSerial ? "tv" : "movie"),
                     .init(name: "language", value: ""), .init(name: "want", value: want)]
        if subject.isSerial {
            items.append(.init(name: "season", value: String(subject.season ?? 1)))
            if let episode = subject.episode { items.append(.init(name: "episode", value: String(episode))) }
        }
        return items
    }

    /// The chosen language first, then the app's own and English, then the rest by name.
    static func ordered(_ items: [OnlineSubtitle], chosen: String, app: String = AppLanguage.code) -> [OnlineSubtitle] {
        let first = [chosen, app, "en"]
        func rank(_ item: OnlineSubtitle) -> Int { first.firstIndex(of: item.language) ?? first.count }
        return items.enumerated().sorted { a, b in
            let ranks = (rank(a.element), rank(b.element))
            if ranks.0 != ranks.1 { return ranks.0 < ranks.1 }
            if a.element.language != b.element.language { return a.element.title.localizedStandardCompare(b.element.title) == .orderedAscending }
            return a.offset < b.offset
        }.map(\.element)
    }

    /// The service writes "rus", its second source "ru"; "pob" is its name for Brazilian Portuguese.
    static func code(_ raw: String) -> String {
        let value = String(raw.lowercased().prefix { $0.isLetter })
        if let odd = ["pob": "pt", "zhc": "zh", "zht": "zh", "zhe": "zh", "scc": "sr", "ger": "de", "fre": "fr", "dut": "nl", "cze": "cs", "gre": "el", "rum": "ro", "per": "fa", "slo": "sk", "chi": "zh", "alb": "sq", "ice": "is", "mac": "mk", "may": "ms"][value] { return odd }
        return Locale.LanguageCode(value).identifier(.alpha2) ?? value
    }

    /// What an English reader wants translated is Uzbek, the language subtitles rarely come in.
    static func translationTarget(app: String = AppLanguage.code) -> String { app == "en" ? "uz" : app }

    /// Files translate best from English.
    static func translationSource(_ items: [OnlineSubtitle], target: String) -> OnlineSubtitle? {
        let others = items.filter { $0.language != target }
        return others.first { $0.language == "en" } ?? others.first
    }

    /// Cinemeta is a public film index; it is told the title and nothing else.
    static func imdbLookup(title: String, isSerial: Bool) -> URL? {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-_~")
        guard let name = title.addingPercentEncoding(withAllowedCharacters: allowed), !name.isEmpty else { return nil }
        return URL(string: "https://v3-cinemeta.strem.io/catalog/\(isSerial ? "series" : "movie")/top/search=\(name).json")
    }
    /// The index answers a name it does not know with other titles, so the year has to match too.
    static func imdbID(fromLookup data: Data, title: String = "", year: Int? = nil, isSerial: Bool = false) -> String? {
        struct Meta: Decodable {
            let id: String; let name: String?; let releaseInfo: String?
            var year: Int? { releaseInfo.flatMap { Int($0.prefix(4)) } }
        }
        struct Answer: Decodable { let metas: LossyList<Meta>? }
        let found = (try? JSONDecoder().decode(Answer.self, from: data))?.metas?.items.filter { $0.id.hasPrefix("tt") } ?? []
        guard let year else { return found.first?.id }
        if let same = found.first(where: { $0.year == year }) { return same.id }
        return found.first { meta in
            guard let made = meta.year else { return false }
            // Sources give a later season its own year.
            return abs(made - year) <= 1 || isSerial && made < year && meta.name?.lowercased() == title.lowercased()
        }?.id
    }
}

/// Finds the viewer's usual subtitle among the ones a video came with.
enum SubtitleChoice {
    /// The same name first, then the same language under another name ("Russian (SDH)", "rus").
    static func index(in tracks: [SubtitleTrack], remembered: SubtitleTrack?) -> Int? {
        guard let remembered else { return nil }
        if let same = tracks.firstIndex(where: { $0.file == remembered.file }) { return same }
        if let label = remembered.label, let named = tracks.firstIndex(where: { $0.label?.lowercased() == label.lowercased() }) { return named }
        guard let wanted = language(of: remembered) else { return nil }
        return tracks.firstIndex { language(of: $0) == wanted }
    }

    static func language(of track: SubtitleTrack) -> String? {
        if let language = track.language, !language.isEmpty { return SubtitleSearch.code(language) }
        let words = plain(track.label ?? "").split { !$0.isLetter }.map(String.init)
        guard let head = words.first else { return nil }
        if let known = names[head] { return known }
        return words.count == 1 && (2...3).contains(head.count) && Locale.LanguageCode(head).isISOLanguage ? SubtitleSearch.code(head) : nil
    }

    /// O‘zbek is written with four different signs.
    private static func plain(_ text: String) -> String { text.lowercased().filter { !"‘’'ʻʼ`".contains($0) } }

    /// Languages by their English name and by their own.
    private static let names: [String: String] = {
        var names: [String: String] = [:]
        let english = Locale(identifier: "en")
        for code in ["en", "uz", "ru", "tr", "de", "es", "fr", "pt", "nl", "id", "ar", "uk", "it", "fa", "hi", "ur", "bn", "ms", "th", "vi", "ja", "ko", "zh", "pl", "ro", "el", "he", "sv", "no", "da", "fi", "cs", "hu", "bg", "sr", "hr", "kk", "az", "ta", "te", "ml", "sk", "sl"] {
            for locale in [english, Locale(identifier: code)] {
                if let name = locale.localizedString(forLanguageCode: code)?.split(separator: " ").first { names[plain(String(name))] = code }
            }
        }
        names["farsi"] = "fa"; names["brazilian"] = "pt"; names["ozbekcha"] = "uz"; names["uzbekcha"] = "uz"
        return names
    }()
}
