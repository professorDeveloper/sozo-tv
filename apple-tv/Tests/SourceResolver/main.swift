import Foundation

struct Stub {
    var status = 200
    var body = Data()
    var headers = ["Content-Type": "text/html"]
    var redirect: String?
    var delay = 0.0
    init(_ text: String = "", status: Int = 200, type: String = "text/html", headers: [String: String] = [:], redirect: String? = nil, delay: Double = 0) {
        body = Data(text.utf8); self.status = status; self.redirect = redirect; self.delay = delay
        self.headers = headers.merging(["Content-Type": type]) { a, _ in a }
    }
}
/// Stands in for the web: nothing in this check leaves the Mac.
final class FakeWeb: URLProtocol, @unchecked Sendable {
    static let lock = NSLock()
    static var seen: [URLRequest] = []
    static var stopped = 0
    static var handler: (URLRequest) -> Stub = { _ in Stub(status: 404) }
    private var ended = false
    static func requests(_ path: String) -> [URLRequest] { lock.withLock { seen.filter { $0.url?.path == path } } }
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        var request = request
        if let stream = request.httpBodyStream {
            stream.open(); defer { stream.close() }
            var body = Data(), buffer = [UInt8](repeating: 0, count: 1024)
            while stream.hasBytesAvailable { let n = stream.read(&buffer, maxLength: 1024); if n <= 0 { break }; body.append(buffer, count: n) }
            request.httpBody = body
        }
        let stub = Self.lock.withLock { () -> Stub in Self.seen.append(request); return Self.handler(request) }
        DispatchQueue.global().asyncAfter(deadline: .now() + stub.delay) { [self] in
            guard !Self.lock.withLock({ ended }) else { return }
            var headers = stub.headers
            if let target = stub.redirect { headers["Location"] = target }
            let response = HTTPURLResponse(url: request.url!, statusCode: stub.status, httpVersion: "HTTP/1.1", headerFields: headers)!
            if let target = stub.redirect {
                var next = URLRequest(url: URL(string: target, relativeTo: request.url)!.absoluteURL)
                next.httpMethod = request.httpMethod
                client?.urlProtocol(self, wasRedirectedTo: next, redirectResponse: response)
            }
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: stub.body)
            client?.urlProtocolDidFinishLoading(self)
        }
    }
    override func stopLoading() { Self.lock.withLock { ended = true; Self.stopped += 1 } }
    static var configuration: URLSessionConfiguration {
        let value = URLSessionConfiguration.ephemeral
        value.protocolClasses = [FakeWeb.self]
        return value
    }
}

func require(_ condition: Bool, _ label: String) { if !condition { print("FAILED: \(label)"); exit(1) } }
func object(_ answer: SourceAnswer) -> [String: Any] { (try? JSONSerialization.jsonObject(with: answer.json)) as? [String: Any] ?? [:] }
func failure(_ work: () async throws -> SourceAnswer) async -> Error? {
    do { _ = try await work(); return nil } catch { return error }
}
/// Test hosts have no DNS entry; only the address rule itself matters here.
@Sendable func literalPrivate(_ host: String) -> Bool { host.hasSuffix(".test") ? false : PrivateAddress.contains(host) }

let folder = URL(fileURLWithPath: CommandLine.arguments[1])
let runtimeCode = try String(contentsOf: folder.appendingPathComponent("runtime.js"), encoding: .utf8)
let fakeCode = try String(contentsOf: folder.appendingPathComponent("extractor.js"), encoding: .utf8)

