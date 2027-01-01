import Foundation

/// What to do by itself when a link does not play: the next link, then one fresh resolve,
/// and only then the error.
struct PlaybackLadder {
    enum Step: Equatable { case play(VideoSource), resolveAgain, giveUp }

    /// A dead link can take the whole start timeout, so the viewer is not kept through all of them.
    static let linksBeforeResolving = 3
    static let linksAfterResolving = 2
    /// A link that ran this long and then stopped is a new problem, usually an expired one.
    static let healthySeconds = 60.0

    private var links: [VideoSource]
    private var failures: [String: PlaybackFailure] = [:]
    private var tried = 0
    private var resolvedAgain = false

    init(links: [VideoSource]) { self.links = links }

    mutating func next(after failed: VideoSource, failure: PlaybackFailure, playedSeconds: Double) -> Step {
        // Another link needs the same internet connection.
        if failure == .offline { return .giveUp }
        if playedSeconds >= Self.healthySeconds {
            // The other links are as old as this one, and may be another language.
            failures = [failed.videoUrl: failure]; tried = 0; resolvedAgain = true
            return .resolveAgain
        }
        failures[failed.videoUrl] = failure
        tried += 1
        if tried < (resolvedAgain ? Self.linksAfterResolving : Self.linksBeforeResolving),
           let link = first(of: links.filter { failures[$0.videoUrl] == nil }, like: failed) { return .play(link) }
        // New addresses for files of the wrong kind would fail the same way.
        guard !resolvedAgain, failures.values.contains(where: { $0 != .unsupported && $0 != .insecure }) else { return .giveUp }
        resolvedAgain = true
        return .resolveAgain
    }

    /// Without fresh links, the old ones nobody tried yet are all that is left.
    mutating func resolveFailed() -> Step {
        tried = 0
        return links.first { failures[$0.videoUrl] == nil }.map(Step.play) ?? .giveUp
    }

    /// Goes on with what the fresh resolve found, starting from the kind of link the viewer had.
    mutating func adopt(_ fresh: [VideoSource], after failed: VideoSource) -> Step {
        links = fresh; tried = 0
        // The same address again is worth one try only when it may have been the network.
        failures = failures.filter { ![.timedOut, .stalled, .generic].contains($0.value) }
        let candidates = fresh.filter { failures[$0.videoUrl] == nil }
        guard let link = candidates.first(where: { $0.quality == failed.quality && $0.type == failed.type && $0.audio == failed.audio })
                ?? first(of: candidates, like: failed) else { return .giveUp }
        return .play(link)
    }
    /// The same voice while there is one.
    private func first(of links: [VideoSource], like failed: VideoSource) -> VideoSource? {
        links.first { $0.audio == failed.audio } ?? links.first
    }
}

/// What the player reports when a link stops working.
struct PlaybackTrouble {
    let failure: PlaybackFailure
    /// nil when the link never started.
    let position: Double?
    let playedSeconds: Double
    /// nil when neither the viewer nor the app had pressed Play yet.
    let wantsPlay: Bool?
}

enum PlaybackPosition {
    /// The place to go on from. The player's own clock reads 0 while the first seek is still
    /// loading and once an item has failed, and neither means the viewer went back to the start.
    static func kept(current: Double?, lastSeen: Double?, resumingTo target: Double?) -> Double? {
        if let target { return target }
        let known = [current, lastSeen].compactMap { $0 }.filter { $0.isFinite && $0 >= 0 }
        return known.first { $0 > 0 } ?? known.first
    }
    /// Whether the jump to the saved place is over. AVPlayer calls it unfinished both when the
    /// viewer jumped elsewhere meanwhile and when nothing at that place loads; in the second
    /// case the clock still reads 0.
    static func landed(seekFinished: Bool, at current: Double) -> Bool { seekFinished || current > 0 }
    static func milliseconds(_ seconds: Double?) -> Int64? {
        guard let seconds, seconds.isFinite, seconds >= 0, seconds < Double(Int64.max) / 1000 else { return nil }
        return Int64(seconds * 1000)
    }
}
