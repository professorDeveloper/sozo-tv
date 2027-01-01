import Foundation

/// How big the app's own subtitles are. `system` goes by the caption style of the Apple TV.
enum CaptionSize: String, CaseIterable {
    case system = "", small, medium, large, huge
    /// `relative` is the system's own factor, 1 being its usual size.
    func points(relative: Double) -> Double {
        switch self {
        case .system: (relative.isFinite && relative > 0 ? min(max(relative, 0.5), 2) : 1) * 44
        case .small: 34
        case .medium: 44
        case .large: 56
        case .huge: 70
        }
    }
}

/// Scope includes the signed-in account and profile; no settings leak between accounts.
struct HouseholdProfileSettings {
    let scope: String
    var defaults: UserDefaults = .standard
    private static let prefix = "sozo.tv.profile."
    func key(_ name: String) -> String {
        Self.prefix + Data(scope.utf8).base64EncodedString() + "." + name
    }
    var selectedProvider: String? {
        get { defaults.string(forKey: key("provider")) }
        nonmutating set { defaults.set(newValue, forKey: key("provider")) }
    }
    var maximumHeight: Int? {
        let value = defaults.integer(forKey: key("maximumHeight"))
        return [480, 720, 1080, 2160].contains(value) ? value : nil
    }
    var preferredPeakBitRate: Double { defaults.bool(forKey: key("dataSaver")) ? 800_000 : 0 }
    var autoPlay: Bool { defaults.object(forKey: key("autoPlay")) as? Bool ?? true }
    var playsNextEpisode: Bool { defaults.object(forKey: key("autoNext")) as? Bool ?? true }
    var captionSize: CaptionSize { defaults.string(forKey: key("captionSize")).flatMap(CaptionSize.init) ?? .system }
    /// The language subtitles are searched in first; nil follows the app.
    var subtitleLanguage: String? {
        get { defaults.string(forKey: key("subtitleLanguage")) }
        nonmutating set { defaults.set(newValue, forKey: key("subtitleLanguage")) }
    }
    /// The subtitle file the viewer turned on last, by name and language; nil after turning them off.
    var subtitle: (label: String?, language: String?)? {
        get { (defaults.stringArray(forKey: key("subtitle"))).flatMap { $0.count == 2 ? ($0[0].isEmpty ? nil : $0[0], $0[1].isEmpty ? nil : $0[1]) : nil } }
        nonmutating set { defaults.set(newValue.map { [$0.label ?? "", $0.language ?? ""] }, forKey: key("subtitle")) }
    }
    static func move(from old: String, to new: String, defaults: UserDefaults) {
        for (key, value) in defaults.dictionaryRepresentation() where key.hasPrefix(prefix) {
            let parts = key.dropFirst(prefix.count).split(separator: ".", maxSplits: 1)
            guard parts.count == 2, let scope = Data(base64Encoded: String(parts[0])).map({ String(decoding: $0, as: UTF8.self) }),
                  scope.hasPrefix(old + ":") else { continue }
            let moved = HouseholdProfileSettings(scope: new + scope.dropFirst(old.count), defaults: defaults).key(String(parts[1]))
            if defaults.object(forKey: moved) == nil { defaults.set(value, forKey: moved) }
            defaults.removeObject(forKey: key)
        }
    }
    func remove() {
        for name in defaults.dictionaryRepresentation().keys where name.hasPrefix(key("")) { defaults.removeObject(forKey: name) }
    }
}