FakeWeb.handler = { request in
    switch (request.httpMethod ?? "GET", request.url!.path) {
    case (_, "/"): return Stub(#"<div><a class="card" href="/title/1">First &amp; only</a><a class="other" href="/x">No</a></div>"#)
    case ("POST", "/search"): return Stub(#"{"found":[{"title":"Hit"}]}"#, type: "application/json; charset=utf-8")
    case (_, "/old"): return Stub(status: 302, redirect: "/new")
    case (_, "/new"): return Stub("moved", headers: ["X-Mixed-Case": "yes"])
    case (_, "/login"): return Stub(status: 302, redirect: "/inside")
    case (_, "/set"): return Stub("ok", headers: ["Set-Cookie": "jar=1; Path=/"])
    case (_, "/echo"): return Stub(request.value(forHTTPHeaderField: "Cookie") ?? "none")
    case (_, "/bytes"): var stub = Stub(type: "application/octet-stream"); stub.body = Data([0, 255, 128]); return stub
    case (_, "/to-router"): return Stub(status: 302, redirect: "http://10.0.0.1/admin")
    case (_, "/huge"): var stub = Stub(); stub.body = Data(count: ResolverFetch.maximumBytes + 1); return stub
    case (_, "/refused"): return Stub("<h1>no</h1>", status: 403)
    case (_, "/slow"): return Stub("late", delay: 30)
    default: return Stub(status: 404)
    }
}
func makeRuntime(_ script: String = fakeCode) -> SourceRuntime {
    SourceRuntime(name: "fake", runtime: runtimeCode, script: script, fetch: ResolverFetch(configuration: FakeWeb.configuration, isPrivate: literalPrivate))
}
func media(_ runtime: SourceRuntime, _ ref: String, timeout: Double = 10) async throws -> SourceAnswer {
    try await runtime.call("resolveMedia", arguments: [ref, ["lang": "sub"]], timeout: timeout)
}

let runtime = makeRuntime()
let home = object(try await runtime.call("getHome", arguments: [], timeout: 10))
let card = ((home["sections"] as? [[String: Any]])?.first?["items"] as? [[String: Any]])?.first
require(card?["contentUrl"] as? String == "https://site.test/title/1", "getHome through the real runtime: \(home)")
require(FakeWeb.requests("/").first?.value(forHTTPHeaderField: "X-Asked") == "home", "script headers are sent")
require(object(try await runtime.call("getHome", arguments: [], timeout: 10))["visits"] as? Int == 2, "one context serves several calls")
let found = object(try await runtime.call("search", arguments: ["a \"quoted\" word", 2], timeout: 10))
require((found["items"] as? [[String: Any]])?.first?["title"] as? String == "Hit", "a JSON answer arrives decoded")
let posted = FakeWeb.requests("/search").first
require(posted?.httpBody.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }?["q"] as? String == "a \"quoted\" word", "an object body is sent as JSON")
require(posted?.value(forHTTPHeaderField: "Content-Type")?.contains("application/json") == true, "and says so")
require(object(try await runtime.call("getDetail", arguments: ["https://site.test/title/1"], timeout: 10))["title"] as? String == "After a wait", "timers fire")
let page = object(try await runtime.call("getEpisodes", arguments: ["u", ["page": 1, "size": 100]], timeout: 10))
require((page["asked"] as? [String: Any])?["size"] as? Int == 100, "options reach the script")
let reach = object(try await media(runtime, "reach"))
require(reach["native"] as? String == "undefined" && reach["lang"] as? String == "sub", "the native bridge is not left in the global scope: \(reach)")
print("PASS: a source script runs on the real runtime with its own fetch, timers and URL")

let moved = object(try await media(runtime, "redirected"))
require(moved["videoUrl"] as? String == "https://site.test/new" && moved["status"] as? Int == 200 && moved["header"] as? String == "yes", "redirects are followed and reported: \(moved)")
let login = object(try await media(runtime, "post-redirect"))
require(login["status"] as? Int == 302 && login["location"] as? String == "/inside" && FakeWeb.requests("/inside").isEmpty, "a POST redirect is left to the script: \(login)")
let cookies = object(try await media(runtime, "cookies"))["sent"] as? String ?? ""
require(cookies.contains("jar=1") && cookies.contains("mine=2"), "stored and explicit cookies are both sent: \(cookies)")
let bytes = object(try await media(runtime, "bytes"))
require(bytes["raw"] as? String == "AP+A" && bytes["text"] as? String == "plain", "binary answers and base64: \(bytes)")
let other = makeRuntime()
require(object(try await media(other, "cookies"))["sent"] as? String == "jar=1; mine=2", "a source starts with an empty cookie jar")
print("PASS: redirects, cookies and binary bodies behave as they do on the phone")

for (ref, words) in [("router", "192.168.1.1 is on the local network"), ("router-redirect", "10.0.0.1 is on the local network"), ("file", "not a web page"), ("huge", "far more data")] {
    let answer = try await media(runtime, ref)
    require(object(answer)["status"] as? Int == 0 && answer.refusal?.contains(words) == true, "\(ref): \(object(answer)) \(answer.refusal ?? "-")")
}
require(FakeWeb.requests("/admin").isEmpty, "the local address was never opened")
for address in ["127.0.0.1", "10.1.2.3", "172.20.0.1", "192.168.0.10", "169.254.1.1", "100.64.0.1", "0.0.0.0", "::1", "[fe80::1]", "fd00::1", "::ffff:192.168.0.1", "localhost", "nas.local"] {
    require(PrivateAddress.contains(address), "\(address) is private")
}
for address in ["1.1.1.1", "172.32.0.1", "100.128.0.1", "2606:4700::1111"] { require(!PrivateAddress.contains(address), "\(address) is public") }
print("PASS: scripts cannot open files, the home network or endless downloads")

let refused = await failure { try await media(runtime, "refused") } as? SourceRuntime.Failure
require(refused?.name == "TypeError" && refused?.refusal == "site.test refused the request (403).", "a refused page explains the crash that follows: \(String(describing: refused))")
let sentence = await failure { try await media(runtime, "sentence") } as? SourceRuntime.Failure
require(sentence?.message == "SOURCE_GONE: This title was removed by the source." && sentence?.refusal == nil, "the script's message survives")
let missing = await failure { try await runtime.call("getTrailers", arguments: [], timeout: 5) } as? SourceRuntime.Failure
require(missing?.message.contains("getTrailers") == true, "an unknown function is an error")
require(String(decoding: try await media(runtime, "nothing").json, as: UTF8.self) == "null", "undefined becomes null")
let broken = await failure { try await media(makeRuntime("const Provider = {"), "x") } as? SourceRuntime.Failure
require(broken?.name == "SyntaxError", "a script that does not parse ends the call: \(String(describing: broken))")
let empty = await failure { try await media(makeRuntime("const Nothing = 1;"), "x") } as? SourceRuntime.Failure
require(empty?.name == "ReferenceError", "a script without a Provider ends the call")
require(ResolverFetch.describe(URLError(.networkConnectionLost), host: "a.test") == "a.test closed the connection.", "one site closing the connection is not a missing internet connection")
require(ResolverFetch.describe(URLError(.notConnectedToInternet), host: "a.test").contains("no internet"), "a missing one is")
require(ResolverFetch.describe(URLError(.secureConnectionFailed), host: "a.test") == "a.test could not be reached.", "a cut TLS handshake says nothing about the certificate")
print("PASS: script errors, refused pages and broken scripts all end with a reason")

for ref in ["never", "loop", "slow"] {
    let stuck = makeRuntime(), began = Date()
    let error = await failure { try await media(stuck, ref, timeout: 0.4) } as? SourceRuntime.Failure
    require(error?.name == "Timeout" && Date().timeIntervalSince(began) < 3, "\(ref) ends at the timeout")
    require(!stuck.isOpen, "\(ref) drops its context")
    require(await failure { try await media(stuck, "ok") } is SourceRuntime.Closed, "a dropped context takes no more calls")
}
let leaving = makeRuntime(), stoppedBefore = FakeWeb.lock.withLock { FakeWeb.stopped }
let task = Task { try await media(leaving, "slow", timeout: 20) }
try await Task.sleep(for: .milliseconds(300))
let left = Date()
task.cancel()
let ended = await failure { try await task.value }
require(ended is CancellationError && Date().timeIntervalSince(left) < 1, "leaving the page ends the call at once")
try await Task.sleep(for: .milliseconds(200))
require(FakeWeb.lock.withLock { FakeWeb.stopped } > stoppedBefore, "and stops its download")
let shared = makeRuntime()
let first = Task { try await media(shared, "never", timeout: 20) }
async let second = shared.call("getDetail", arguments: ["u"], timeout: 10)
first.cancel()
require(object(try await second)["title"] as? String == "After a wait", "one cancelled call does not take another with it")
print("PASS: timeouts and leaving a page end the script, its downloads and nothing else")

// Where the scripts come from.
let cache = FileManager.default.temporaryDirectory.appendingPathComponent("sozo-scripts-\(UUID().uuidString)")
defer { try? FileManager.default.removeItem(at: cache) }
var served = 3, scriptType = "application/javascript", busy = false, listed = 0
FakeWeb.lock.withLock { FakeWeb.seen = [] }
FakeWeb.handler = { request in
    switch request.url!.path {
    case "/api/extractors" where busy: return Stub(status: 500)
    case "/api/extractors": return Stub(#"{"runtime":{"version":2},"items":[{"name":"fake","version":\#(listed)}]}"#, type: "application/json")
    case "/api/extractors/runtime": return Stub(runtimeCode, type: scriptType, headers: ["X-Extractor-Version": "2"])
    case "/api/extractors/fake": return Stub(fakeCode, type: scriptType, headers: ["X-Extractor-Version": "\(served)"])
    default: return Stub(status: 404)
    }
}
func api(_ base: String) -> APIClient { APIClient(base: URL(string: base)!, session: URLSession(configuration: FakeWeb.configuration)) }
func resolvers(_ base: String = "https://sozo.test/api") -> DeviceResolvers {
    DeviceResolvers(scripts: ResolverScripts(api: api(base), folder: cache), makeFetch: { ResolverFetch(configuration: FakeWeb.configuration, isPrivate: literalPrivate) })
}
let extractor = SourceExtractor(name: "fake", version: 3, scope: "all")
let device = resolvers()
for _ in 0..<2 { _ = try await device.call(extractor, "resolveMedia", arguments: ["film", [:] as [String: Any]], timeout: 10) }
require(FakeWeb.requests("/api/extractors/fake").count == 1 && FakeWeb.requests("/api/extractors/runtime").count == 1, "each script is downloaded once")
require(FakeWeb.lock.withLock { FakeWeb.seen }.allSatisfy { $0.value(forHTTPHeaderField: "Authorization") == nil && $0.value(forHTTPHeaderField: "X-Sozo-Profile") == nil }, "scripts are asked for without the account")
_ = try await resolvers().call(extractor, "resolveMedia", arguments: ["film", [:] as [String: Any]], timeout: 10)
require(FakeWeb.requests("/api/extractors/fake").count == 1, "the next launch uses the stored copy")
served = 4
_ = try await resolvers().call(SourceExtractor(name: "fake", version: 4, scope: "all"), "resolveMedia", arguments: ["film", [:] as [String: Any]], timeout: 10)
require(FakeWeb.requests("/api/extractors/fake").count == 2, "a new version is downloaded")
require(try FileManager.default.contentsOfDirectory(atPath: cache.path).sorted() == ["fake@4.js", "runtime@2.js"], "and replaces the old one")
served = 5; listed = 5
_ = try await resolvers().call(SourceExtractor(name: "fake", version: 4, scope: "all"), "resolveMedia", arguments: ["film", [:] as [String: Any]], timeout: 10)
require(FakeWeb.requests("/api/extractors/fake").count == 3, "a script newer than the source list the app started with is downloaded too")
let hourly = ResolverScripts(api: api("https://sozo.test/api"), folder: nil, runtimeAge: 0)
_ = try await hourly.runtime()
busy = true
require(try await hourly.runtime().version == 2, "a busy API does not stop a source whose script is already here")
busy = false
scriptType = "text/html"
require(await failure { try await resolvers().call(SourceExtractor(name: "fake", version: 6, scope: "all"), "resolveMedia", arguments: ["x"], timeout: 5) } != nil, "a sign-in page is not run as a script")
scriptType = "application/javascript"
let plain = FakeWeb.lock.withLock { FakeWeb.seen.count }
do { _ = try await api("http://sozo.test/api").script(named: "fake"); require(false, "http is refused") } catch {}
do { _ = try await api("https://sozo.test/api").script(named: "../admin"); require(false, "odd names are refused") } catch {}
require(FakeWeb.lock.withLock { FakeWeb.seen.count } == plain, "neither was requested")
let told = await failure { try await device.call(extractor, "resolveMedia", arguments: ["sentence", [:] as [String: Any]], timeout: 5) }
require(told?.localizedDescription == "This title was removed by the source.", "the viewer reads the source's own words: \(told?.localizedDescription ?? "-")")
print("PASS: scripts come from the Sozo API over https and are kept by name and version")
