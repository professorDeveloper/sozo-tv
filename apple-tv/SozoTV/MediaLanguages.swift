import Foundation

/// The voices an episode can be watched in.
enum MediaLanguages {
    static let most = 6

    /// "sub" first, as in the phone app, then in the source's order. Some sources list the
    /// qualities of their servers here instead.
    static func of(_ episode: Episode) -> [String] {
        var seen = Set<String>()
        let all = (episode.availableLangs ?? []).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter {
            !$0.isEmpty && $0 != "null" && $0.range(of: #"^(\d{3,4}p?|4k|hd|fhd|sd|auto)$"#, options: [.regularExpression, .caseInsensitive]) == nil && seen.insert($0).inserted
        }
        return Array((all.filter { $0.lowercased() == "sub" } + all.filter { $0.lowercased() != "sub" }).prefix(most))
    }
    static func label(_ language: String) -> String {
        switch language.lowercased() {
        case "sub": localized("Subtitled")
        case "dub": localized("Dubbed")
        case "softsub", "hardsub", "raw": language.capitalized
        default: language
        }
    }
    /// One answer with every language's links, each keeping the headers it came with.
    static func merged(_ answers: [(language: String, media: MediaEnvelope)]) -> MediaEnvelope {
        var sources: [VideoSource] = [], subtitles: [SubtitleTrack] = [], files = Set<String>()
        for (index, answer) in answers.enumerated() {
            sources += answer.media.playbackSources.map { source in
                VideoSource(quality: source.quality, videoUrl: source.videoUrl, type: source.type, isDefault: index == 0 && source.isDefault == true,
                            headers: PlaybackSourcePolicy.headers(base: answer.media.headers ?? [:], source: source.headers ?? [:]), accessible: source.accessible, audio: answer.language)
            }
            subtitles += (answer.media.subtitles ?? []).filter { files.insert($0.file).inserted }
        }
        return MediaEnvelope(videoUrl: nil, type: nil, headers: nil, videoSources: sources, subtitles: subtitles, skip: answers.first?.media.skip)
    }
}
