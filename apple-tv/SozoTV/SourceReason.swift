import Foundation

/// Why a source gave nothing, in words for the viewer and in the app's language.
enum SourceReason {
    /// A sentence the script wrote for the viewer wins. A crash, or a note the script's author
    /// left for himself ("animedia: home returned no rows"), says less than what the network
    /// refused during the call.
    static func text(name: String, message: String, refusal: String?, language: String = AppLanguage.code) -> String {
        let crashed = ["TypeError", "SyntaxError", "ReferenceError", "RangeError", "URIError"].contains(name)
        let line = message.components(separatedBy: .newlines).joined(separator: " ").trimmingCharacters(in: .whitespaces)
        if let known = known(code: code(in: line)) ?? known(sentence: line) { return known }
        let sentence = line.replacingOccurrences(of: #"^[A-Z][A-Z0-9_]{2,}:\s*"#, with: "", options: .regularExpression)
        let note = sentence.range(of: #"^[A-Za-z0-9_.-]+: "#, options: .regularExpression) != nil
        if let refusal, crashed || note || sentence.isEmpty || name == "Timeout" { return refusal }
        if name == "Timeout" { return noAnswer }
        if crashed || sentence.isEmpty { return unreadable }
        // Scripts write in English. A viewer who reads the app in another language gets the gist.
        guard language == "en" else { return refusal ?? localized("The source could not open this. Try another source.") }
        return sentence.count > 220 ? String(sentence.prefix(219)) + "…" : sentence
    }
    static var unreadable: String { localized("The source sent something this app could not read.") }
    static var noAnswer: String { localized("The source did not answer in time.") }
    static var noVideo: String { localized("The source has no video for this title.") }

    private static func code(in message: String) -> String? {
        message.range(of: #"^SOURCE_[A-Z_]+\b"#, options: .regularExpression).map { String(message[$0]) }
    }

    /// The codes our scripts and our server share.
    static func known(code: String?) -> String? {
        switch code {
        case "SOURCE_NO_PLAYER": noVideo
        case "SOURCE_DOWN", "SOURCE_UNAVAILABLE": localized("This source is temporarily unavailable.")
        case "SOURCE_DISABLED": localized("This source is no longer available. Choose another one.")
        case "SOURCE_REFUSED": localized("The source refused this device or network. Try another source.")
        case "SOURCE_EXPIRED": localized("The link expired while it was loading. Try again.")
        case "SOURCE_AGE_GATE": localized("The source asks viewers to confirm their age on its own site, which this app cannot do.")
        default: nil
        }
    }

    /// The sentences our own scripts write.
    private static func known(sentence: String) -> String? {
        func name(_ pattern: String) -> String? {
            guard let match = sentence.range(of: pattern, options: .regularExpression) else { return nil }
            return String(sentence[..<match.lowerBound])
        }
        if let source = name(#" refused this device or network\b"#) { return localized("\(source) refused this device or network. Try another source.") }
        if let source = name(#" is rate-limiting this device\b"#) { return localized("\(source) is limiting requests from this device. Wait a moment and try again.") }
        if name(#" link expired while loading\b"#) != nil { return known(code: "SOURCE_EXPIRED") }
        if name(#"^This title is not on this source yet\b"#) != nil { return localized("This title is not on this source yet. Try another source.") }
        if name(#"^(No playable source|No servers found) for this episode\b"#) != nil { return noVideo }
        if let source = name(#" [a-z ]*failed \(HTTP \d+\)"#), !source.contains(":") { return localized("\(source) is having trouble right now. Try again later or choose another source.") }
        return nil
    }
}
