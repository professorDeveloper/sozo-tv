import Foundation

func rows(_ json: String) -> [ContinueWatchingItem] { try! JSONDecoder().decode(ContinueWatchingEnvelope.self, from: Data(json.utf8)).items }
func film(_ url: String) -> PlaybackHistoryContext { PlaybackHistoryContext(provider: "s", contentUrl: url, title: url, thumbnail: nil, isSerial: false, episodeIndex: nil, episodeNumber: nil) }
func part(_ url: String, _ index: Int, _ number: Int) -> PlaybackHistoryContext { PlaybackHistoryContext(provider: "s", contentUrl: url, title: url, thumbnail: nil, isSerial: true, episodeIndex: index, episodeNumber: number) }
func serial(_ url: String, _ index: Int, _ position: Int, _ duration: Int, at: String = "2027-01-01T10:00:00.000Z", extra: String = "") -> String {
    #"{"provider":"s","contentUrl":"\#(url)","isSerial":true,"episodeIndex":\#(index),"episodeNumber":\#(index + 1),"positionMs":\#(position),"durationMs":\#(duration),"watchedAt":"\#(at)"\#(extra)}"#
}
let episodes = (0..<6).map { Episode(episode: $0 + 1, label: nil, mediaRef: "e\($0)", image: nil) }
func progress(_ list: [ContinueWatchingItem], opened: PlaybackHistoryContext? = nil) -> TitleProgress { TitleProgress(rows: list, opened: opened) }

let halfway = progress(rows(#"{"items":[\#(serial("t", 3, 600_000, 1_400_000)),\#(serial("t", 1, 300_000, 1_400_000))]}"#))
precondition(halfway.episode(in: episodes)?.id == "e3" && halfway.startMs(of: episodes[3], in: episodes) == 600_000, "A series opened from a shelf goes on where it stopped")
precondition(halfway.startMs(of: episodes[1], in: episodes) == 300_000 && halfway.startMs(of: episodes[0], in: episodes) == 0)
let over = progress(rows(#"{"items":[\#(serial("t", 3, 1_390_000, 1_400_000))]}"#))
precondition(over.episode(in: episodes)?.id == "e4" && over.index == 4 && over.startMs(of: episodes[3], in: episodes) == 0, "After a finished episode comes the next, and the finished one starts again")
let last = progress(rows(#"{"items":[\#(serial("t", 5, 1_390_000, 1_400_000))]}"#))
precondition(last.episode(in: episodes)?.id == "e5")
let chosen = progress(rows(#"{"items":[\#(serial("t", 3, 600_000, 1_400_000)),\#(serial("t", 1, 300_000, 1_400_000))]}"#), opened: part("t", 1, 2))
precondition(chosen.episode(in: episodes)?.id == "e1" && chosen.index == 1, "An entry of the history opens its own episode, not the newest")
var unread = part("t", 2, 3); unread.positionMs = 50_000
precondition(progress([], opened: unread).startMs(of: episodes[2], in: episodes) == 50_000, "The entry's own place counts while the history is not there")
let movie = progress(rows(#"{"items":[{"provider":"s","contentUrl":"f","positionMs":2400000,"durationMs":6000000}]}"#))
precondition(movie.startMs(of: nil, in: []) == 2_400_000)
precondition(progress(rows(#"{"items":[{"provider":"s","contentUrl":"f","positionMs":5800000,"durationMs":6000000}]}"#)).startMs(of: nil, in: []) == 0, "A finished film starts over")
print("PASS: a title's page knows its episode and its place wherever it was opened from")

let shelf = ContinueWatchingShelf.cards(rows(#"{"items":[\#(serial("a", 4, 600_000, 1_400_000)),\#(serial("a", 3, 100_000, 1_400_000)),\#(serial("b", 1, 1_390_000, 1_400_000)),\#(serial("c", 5, 1_390_000, 1_400_000, extra: #","extra":{"finale":true}"#)),\#(serial("d", 2, 0, 0)),{"provider":"s","contentUrl":"f","positionMs":5900000,"durationMs":6000000},{"provider":"s","contentUrl":"f2","positionMs":5900,"durationMs":6000000},{"provider":"s","contentUrl":"book","isSerial":true,"episodeNumber":1,"episodeIndex":0,"positionMs":5,"durationMs":20,"extra":{"mediaType":"manga"}}]}"#))
precondition(shelf.map(\.contentUrl) == ["a", "b", "d", "f2"], "One card a title; a finished film or series has none: \(shelf.map(\.contentUrl))")
precondition(shelf[0].episodeIndex == 4 && shelf.map(\.isUpNext) == [false, true, true, false])
print("PASS: Home goes on with the newest episode of each title, and with the next one after a finished one")

var clock = ISO8601DateFormatter().date(from: "2027-01-01T12:00:00Z")!
var asked = 0
var answer: String? = nil
@MainActor func read() async throws -> [ContinueWatchingItem] {
    asked += 1
    guard let answer else { throw URLError(.timedOut) }
    return rows(answer)
}
let history = WatchHistory(now: { clock })
await history.load(scope: "p1", read: read)
var known = history.isKnown("p1")
var allowed = history.allows(film("f"), positionSeconds: 30, scope: "p1")
precondition(!known && !allowed, "While the history is not read, no play may take a place it has not seen")
answer = #"{"items":[{"provider":"s","contentUrl":"f","positionMs":2400000,"durationMs":6000000,"watchedAt":"2027-01-01T09:00:00.000Z"}]}"#
await history.load(scope: "p1", read: read)
known = history.isKnown("p1")
var places = [30.0, 2399, 2401].map { history.allows(film("f"), positionSeconds: $0, scope: "p1") }
precondition(known && places == [false, false, true], "The saved place is replaced only from further on")
allowed = history.allows(film("new"), positionSeconds: 3, scope: "p1")
precondition(allowed)
await history.load(scope: "p1", read: read)
precondition(asked == 2, "One answer serves the pages opened within a minute")
print("PASS: a play that began without the history cannot put a saved place back")

history.keep(film("g"), positionSeconds: 100, durationSeconds: 6000, scope: "p1", at: clock)
history.keep(film("f"), positionSeconds: 2500, durationSeconds: 6000, scope: "p1", at: clock + 1)
var order = history.rows(for: "p1").map(\.contentUrl)
precondition(order == ["f", "g"])
clock += 61
await history.load(scope: "p1", read: read)
var place = history.rows(provider: "s", contentUrl: "f", scope: "p1").first?.startMs
precondition(asked == 3 && place == 2_500_000, "An unsent place survives an older answer")
history.saved(at: clock - 60)
clock += 61
answer = #"{"items":[\#(serial("x", 0, 5000, 1_400_000, at: "2027-01-01T12:02:00.000Z"))]}"#
await history.load(scope: "p1", read: read)
order = history.rows(for: "p1").map(\.contentUrl)
precondition(order == ["x", "g"], "What the account has is its own again, the rest still waits: \(order)")
history.keep(part("x", 0, 1), positionSeconds: 3, durationSeconds: 1400, scope: "p1", at: clock - 3600)
place = history.rows(provider: "s", contentUrl: "x", scope: "p1").first?.startMs
precondition(place == 5000, "Another device went on with it meanwhile")
history.removed(part("x", 0, 1), scope: "p1")
var left = history.rows(provider: "s", contentUrl: "x", scope: "p1").count
precondition(left == 0)
await history.load(scope: "p2", read: read)
left = history.rows(for: "p1").count
precondition(left == 0, "Another profile never sees these")
print("PASS: what was just played stays until the account has it")
