import Foundation

func require(_ condition: Bool, _ label: String) { if !condition { print("FAILED: \(label)"); exit(1) } }

@MainActor final class FakeServer: SourceServer {
    var asked: [String] = []
    var answers: [String: Result<String, Error>] = [:]
    func content<T: Decodable>(_ path: String, query: [URLQueryItem], timeout: TimeInterval) async throws -> T {
        asked.append(path + "?" + query.map { "\($0.name)=\($0.value ?? "")" }.joined(separator: "&"))
        guard let answer = answers[path] else { throw APIError.http(404) }
        return try JSONDecoder().decode(T.self, from: Data(try answer.get().utf8))
    }
}
final class FakeDevice: SourceResolving, @unchecked Sendable {
    var asked: [String] = []
    var answer: Result<SourceAnswer, Error> = .failure(SourceFailure(reason: "unset"))
    /// By the language asked for: the answer, and how long it takes.
    var voices: [String: (json: String, seconds: Double)] = [:]
    func call(_ extractor: SourceExtractor, _ function: String, arguments: [Any], timeout: TimeInterval) async throws -> SourceAnswer {
        asked.append("\(extractor.name).\(function)(\(arguments.count))")
        if !voices.isEmpty, let language = (arguments.last as? [String: String])?["lang"] {
            guard let voice = voices[language] else { throw SourceFailure(reason: "no \(language)") }
            try await Task.sleep(for: .seconds(voice.seconds))
            return SourceAnswer(json: Data(voice.json.utf8), refusal: nil)
        }
        return try answer.get()
    }
    func answers(_ json: String, refusal: String? = nil) { answer = .success(SourceAnswer(json: Data(json.utf8), refusal: refusal)) }
}
@MainActor func reason<T>(_ work: () async throws -> T) async -> String {
    do { _ = try await work(); return "no error" } catch { return error is CancellationError ? "cancelled" : error.localizedDescription }
}

let server = FakeServer(), device = FakeDevice()
let vidapi = Provider(id: "vidapi", name: "VixSrc", image: nil, browseOnly: nil, mode: "hybrid", extractor: SourceExtractor(name: "vidapi", version: 2, scope: "resolveMedia"))
let kisskh = Provider(id: "kisskh", name: "KissKH", image: nil, browseOnly: nil, mode: "client", extractor: SourceExtractor(name: "kisskh", version: 7, scope: "all"))
let plain = Provider(id: "asilmedia", name: nil, image: nil, browseOnly: nil, mode: "server")
func content(_ source: Provider, deviceResolvers: Bool = true) -> SourceContent {
    SourceContent(source: source, server: server, resolver: deviceResolvers ? device : nil, routing: SourceRouting(deviceResolvers: deviceResolvers))
}
let onDevice = #"{"videoSources":[{"quality":"Auto","videoUrl":"https://device.test/a.m3u8","type":"hls"}]}"#
let onServer = #"{"videoSources":[{"quality":"Auto","videoUrl":"https://server.test/a.m3u8","type":"hls"}]}"#
let pages = #"{"videoSources":[{"videoUrl":"https://a.test/e/1","type":"iframe"}]}"#

