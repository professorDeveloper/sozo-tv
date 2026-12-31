import Foundation

/// What the player offers at a moment of the video: to skip the opening or the credits, or to
/// go on to the next episode.
struct PlayerOffers {
    enum Offer: Equatable {
        case skipIntro(to: Double), skipCredits(to: Double)
        /// Seconds left before the next episode starts by itself.
        case nextEpisode(in: Int)
        case goOn
    }
    enum End { case goOn, ask, leave, stay }
    /// Watching on for this long is an answer too.
    static let window = 10.0
    /// Credits that end this close to the end have nothing after them.
    static let tail = 15.0
    /// A countdown shorter than this, after a jump to the end, gave no chance to cancel.
    static let fairNotice = 3.0

    let times: SkipTimes?
    let hasNext: Bool
    let countsDown: Bool
    private enum Part { case intro, credits, next }
    private var seen: (part: Part, at: Double)?
    private var declined = false

    init(times: SkipTimes?, hasNext: Bool, countsDown: Bool = true) {
        self.times = times; self.hasNext = hasNext; self.countsDown = countsDown
    }

    var isCountingDown: Bool { seen?.part == .next }
    mutating func declineNext() { declined = true; seen = nil }

    /// Call it as the video plays. The countdown runs on the video's clock, so it waits while
    /// the video is paused.
    mutating func offer(at position: Double, duration: Double) -> Offer? {
        guard position.isFinite, position >= 0 else { return nil }
        let length = duration.isFinite && duration > 0 ? duration : nil
        if let intro = times?.intro, position >= intro.start, position < intro.end - 1 {
            return position - firstSeen(.intro, at: position) < Self.window ? .skipIntro(to: intro.end) : nil
        }
        // Credits in the first half are a mistake in the source's numbers.
        let credits = times?.credits.flatMap { credits in length.map { credits.start > $0 / 2 } == true ? credits : nil }
        let closesTheVideo = credits.map { $0.end >= (length ?? .infinity) - Self.tail } ?? false
        if hasNext, countsDown, !declined, let length, length > Self.window * 2 {
            if position >= (closesTheVideo ? credits?.start ?? length : length - Self.window) {
                let began = firstSeen(.next, at: position)
                let left = min(began + Self.window, length) - position
                if left <= 0, position - began >= Self.fairNotice { return .goOn }
                return .nextEpisode(in: max(1, Int(left.rounded(.up))))
            }
        }
        if let credits, !closesTheVideo, position >= credits.start, position < credits.end - 1 {
            return position - firstSeen(.credits, at: position) < Self.window ? .skipCredits(to: credits.end) : nil
        }
        seen = nil
        return nil
    }

    /// What to do once the video has played to its end.
    func atEnd(position: Double) -> End {
        guard hasNext else { return .stay }
        if declined { return .leave }
        if let seen, seen.part == .next, position - seen.at >= Self.fairNotice { return .goOn }
        return .ask
    }

    /// Jumping back inside the same part starts its time again.
    private mutating func firstSeen(_ part: Part, at position: Double) -> Double {
        if let seen, seen.part == part, seen.at <= position { return seen.at }
        seen = (part, position)
        return position
    }
}
