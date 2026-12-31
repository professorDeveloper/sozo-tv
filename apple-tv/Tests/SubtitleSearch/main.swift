import Foundation

precondition(SubtitleSubject.searchable("Breaking Bad (2008) [Uzbek dub]  1080p ") == "Breaking Bad 1080p")
precondition(SubtitleSubject.imdbID(in: "vidapi:tv:tt0903747:1396:2:1") == "tt0903747")
precondition(SubtitleSubject.imdbID(in: "https://a.test/battt12345") == nil && SubtitleSubject.imdbID(in: "fixture:1") == nil && SubtitleSubject.imdbID(in: nil) == nil)
let series = SubtitleSubject(title: "Breaking Bad", isSerial: true, season: 2, episode: 1)
let asked = SubtitleSearch.query(series, imdbID: "tt0903747", want: "ru").map { "\($0.name)=\($0.value ?? "")" }
precondition(asked == ["id=tt0903747", "type=tv", "language=", "want=ru", "season=2", "episode=1"], "\(asked)")
let film = SubtitleSubject(title: "Heat", isSerial: false)
precondition(SubtitleSearch.query(film, imdbID: "tt0113277", want: "en").map(\.name) == ["id", "type", "language", "want"])
let lookup = SubtitleSearch.imdbLookup(title: "Tom & Jerry/2", isSerial: true)!
precondition(lookup.absoluteString == "https://v3-cinemeta.strem.io/catalog/series/top/search=Tom%20%26%20Jerry%2F2.json", lookup.absoluteString)
precondition(SubtitleSearch.imdbLookup(title: "", isSerial: true) == nil)
precondition(SubtitleSearch.imdbID(fromLookup: Data(#"{"metas":[{"id":"kitsu:1"},{"name":"no id"},{"id":"tt0903747"}]}"#.utf8)) == "tt0903747")
precondition(SubtitleSearch.imdbID(fromLookup: Data(#"{"metas":[]}"#.utf8)) == nil && SubtitleSearch.imdbID(fromLookup: Data("<html>".utf8)) == nil)
print("PASS: the title is found by its IMDb number, and only the title is sent to the film index")

// What the index really answers for the Uzbek film "Shaytanat", which it does not know.
let strangers = Data(#"{"metas":[{"id":"tt16539454","name":"Pushpa: The Rule - Part 2","releaseInfo":"2024"},{"id":"tt1588170","name":"I Saw the Devil","releaseInfo":"2010"}]}"#.utf8)
precondition(SubtitleSearch.imdbID(fromLookup: strangers, title: "Shaytanat", year: 1998) == nil, "Another film's subtitles are worse than none")
precondition(SubtitleSearch.imdbID(fromLookup: strangers, title: "I Saw the Devil", year: 2011) == "tt1588170")
precondition(SubtitleSearch.imdbID(fromLookup: strangers, title: "Shaytanat") == "tt16539454", "Without a year the first one stands")
let remakes = Data(#"{"metas":[{"id":"tt0000001","name":"Dune","releaseInfo":"2020"},{"id":"tt1160419","name":"Dune","releaseInfo":"2021"},{"id":"tt0903747","name":"Breaking Bad","releaseInfo":"2008–2013"}]}"#.utf8)
precondition(SubtitleSearch.imdbID(fromLookup: remakes, title: "Dune", year: 2021) == "tt1160419")
precondition(SubtitleSearch.imdbID(fromLookup: remakes, title: "breaking bad", year: 2012, isSerial: true) == "tt0903747", "Sources give a later season its own year")
precondition(SubtitleSearch.imdbID(fromLookup: remakes, title: "breaking bad", year: 2012) == nil)
print("PASS: a title the film index does not know is not taken for another one")


let answer = try JSONDecoder().decode(OnlineSubtitles.self, from: Data(#"""
{"items":[{"label":"English","file":"https://s.test/1","language":"eng","kind":"captions","default":true},
{"label":"English","file":"https://s.test/2","language":"eng"},{"label":"English","file":"https://s.test/1","language":"eng"},
{"label":"Portuguese (BR)","file":"https://s.test/3","language":"pob"},{"label":"Russian","file":"https://s.test/4","language":"rus"},
{"label":"No file"},{"label":"Plain","file":"http://s.test/5","language":"ger"},{"label":"German","url":"https://s.test/6","lang":"ger","hearingImpaired":true},
{"label":"Arabic","file":"https://s.test/7","language":"ara"}]}
"""#.utf8)).items
precondition(answer.map(\.language) == ["en", "en", "pt", "ru", "de", "ar"], "\(answer.map(\.language))")
precondition(answer.map(\.variant) == [1, 2, 1, 1, 1, 1] && answer[4].hearingImpaired)
precondition(SubtitleSearch.ordered(answer, chosen: "ru", app: "de").map(\.language) == ["ru", "de", "en", "en", "ar", "pt"])
precondition(SubtitleSearch.ordered(answer, chosen: "en", app: "en").map(\.url) == ["https://s.test/1", "https://s.test/2", "https://s.test/7", "https://s.test/6", "https://s.test/3", "https://s.test/4"])
precondition(answer[1].title == "English · 2" && answer[0].track.isFound && answer[0].track.language == "en")
precondition(["rus", "ru", "RU", "zht", "uzb", "", "xx"].map(SubtitleSearch.code) == ["ru", "ru", "ru", "zh", "uz", "", "xx"])
print("PASS: files come in the chosen language, then the app's, English and the rest")

precondition(SubtitleSearch.translationTarget(app: "en") == "uz" && SubtitleSearch.translationTarget(app: "tr") == "tr")
precondition(SubtitleSearch.translationSource(answer, target: "uz")?.url == "https://s.test/1")
precondition(SubtitleSearch.translationSource(answer.filter { $0.language != "en" }, target: "pt")?.language == "ru")
precondition(SubtitleSearch.translationSource([], target: "uz") == nil)
print("PASS: a translation starts from English when there is an English file")

func track(_ label: String?, _ file: String, _ language: String? = nil) -> SubtitleTrack { SubtitleTrack(label: label, file: file, language: language) }
let tracks = [track("English", "e"), track("Русский", "r"), track("O‘zbekcha", "u"), track("Portuguese (Brazil)", "p"), track("Full", "f", "tur")]
func pick(_ remembered: SubtitleTrack?) -> String? { SubtitleChoice.index(in: tracks, remembered: remembered).map { tracks[$0].file } }
precondition(pick(nil) == nil && pick(track("english", "x")) == "e" && pick(track("Russian (SDH)", "x")) == "r")
precondition(pick(track("Russian · 2", "x", "ru")) == "r" && pick(track("Uzbek", "x")) == "u" && pick(track(nil, "x", "tr")) == "f")
precondition(pick(track("Portuguese", "x")) == "p" && pick(track("Klingon", "x")) == nil && pick(track("Forced", "x")) == nil)
precondition(pick(track("English", "u")) == "u", "The same file wins over the same name")
print("PASS: the subtitle chosen once is found again on another link or episode")
