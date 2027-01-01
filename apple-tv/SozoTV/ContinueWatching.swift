import Foundation

struct ContinueWatchingEnvelope: Decodable {
    let items: [ContinueWatchingItem]
    private enum CodingKeys: String, CodingKey { case items }
    private struct Row: Decodable {
        let item: ContinueWatchingItem?
        init(from decoder: Decoder) { item = try? ContinueWatchingItem(from: decoder) }
    }
    /// One malformed row is skipped instead of emptying the whole rail.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = (try c.decodeIfPresent([Row].self, forKey: .items) ?? []).compactMap(\.item)
    }
}
struct ContinueWatchingItem: Decodable, Identifiable {
    let provider: String
    let contentUrl: String
    let title: String?
    let thumbnail: String?
    let isSerial: Bool?
    let episodeNumber: Int?
    let episodeIndex: Int?
    let positionMs: Int64?
    let durationMs: Int64?
    let deletedAt: String?
    var watchedAt: Date?
    var isFinale = false
    /// A manga or a novel, where the position counts pages.
    var isReading = false
    enum CodingKeys: String, CodingKey { case provider, contentUrl, title, thumbnail, isSerial, episodeNumber, episodeIndex, positionMs, durationMs, deletedAt, watchedAt, extra }
    private enum ExtraKeys: String, CodingKey { case finale, mediaType }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        provider = try c.decode(String.self, forKey: .provider)
        contentUrl = try c.decode(String.self, forKey: .contentUrl)
        title = try c.decodeIfPresent(String.self, forKey: .title)
        thumbnail = try c.decodeIfPresent(String.self, forKey: .thumbnail)
        isSerial = try c.decodeIfPresent(Bool.self, forKey: .isSerial)
        let number = (try? c.decode(Double.self, forKey: .episodeNumber))
            ?? (try? c.decode(String.self, forKey: .episodeNumber)).flatMap(Double.init)
        episodeNumber = number.flatMap { Int(exactly: $0) }
        episodeIndex = (try? c.decode(Int.self, forKey: .episodeIndex))
            ?? (try? c.decode(String.self, forKey: .episodeIndex)).flatMap { Int($0) }
        positionMs = try c.decodeIfPresent(Int64.self, forKey: .positionMs)
        durationMs = try c.decodeIfPresent(Int64.self, forKey: .durationMs)
        deletedAt = try c.decodeIfPresent(String.self, forKey: .deletedAt)
        watchedAt = (try? c.decode(String.self, forKey: .watchedAt)).flatMap(Self.date)
        if let extra = try? c.nestedContainer(keyedBy: ExtraKeys.self, forKey: .extra) {
            isFinale = (try? extra.decode(Bool.self, forKey: .finale)) ?? false
            isReading = (try? extra.decode(String.self, forKey: .mediaType)) != nil
        }
    }
    init(_ context: PlaybackHistoryContext, positionMs: Int64, durationMs: Int64, watchedAt: Date) {
        provider = context.provider; contentUrl = context.contentUrl; title = context.title; thumbnail = context.thumbnail
        isSerial = context.isSerial
        episodeNumber = context.isSerial ? context.episodeNumber : nil; episodeIndex = context.isSerial ? context.episodeIndex : nil
        self.positionMs = positionMs; self.durationMs = durationMs; deletedAt = nil
        self.watchedAt = watchedAt; isFinale = context.isFinale
    }
    private static let stamps = [true, false].map { fractional in
        let format = ISO8601DateFormatter()
        if fractional { format.formatOptions.insert(.withFractionalSeconds) }
        return format
    }
    private static func date(_ stamp: String) -> Date? { stamps.lazy.compactMap { $0.date(from: stamp) }.first }
    var id: String { "\(provider)|\(contentUrl)|\(episodeNumber ?? episodeIndex ?? -1)" }
    private var isUsable: Bool {
        !provider.isEmpty && !provider.contains(":") && !contentUrl.isEmpty && !contentUrl.contains("\u{1}")
            && (deletedAt ?? "").isEmpty && !isReading
    }
    private var namesEpisode: Bool { episodeNumber != nil || episodeIndex != nil }
    var isOver: Bool { PlaybackHistoryContext.isOver(positionMs: positionMs ?? 0, durationMs: durationMs ?? 0, isSerial: isSerial == true) }
    /// Where playing it starts: from the beginning again once it is over.
    var startMs: Int64 { isOver ? 0 : max(0, positionMs ?? 0) }
    var canResume: Bool {
        isUsable && (positionMs ?? 0) > 0 && (isSerial != true || namesEpisode) && (durationMs ?? 0) > 0 && !isOver
    }
    /// The episode after this one comes next, or this one does: the phone app files the next
    /// episode, with no time in it, when one ends.
    var isUpNext: Bool {
        guard isUsable, isSerial == true, namesEpisode else { return false }
        return isOver ? !isFinale : (positionMs ?? 0) == 0 && (durationMs ?? 0) == 0
    }
    func isSameEpisode(as other: ContinueWatchingItem) -> Bool {
        guard provider == other.provider, contentUrl == other.contentUrl else { return false }
        guard isSerial == true, other.isSerial == true else { return isSerial != true && other.isSerial != true }
        // Every season may have its own episode 1.
        if let episodeIndex, let index = other.episodeIndex, episodeIndex != index { return false }
        return episodeNumber == other.episodeNumber
    }
    var card: MediaCard { MediaCard(provider: provider, title: title, contentUrl: contentUrl, slug: nil, thumbnail: thumbnail, type: isSerial == true ? "series" : "movie") }
    var context: PlaybackHistoryContext { PlaybackHistoryContext(provider: provider, contentUrl: contentUrl, title: title ?? "", thumbnail: thumbnail, isSerial: isSerial ?? false, episodeIndex: episodeIndex, episodeNumber: episodeNumber, positionMs: startMs) }
}

/// What Home offers to go on with: the newest thing watched of each title, newest first, as on the phone.
enum ContinueWatchingShelf {
    static func cards(_ rows: [ContinueWatchingItem]) -> [ContinueWatchingItem] {
        var titles = Set<String>()
        return Array(rows.filter { !$0.isReading && titles.insert("\($0.provider)|\($0.contentUrl)").inserted }
            .filter { $0.canResume || $0.isUpNext }.prefix(16))
    }
}
