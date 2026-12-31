import Foundation

/// Season grouping never changes the provider's episode/history number or media reference.
enum EpisodeCatalog {
    static func season(of episode: Episode) -> Int? {
        if let season = episode.season, season >= 0 { return season }
        if let ref = episode.mediaRef, ref.hasPrefix("vidapi:tv:") {
            let pieces = ref.split(separator: ":", omittingEmptySubsequences: false)
            if pieces.count == 6, let season = Int(pieces[4]), season >= 0 { return season }
        }
        guard let label = episode.label,
              let range = label.range(of: #"(?i)^\s*S(\d+)\s*E\d+"#, options: .regularExpression) else { return nil }
        let prefix = String(label[range]).uppercased()
        return Int(prefix.drop(while: { $0 != "S" }).dropFirst().prefix(while: { $0.isNumber }))
    }
    static func seasons(in episodes: [Episode]) -> [Int] {
        Array(Set(episodes.compactMap { season(of: $0) })).sorted()
    }
    static func episodes(in episodes: [Episode], season: Int?) -> [Episode] {
        episodes.filter { self.season(of: $0) == season }
    }
    static func resumedEpisode(in episodes: [Episode], number: Int?, index: Int?) -> Episode? {
        if let index, episodes.indices.contains(index), number == nil || episodes[index].episode == number { return episodes[index] }
        guard let number else { return nil }
        let matches = episodes.filter { $0.episode == number }
        return matches.count == 1 ? matches[0] : nil
    }

    /// The season and the number inside it, which is what a subtitle search goes by. Some sources
    /// start again at 1 every season, others count through the whole show.
    static func place(of episode: Episode, in episodes: [Episode]) -> (season: Int?, episode: Int?) {
        if let named = named(episode) { return named }
        let season = season(of: episode)
        guard let number = episode.episode, number > 0 else { return (season, nil) }
        guard let season else { return (nil, number) }
        var numbers: [Int: [Int]] = [:]
        for other in episodes where named(other) == nil {
            if let season = self.season(of: other), let number = other.episode, number > 0 { numbers[season, default: []].append(number) }
        }
        var last = 0
        for key in numbers.keys.sorted() {
            guard let least = numbers[key]?.min(), let most = numbers[key]?.max() else { continue }
            if key == season { return (season, last > 0 && least == last + 1 ? number - last : number) }
            last = most
        }
        return (season, number)
    }
    private static func named(_ episode: Episode) -> (season: Int?, episode: Int?)? {
        if let ref = episode.mediaRef, ref.range(of: #"^(vidapi|vidsrcbuzz|primesrc):tv:.*:\d+:\d+$"#, options: .regularExpression) != nil {
            let pieces = ref.split(separator: ":").suffix(2).compactMap { Int($0) }
            if pieces.count == 2 { return (pieces[0], pieces[1]) }
        }
        guard let label = episode.label, let range = label.range(of: #"(?i)\bS\s*\d{1,3}\s*[.\-_ ]?\s*E\s*\d{1,4}\b"#, options: .regularExpression) else { return nil }
        let numbers = label[range].split { !$0.isNumber }.compactMap { Int($0) }
        return numbers.count == 2 ? (numbers[0], numbers[1]) : nil
    }
}
