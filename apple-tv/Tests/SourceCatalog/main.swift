import Foundation
let catalog = try JSONDecoder().decode(ProviderCatalog.self, from: Data(#"{"items":[{"id":"z","name":"Zulu","mode":"server","category":"anime","lang":"ja"},{"id":"a","name":"Alpha","mode":"server","category":"movies","lang":"en"},{"id":"a","name":"Duplicate"},{"id":"phone","mode":"client"},{"id":"browse","browseOnly":true},{"id":""}]}"#.utf8)).items
precondition(SourceCatalog.unique(catalog).count == 4)
precondition(SourceCatalog.filtered(catalog, query: "").map(\.id) == ["a","z"])
precondition(SourceCatalog.filtered(catalog, query: "JAPANESE").map(\.id) == ["z"])
precondition(SourceCatalog.filtered(catalog, query: "", category: "movies", language: "en").map(\.id) == ["a"])
precondition(SourceCatalog.filtered(catalog, query: "missing").isEmpty)
precondition(SourceCatalog.defaultID(catalog) == "z")
print("PASS: source identity deduplication; native eligibility; search; category/language filters; default selection")

let vid = try JSONDecoder().decode(Provider.self, from: Data(#"{"id":"vidapi","mode":"server"}"#.utf8))
precondition(SourceCatalog.defaultID(catalog + [vid]) == "vidapi")
print("PASS: VidAPI is the default for new profiles while saved choices remain separate")

precondition(SourceCatalog.selectedID(catalog + [vid], preferred: "gone") == "vidapi")
precondition(SourceCatalog.selectedID(catalog + [vid], preferred: "phone") == "vidapi")
precondition(SourceCatalog.selectedID(catalog + [vid], preferred: "a") == "a")
print("PASS: removed or phone-only saved providers fall back to an available TV source")

let scripted = try JSONDecoder().decode(ProviderCatalog.self, from: Data(#"{"items":[{"id":"vidapi","mode":"hybrid","extractor":{"name":"vidapi","version":2,"scope":"resolveMedia"}},{"id":"kisskh","name":"KissKH","mode":"client","extractor":{"name":"kisskh","version":7,"scope":"all"}},{"id":"server","mode":"server","extractor":{"name":"server","version":1,"scope":"all"}},{"id":"old","name":"Old"},{"id":"primesrc","mode":"hybrid","requiresCfBypass":true,"extractor":{"name":"primesrc","version":1,"scope":"resolveMedia"}},{"id":"phone","name":"Phone","mode":"client"},{"id":"links","mode":"client","extractor":{"name":"links","version":1,"scope":"resolveMedia"}},{"id":"browse","mode":"server","browseOnly":true},{"id":"hdhub4u","mode":"client","extractor":{"name":"hdhub4u","version":1,"scope":"all"}}]}"#.utf8)).items
func named(_ id: String) -> Provider { scripted.first { $0.id == id }! }
let full = SourceRouting(deviceResolvers: true), store = SourceRouting(deviceResolvers: false)
precondition(SourceCatalog.available(scripted, routing: full).map(\.id) == ["vidapi", "kisskh", "server", "old"])
precondition(SourceCatalog.available(scripted, routing: store).map(\.id) == ["server", "old"])
precondition(SourceCatalog.defaultID(scripted, routing: full) == "vidapi" && SourceCatalog.defaultID(scripted, routing: store) == "server")
precondition(SourceCatalog.selectedID(scripted, preferred: "kisskh", routing: store) == "server")
print("PASS: with source scripts VidAPI and phone sources are offered; a store build keeps to the server's sources")

precondition(full.media(named("vidapi")) == .deviceThenServer && full.catalogue(named("vidapi")) == .server)
precondition(full.media(named("kisskh")) == .device && full.catalogue(named("kisskh")) == .device)
precondition(full.media(named("server")) == .server && full.catalogue(named("server")) == .server)
precondition(["vidapi", "kisskh"].allSatisfy { store.media(named($0)) == .server && store.catalogue(named($0)) == .server })
print("PASS: links and titles are asked for where the source list says")

let reasons = Dictionary(uniqueKeysWithValues: SourceCatalog.leftOut(scripted, routing: full).map { ($0.source.id, $0.reason) })
precondition(Set(reasons.keys) == ["primesrc", "phone", "links", "browse", "hdhub4u"] && reasons.values.allSatisfy { !$0.isEmpty })
precondition(reasons["primesrc"]?.contains("web page") == true && reasons["hdhub4u"]?.contains("MKV") == true)
precondition(SourceCatalog.available(scripted, routing: full).count + reasons.count == scripted.count)
print("PASS: every source that is left out says why")
