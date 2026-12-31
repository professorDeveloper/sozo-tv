import Combine
import Foundation

/// Where a title stands for the viewer. The server keeps a title in one of these at a time, and
/// the names are its own.
enum TitleStatus: String, CaseIterable, Identifiable {
    case watching, watchLater = "watch-later", watched, dropped
    var id: String { rawValue }
    var path: String { "auth/lists/\(rawValue)" }
}

/// The profile's lists by address, so that every title's page does not ask for all of them: the
/// server allows about one such request every two seconds.
@MainActor
final class SavedTitles: ObservableObject {
    static let shared = SavedTitles()
    static let favorites = "auth/favorites"
    private static let freshFor: TimeInterval = 300

    /// nil until a list has been read; a list that could not be read stays nil.
    @Published private var held: [String: Set<String>] = [:]
    private var scope: String?
    private var readAt: [String: Date] = [:]
    private var generation: UInt64 = 0
    private let now: () -> Date

    init(now: @escaping () -> Date = Date.init) { self.now = now }

    func isFavorite(_ url: String) -> Bool? { held[Self.favorites]?.contains(url) }
    func status(_ url: String) -> TitleStatus? { TitleStatus.allCases.first { held[$0.path]?.contains(url) == true } }

    /// Reads the lists that are not known or not fresh. `read` answers with a list's addresses.
    func load(scope: String, read: @escaping @MainActor (String) async throws -> [String]) async {
        if self.scope != scope { self.scope = scope; held = [:]; readAt = [:]; generation &+= 1 }
        for path in [Self.favorites] + TitleStatus.allCases.map(\.path) {
            if let at = readAt[path], now().timeIntervalSince(at) < Self.freshFor { continue }
            let before = generation
            let urls = try? await read(path)
            guard !Task.isCancelled, self.scope == scope else { return }
            // An edit made meanwhile is newer than this answer.
            guard let urls, before == generation else { continue }
            held[path] = Set(urls); readAt[path] = now()
        }
    }

    func setFavorite(_ url: String, _ saved: Bool) { edit { change(Self.favorites, url, saved) } }

    /// Mirrors what the server does: Watch later leaves Watched alone, as a title to see again.
    func setStatus(_ url: String, _ status: TitleStatus?) {
        edit {
            for other in TitleStatus.allCases where other != status && !(status == .watchLater && other == .watched) { change(other.path, url, false) }
            if let status { change(status.path, url, true) }
        }
    }
    /// A list was changed somewhere else, such as the library.
    func removed(_ url: String, from path: String) { edit { change(path, url, false) } }

    private func edit(_ work: () -> Void) { generation &+= 1; work() }
    private func change(_ path: String, _ url: String, _ present: Bool) {
        if present { held[path, default: []].insert(url) } else { held[path]?.remove(url) }
    }
}
