import Combine
import Foundation

struct PlaybackHistoryContext {
    /// The rest is credits.
    static let finishedShare = 0.95
    let provider: String
    let contentUrl: String
    let title: String
    let thumbnail: String?
    let isSerial: Bool
    let episodeIndex: Int?
    let episodeNumber: Int?
    var positionMs: Int64 = 0

    /// Positions are progress only. No duration watched or achievement counters are invented.
    func payload(positionSeconds: Double, durationSeconds: Double, at date: Date = Date()) -> [String: Any]? {
        guard !provider.isEmpty, !contentUrl.isEmpty,
              positionSeconds.isFinite, durationSeconds.isFinite,
              positionSeconds > 0, durationSeconds > 0,
              positionSeconds < Double(Int64.max) / 1000, durationSeconds < Double(Int64.max) / 1000,
              !isSerial || episodeNumber != nil || episodeIndex != nil else { return nil }
        var body: [String: Any] = [
            "provider": provider, "contentUrl": contentUrl, "contentId": contentUrl,
            "title": title, "isSerial": isSerial,
            "positionMs": Int64(min(positionSeconds, durationSeconds) * 1000),
            "durationMs": Int64(durationSeconds * 1000),
            "watchedAt": ISO8601DateFormatter().string(from: date)
        ]
        if let thumbnail { body["thumbnail"] = thumbnail }
        if isSerial {
            if let episodeIndex { body["episodeIndex"] = episodeIndex }
            if let episodeNumber { body["episodeNumber"] = episodeNumber }
        }
        return body
    }
}

/// Where the viewer stopped while a title's page is open. The page keeps the history it was
/// opened with, so without this a second Play would go back to the older place and then save it.
@MainActor
final class WatchedPlaces: ObservableObject {
    @Published private var places: [String: Int64] = [:]

    func keep(_ context: PlaybackHistoryContext, positionSeconds: Double, durationSeconds: Double, scope: String) {
        guard positionSeconds.isFinite, positionSeconds > 0, durationSeconds.isFinite, durationSeconds > 0 else { return }
        places[Self.key(context, scope)] = positionSeconds / durationSeconds < PlaybackHistoryContext.finishedShare ? Int64(positionSeconds * 1000) : 0
    }
    func positionMs(_ context: PlaybackHistoryContext, scope: String) -> Int64? { places[Self.key(context, scope)] }

    /// The index in the list, because every season has its own episode 1.
    private static func key(_ context: PlaybackHistoryContext, _ scope: String) -> String {
        "\(scope)|\(context.isSerial ? context.episodeIndex ?? -1 : -1)"
    }
}
