import Foundation
let data = Data(#"{"items":[{"id":"direct","name":"Direct source","browseOnly":false}]}"#.utf8)
do {
    let providers = try JSONDecoder().decode(ProviderCatalog.self, from: data).items
    assert(providers.count == 1)
    print("PASS: live provider envelope")
} catch { print("FAIL: live provider envelope: \(error)"); exit(1) }

let old = try JSONDecoder().decode(ProviderCatalog.self, from: Data(#"[{"id":"legacy"}]"#.utf8))
assert(old.items.count == 1)
let remote = try JSONDecoder().decode(ProviderCatalog.self, from: Data(#"{"items":[{"id":"phone-only","mode":"client"},{"id":"native","mode":"server"}]}"#.utf8))
assert(remote.items.map(\.mode) == ["client", "server"] && remote.items.allSatisfy { $0.extractor == nil })
print("PASS: legacy compatibility")
let scripted = try JSONDecoder().decode(ProviderCatalog.self, from: Data(#"{"items":[{"id":"vidapi","mode":"hybrid","requiresCfBypass":false,"extractor":{"name":"vidapi","version":2,"scope":"resolveMedia","url":"/extractors/vidapi"}},{"id":"kisskh","mode":"client","requiresCfBypass":true,"extractor":{"name":"kisskh","version":7,"scope":"all"}},{"id":"odd","mode":"hybrid","extractor":{"name":"odd"}}]}"#.utf8)).items
precondition(scripted[0].extractor == SourceExtractor(name: "vidapi", version: 2, scope: "resolveMedia") && scripted[0].extractor?.coversCatalogue == false)
precondition(scripted[1].extractor?.coversCatalogue == true && scripted[1].requiresCfBypass == true)
precondition(scripted[2].extractor?.version == 0 && scripted[2].extractor?.coversCatalogue == false)
print("PASS: a source's script, version and scope are read from the source list")

let hero = try JSONDecoder().decode(MediaCard.self, from: Data(#"{"provider":"vidapi","title":"Featured","thumbnail":"https://image.test/poster.jpg","banner":"https://image.test/backdrop.jpg"}"#.utf8))
assert(hero.banner == "https://image.test/backdrop.jpg")
print("PASS: featured card retains its widescreen banner instead of only its portrait poster")

let media = try JSONDecoder().decode(MediaEnvelope.self, from: Data(#"{"videoUrl":"https://v.test/a.m3u8","subtitles":[{"label":"English","file":"https://s.test/a.srt.txt1","cipher":{"alg":"aes-128-cbc","key":"AmSmZVcH93UQUezi","iv":"ReBKWW8cqdjPEnF6","scope":"cue-text","encoding":"base64"}},{"file":"https://s.test/b.srt","cipher":{"alg":1}}]}"#.utf8))
precondition(media.subtitles?[0].cipher?.key == "AmSmZVcH93UQUezi" && media.subtitles?[0].cipher?.iv == "ReBKWW8cqdjPEnF6")
precondition(media.subtitles?.count == 2 && media.subtitles?[1].cipher == nil)
print("PASS: subtitle cipher survives decoding and a malformed one does not drop the track")

let scriptMedia = try JSONDecoder().decode(MediaEnvelope.self, from: Data(#"{"headers":{"Referer":"https://a.test","X-Count":2,"X-Null":null},"videoSources":[{"videoUrl":"//cdn.test/a b.m3u8","type":"hls","headers":null},{"quality":"no address"},{"videoUrl":"https://cdn.test/b.mp4","isDefault":"yes"}],"subtitles":[{"src":"//s.test/uz.vtt","label":"Uzbek"},{"url":"https://s.test/en.srt","lang":"English"},{"label":"no file"}]}"#.utf8))
precondition(scriptMedia.videoSources?.map(\.videoUrl) == ["https://cdn.test/a b.m3u8", "https://cdn.test/b.mp4"])
precondition(scriptMedia.headers == ["Referer": "https://a.test", "X-Count": "2"])
precondition(scriptMedia.subtitles?.map(\.file) == ["https://s.test/uz.vtt", "https://s.test/en.srt"] && scriptMedia.subtitles?.last?.label == "English")
print("PASS: one odd link, header or subtitle does not lose the others")

precondition(URL(sourceAddress: "https://cdn.test/a b/[x]%20y.mp4?q=ж#t")?.absoluteString == "https://cdn.test/a%20b/%5Bx%5D%20y.mp4?q=%D0%B6#t")
precondition(URL(sourceAddress: "/next", relativeTo: URL(string: "https://a.test/p/q"))?.absoluteString == "https://a.test/next")
print("PASS: addresses are encoded once")
