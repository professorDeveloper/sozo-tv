import Combine
import Foundation

/// The profile's viewing history, shared by Home, the title pages and the player, so that a title
/// goes on from the saved place wherever it was opened from.
@MainActor
final class WatchHistory: ObservableObject {
    static let shared = WatchHistory()
    private static let freshFor: TimeInterval = 60

    /// Newest first: the account's answer with what this Apple TV played since laid over it.
    @Published private var rows: [ContinueWatchingItem] = []
    private var scope: String?
    private var readAt: Date?
    private var played: [Played] = []
    private struct Played { let row: ContinueWatchingItem; var savedAt: Date? }
    private let now: () -> Date

    init(now: @escaping () -> Date = Date.init) { self.now = now }

    /// Whether the account has said what this profile watched. Until then no saved place is not
    /// the same as no place.
    func isKnown(_ scope: String) -> Bool { self.scope == scope && readAt != nil }
    func rows(for scope: String) -> [ContinueWatchingItem] { self.scope == scope ? rows : [] }
    func rows(provider: String, contentUrl: String, scope: String) -> [ContinueWatchingItem] {
        rows(for: scope).filter { $0.provider == provider && $0.contentUrl == contentUrl }
    }

    /// A history that could not be read leaves what was known.
    func load(scope: String, always: Bool = false, read: @escaping @MainActor () async throws -> [ContinueWatchingItem]) async {
        if self.scope != scope { self.scope = scope; rows = []; played = []; readAt = nil }
        if !always, let readAt, now().timeIntervalSince(readAt) < Self.freshFor { return }
        let asked = now()
        guard let answer = try? await read(), !Task.isCancelled, self.scope == scope else { return }
        played.removeAll { $0.savedAt.map { $0 < asked } ?? false }
        rows = played.reduce(answer) { Self.laid($1.row, over: $0) }
        readAt = now()
    }

    func keep(_ context: PlaybackHistoryContext, positionSeconds: Double, durationSeconds: Double, scope: String, at date: Date) {
        guard self.scope == scope, positionSeconds.isFinite, positionSeconds > 0, durationSeconds.isFinite, durationSeconds > 0 else { return }
        let row = ContinueWatchingItem(context, positionMs: Int64(positionSeconds * 1000), durationMs: Int64(durationSeconds * 1000), watchedAt: date)
        played.removeAll { $0.row.isSameEpisode(as: row) }
        played.append(Played(row: row))
        rows = Self.laid(row, over: rows)
    }
    /// The account has what was kept at that moment.
    func saved(at date: Date) {
        if let index = played.firstIndex(where: { $0.row.watchedAt == date }) { played[index].savedAt = now() }
    }
    func removed(_ context: PlaybackHistoryContext, scope: String) {
        guard self.scope == scope else { return }
        let row = ContinueWatchingItem(context, positionMs: 0, durationMs: 0, watchedAt: now())
        rows.removeAll { $0.isSameEpisode(as: row) }; played.removeAll { $0.row.isSameEpisode(as: row) }
    }

    /// Whether a play that began without knowing the history may be saved: never before a place
    /// that was left further on.
    func allows(_ context: PlaybackHistoryContext, positionSeconds: Double, scope: String) -> Bool {
        guard isKnown(scope) else { return false }
        let row = ContinueWatchingItem(context, positionMs: 0, durationMs: 0, watchedAt: now())
        guard let saved = rows.first(where: { $0.isSameEpisode(as: row) }) else { return true }
        return Double(saved.startMs) <= positionSeconds * 1000
    }

    private static func laid(_ row: ContinueWatchingItem, over list: [ContinueWatchingItem]) -> [ContinueWatchingItem] {
        func time(_ row: ContinueWatchingItem) -> Date { row.watchedAt ?? .distantPast }
        // Another device went on with it meanwhile.
        if list.contains(where: { $0.isSameEpisode(as: row) && time($0) > time(row) }) { return list }
        var list = list.filter { !$0.isSameEpisode(as: row) }
        list.insert(row, at: list.firstIndex { time($0) <= time(row) } ?? list.endIndex)
        return list
    }
}

/// Where a title's page stands and where each of its episodes starts.
struct TitleProgress {
    /// This title's, newest first.
    let rows: [ContinueWatchingItem]
    /// The entry the page was opened from, if it was one.
    let opened: PlaybackHistoryContext?

    /// The place in the whole list, which says how many pages to read.
    var index: Int? {
        if let opened { return opened.episodeIndex }
        return rows.first.flatMap { row in row.episodeIndex.map { row.isOver ? $0 + 1 : $0 } }
    }
    /// The episode it was opened for, else the newest one watched, or the next when that is over.
    func episode(in episodes: [Episode]) -> Episode? {
        if let opened { return EpisodeCatalog.resumedEpisode(in: episodes, number: opened.episodeNumber, index: opened.episodeIndex) }
        guard let newest = rows.first, let episode = EpisodeCatalog.resumedEpisode(in: episodes, number: newest.episodeNumber, index: newest.episodeIndex),
              let index = episodes.firstIndex(where: { $0.id == episode.id }) else { return nil }
        return newest.isOver && index + 1 < episodes.count ? episodes[index + 1] : episode
    }
    /// nil is a film.
    func startMs(of episode: Episode?, in episodes: [Episode]) -> Int64 {
        guard let episode else { return rows.first?.startMs ?? opened?.positionMs ?? 0 }
        func names(_ number: Int?, _ index: Int?) -> Bool {
            // The number first: looking through a long list for every tile is slow.
            (number == nil || number == episode.episode) && EpisodeCatalog.resumedEpisode(in: episodes, number: number, index: index)?.id == episode.id
        }
        if let row = rows.first(where: { names($0.episodeNumber, $0.episodeIndex) }) { return row.startMs }
        guard let opened, opened.isSerial, names(opened.episodeNumber, opened.episodeIndex) else { return 0 }
        return opened.positionMs
    }
}
