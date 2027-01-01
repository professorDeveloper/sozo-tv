import Foundation

/// What Home last showed. Coming back to it within half an hour finds it as it was left.
struct HomeVisit {
    static let freshFor: TimeInterval = 1800
    let scope: String
    let source: String
    let at: Date

    /// `source` is the one the profile has chosen; nil keeps what is shown.
    func stillHolds(scope: String, source: String?, now: Date = Date()) -> Bool {
        self.scope == scope && (source ?? self.source) == self.source && (0..<Self.freshFor).contains(now.timeIntervalSince(at))
    }
}
