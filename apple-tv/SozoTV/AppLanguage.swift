import Foundation

/// The language of the app's own text. tvOS has no Uzbek in its language list, so the app keeps
/// a choice of its own; without one it follows the Apple TV.
enum AppLanguage {
    static let key = "sozo.tv.language"
    /// Each in its own name, so that it can be found from any other language.
    static let all: [(code: String, name: String)] = [
        ("en", "English"), ("uz", "O‘zbekcha"), ("ru", "Русский"), ("tr", "Türkçe"), ("de", "Deutsch"),
        ("es", "Español"), ("fr", "Français"), ("pt", "Português"), ("nl", "Nederlands"), ("id", "Bahasa Indonesia")
    ]
    private static let systemKey = "AppleLanguages"

    static func resolve(chosen: String?, preferred: [String]) -> String {
        let codes = Set(all.map(\.code))
        if let chosen, codes.contains(chosen) { return chosen }
        return preferred.lazy.compactMap { Locale(identifier: $0).language.languageCode?.identifier }.first(where: codes.contains) ?? "en"
    }
    static var code: String { resolve(chosen: UserDefaults.standard.string(forKey: key), preferred: appleTV) }
    /// The Apple TV's own list, without what `choose` wrote for this app.
    private static var appleTV: [String] {
        UserDefaults.standard.persistentDomain(forName: UserDefaults.globalDomain)?[systemKey] as? [String] ?? Locale.preferredLanguages
    }
    static var locale: Locale { Locale(identifier: code) }
    /// For a view: it is drawn again only when the choice it reads itself changes.
    static func locale(chosen: String) -> Locale { Locale(identifier: resolve(chosen: chosen, preferred: appleTV)) }
    static var bundle: Bundle { Bundle.main.path(forResource: code, ofType: "lproj").flatMap(Bundle.init(path:)) ?? .main }

    /// nil or an unknown code goes back to the language of the Apple TV. The player's own controls
    /// belong to tvOS and read its list when the app starts, so they follow from the next start.
    static func choose(_ code: String?, defaults: UserDefaults = .standard) {
        defaults.removeObject(forKey: systemKey)
        guard let code, all.contains(where: { $0.code == code }) else { defaults.removeObject(forKey: key); return }
        defaults.set(code, forKey: key)
        defaults.set([code] + appleTV.filter { $0 != code }, forKey: systemKey)
    }

    /// "Russian" for `ru`, in the app's language, ready to stand on its own in a list.
    static func name(of language: String, in locale: Locale = AppLanguage.locale) -> String? {
        // The system calls Uzbek "o‘zbek" in Uzbek, next to "inglizcha" and "ruscha".
        if language == locale.language.languageCode?.identifier, let own = all.first(where: { $0.code == language }) { return own.name }
        guard let name = locale.localizedString(forLanguageCode: language), !name.isEmpty, name.lowercased() != language.lowercased() else { return nil }
        return name.prefix(1).uppercased(with: locale) + name.dropFirst()
    }

    /// "6 October 2026" for a server's 2026-10-06T12:00:00Z.
    static func day(_ stamp: String) -> String {
        let day = String(stamp.prefix(10))
        guard let date = try? Date(day, strategy: .iso8601.year().month().day()) else { return day }
        var style = Date.FormatStyle(date: .long, time: .omitted, locale: locale)
        style.timeZone = .gmt
        return date.formatted(style)
    }
}

/// Text made outside a view. Views use their literals directly and follow `\.locale`.
func localized(_ text: String.LocalizationValue) -> String {
    String(localized: text, bundle: AppLanguage.bundle, locale: AppLanguage.locale)
}