device.answers(onDevice)
server.answers["contents/media"] = .failure(APIError.server(status: 503, code: "SOURCE_DOWN", message: "the source refuses this server"))
require(try await content(vidapi).media("ref").videoSources?.first?.videoUrl == "https://device.test/a.m3u8" && server.asked.isEmpty, "a hybrid source plays from the device without asking the server")
server.answers["contents/home"] = .success(#"{"sections":[]}"#)
_ = try await content(vidapi).home()
require(server.asked == ["contents/home?provider=vidapi"] && device.asked == ["vidapi.resolveMedia(2)"], "its titles still come from the server")
print("PASS: the default source plays although the server is refused")

server.answers["contents/media"] = .success(onServer)
device.answer = .failure(SourceFailure(reason: "site.test refused the request (403)."))
require(try await content(vidapi).media("ref").videoSources?.first?.videoUrl == "https://server.test/a.m3u8", "the server answers when the device cannot")
device.answers(pages)
require(try await content(vidapi).media("ref").videoSources?.first?.videoUrl == "https://server.test/a.m3u8", "or when the device only gets web pages")
server.answers["contents/media"] = .failure(APIError.http(503))
require(await reason { try await content(vidapi).media("ref") }.contains("only offers web pages"), "when both fail the device's reason is told")
device.answer = .failure(SourceFailure(reason: "The title was removed."))
require(await reason { try await content(vidapi).media("ref") } == "The title was removed.", "the source's own words")
server.asked = []
device.answer = .failure(CancellationError())
require(await reason { try await content(vidapi).media("ref") } == "cancelled" && server.asked.isEmpty, "leaving does not start a server request")
print("PASS: device first, server second, and the source's own reason last")

server.asked = []; device.asked = []
device.answers(#"{"sections":[{"key":"new","label":"New","items":[{"title":"One","contentUrl":"u"}]}]}"#)
require(try await content(kisskh).home().sections.first?.items.first?.title == "One", "home")
device.answers(#"{"items":[{"title":"Hit"}],"hasMore":true}"#)
let hits = try await content(kisskh).search("x", page: 2)
require(hits.items.count == 1 && hits.hasMore == true, "search")
device.answers(#"{"title":"One","isSerial":true}"#)
require(try await content(kisskh).detail("u").title == "One", "detail")
device.answers(#"{"episodes":[{"episode":"1","mediaRef":"e1"}]}"#)
require(try await content(kisskh).episodes("u", page: 1).episodes?.first?.episode == 1, "episodes")
require(device.asked == ["kisskh.getHome(0)", "kisskh.search(2)", "kisskh.getDetail(1)", "kisskh.getEpisodes(2)"] && server.asked.isEmpty, "a phone source is browsed on the device alone: \(device.asked) \(server.asked)")
device.answers(#"{"sections":[]}"#, refusal: "kisskh.test asks for a check in a web browser, which Apple TV does not have.")
require(await reason { try await content(kisskh).home() }.hasPrefix("kisskh.test asks for a check"), "an empty page after a refusal is not shown as an empty source")
device.answers(#"{"items":[]}"#)
require(try await content(kisskh).search("nothing", page: 1).items.isEmpty, "an honest empty search stays empty")
device.answers("null")
require(await reason { try await content(kisskh).home() } == SourceReason.unreadable, "an answer of the wrong shape")
device.answers(pages)
require(await reason { try await content(kisskh).media("ref") }.contains("only offers web pages") && server.asked.isEmpty, "no server fallback for a phone source")
print("PASS: phone sources are browsed and played through their script")

device.asked = []; server.asked = []
server.answers["contents/media"] = .success(onServer); server.answers["contents/episodes"] = .success(#"{"episodes":[]}"#)
_ = try await content(plain).media("a&b"); _ = try await content(plain).episodes("https://x.test/1", page: 3)
require(device.asked.isEmpty && server.asked == ["contents/media?provider=asilmedia&ref=a&b&lang=sub", "contents/episodes?provider=asilmedia&url=https://x.test/1&page=3&size=100"], "server sources are untouched: \(server.asked)")
server.asked = []
let away = await reason { try await content(vidapi, deviceResolvers: false).media("ref") }
require(away.contains("VixSrc is not available on Apple TV") && server.asked.isEmpty, "a store build says why a saved title does not open: \(away)")
print("PASS: server sources are unchanged and a store build explains itself")

server.answers["contents/providers"] = .success(#"{"items":[{"id":"vidapi","mode":"hybrid","extractor":{"name":"vidapi","version":2,"scope":"resolveMedia"}},{"id":"vidapi"}]}"#)
let directory = SourceDirectory()
server.asked = []
require(try await directory.source("vidapi", for: "p1", from: server).extractor?.version == 2, "the list knows the source's script")
let gone = try await directory.source("gone", for: "p1", from: server)
require(gone.id == "gone" && gone.mode == nil && server.asked.count == 1, "one request serves the whole profile")
_ = try await directory.source("vidapi", for: "p2", from: server)
require(server.asked.count == 2, "another profile may see other sources")
print("PASS: a title opened from history finds how its source works")

for (name, message, refusal, expected) in [
    ("Error", "SOURCE_GONE: Removed by the source.", nil, "Removed by the source."),
    ("Error", "Try again later.", "a.test refused the request (403).", "Try again later."),
    ("TypeError", "undefined is not an object", "a.test refused the request (403).", "a.test refused the request (403)."),
    ("TypeError", "undefined is not an object", nil, SourceReason.unreadable),
    ("Error", "animedia: home returned no rows", "a.test refused the request (403).", "a.test refused the request (403)."),
    ("Error", "animedia: home returned no rows", nil, "animedia: home returned no rows"),
    ("Timeout", "The source did not answer in time.", nil, "The source did not answer in time."),
    ("Error", "", nil, SourceReason.unreadable)
] as [(String, String, String?, String)] {
    require(SourceReason.text(name: name, message: message, refusal: refusal) == expected, "\(name) \(message) → \(SourceReason.text(name: name, message: message, refusal: refusal))")
}
require(SourceReason.text(name: "Error", message: String(repeating: "long ", count: 100), refusal: nil).count == 220, "long messages are cut")
print("PASS: reasons are sentences for the viewer, not errors for a programmer")

let listed = try JSONDecoder().decode(EpisodePage.self, from: Data(#"{"episodes":[{"episode":1,"mediaRef":"e1","availableLangs":["dub","sub","720p",null,"dub"]},{"episode":2,"mediaRef":"e2","availableLangs":["1080p","auto"]},{"episode":3,"mediaRef":"e3"}]}"#.utf8)).episodes!
require(listed.map(MediaLanguages.of) == [["sub", "dub"], [], []], "qualities are not voices: \(listed.map(MediaLanguages.of))")
func voice(_ name: String, _ header: String) -> String { #"{"headers":{"Referer":"\#(header)"},"videoSources":[{"quality":"720p","videoUrl":"https://device.test/\#(name).m3u8","type":"hls"}],"subtitles":[{"label":"English","file":"https://device.test/en.vtt"}]}"# }
device.voices = ["sub": (voice("sub", "a"), 0.05), "dub": (voice("dub", "b"), 0)]
let both = try await content(kisskh).media("ref", languages: ["sub", "dub"])
require(both.playbackSources.map(\.audio) == ["sub", "dub"] && both.playbackSources.map(\.headers) == [["Referer": "a"], ["Referer": "b"]] && both.subtitles?.count == 1, "both voices, each with its own headers")
device.voices = ["dub": (voice("dub", "b"), 0)]
require(try await content(kisskh).media("ref", languages: ["sub", "dub"]).playbackSources.map(\.audio) == ["dub"], "one voice that fails does not cost the other")
device.voices = ["sub": (voice("sub", "a"), 0.05), "dub": (voice("dub", "b"), 30)]
var hurried = content(kisskh); hurried.otherLanguagesTimeout = .milliseconds(100)
let began = Date()
require(try await hurried.media("ref", languages: ["sub", "dub"]).playbackSources.map(\.audio) == ["sub"] && Date().timeIntervalSince(began) < 5, "a slow second voice does not hold the episode back")
device.voices = ["raw": (voice("raw", "c"), 0)]
require(await reason { try await content(kisskh).media("ref", languages: ["sub", "dub"]) } == "no sub", "the first voice's reason when none answers")
require(try await content(kisskh).media("ref", languages: ["raw"]).playbackSources.first?.audio == nil, "a single voice is asked for by its name and needs no label")
print("PASS: every voice an episode has is offered")
