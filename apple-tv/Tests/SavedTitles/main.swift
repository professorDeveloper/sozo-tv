import Foundation

var clock = Date(timeIntervalSince1970: 0)
var asked: [String] = []
var server: [String: [String]] = ["auth/favorites": ["a"], "auth/lists/watching": ["a"], "auth/lists/watch-later": ["b"], "auth/lists/watched": ["c"], "auth/lists/dropped": ["d"]]
@MainActor func read(_ path: String) async throws -> [String] {
    asked.append(path)
    guard let list = server[path] else { throw URLError(.badServerResponse) }
    return list
}
let saved = SavedTitles(now: { clock })
await saved.load(scope: "p1", read: read)
var statuses: [TitleStatus?] = []
for url in ["a", "b", "c", "d", "e"] { statuses.append(saved.status(url)) }
var favorites = [saved.isFavorite("a"), saved.isFavorite("b")]
precondition(statuses == [.watching, .watchLater, .watched, .dropped, nil] && favorites == [true, false])
precondition(asked.count == 5)
await saved.load(scope: "p1", read: read)
precondition(asked.count == 5, "Every title's page asked for all the lists again, which the server limits")
clock += 301
await saved.load(scope: "p1", read: read)
precondition(asked.count == 10, "A phone may have changed them meanwhile")
print("PASS: the lists are read once and shared by the title pages")

saved.setStatus("a", .dropped)
var now = saved.status("a")
precondition(now == .dropped)
saved.setStatus("c", .watchLater)
now = saved.status("c")
precondition(now == .watchLater, "A watched title can be saved to see again")
saved.setStatus("c", nil)
now = saved.status("c")
precondition(now == nil)
saved.setFavorite("b", true); saved.removed("a", from: "auth/lists/dropped")
favorites = [saved.isFavorite("b")]; now = saved.status("a")
precondition(favorites == [true] && now == nil)
print("PASS: a title is in one list at a time, as on the phone")

asked = []; server["auth/favorites"] = nil
await saved.load(scope: "p2", read: read)
favorites = [saved.isFavorite("a")]; now = saved.status("d")
precondition(favorites == [nil], "Another profile's lists must not show, and an unread list is not an empty one")
precondition(now == .dropped, "One list that fails must not hide the others: \(asked)")
print("PASS: profiles are kept apart; a list that failed stays unknown")

server["auth/favorites"] = ["x"]
await saved.load(scope: "p3") { path in
    if path == "auth/favorites" { await MainActor.run { saved.setFavorite("new", true) }; return ["x"] }
    return try await read(path)
}
favorites = [saved.isFavorite("new")]
precondition(favorites == [true], "An edit made while the list was on its way is newer")
print("PASS: a late answer does not undo the viewer's own change")
