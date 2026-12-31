#if SOZO_DEVICE_RESOLVERS
import Foundation
import JavaScriptCore

/// Runs one source's script in its own JavaScript context, away from the main thread.
///
/// JavaScriptCore gives a context no network, timers or `URL`; the bootstrap below adds what
/// the scripts use and nothing else, so a script can only reach the web through ResolverFetch.
final class SourceRuntime: @unchecked Sendable {
    /// The context was dropped between choosing it and calling it.
    struct Closed: Error {}
    struct Failure: Error, Equatable {
        /// The JavaScript error's class, which tells a bug in the script from a message it wrote.
        var name = "Error"
        var message: String
        /// What the network refused while the call ran.
        var refusal: String?
    }

    private let queue: DispatchQueue
    private let fetch: ResolverFetch
    private let source: (name: String, runtime: String, script: String)
    // Touched on `queue` only.
    private var context: JSContext?
    private var host: JSValue?
    private var loadFailure: Failure?
    // Guarded by `lock`: a script stuck in a loop blocks `queue`, and a call must still end.
    private let lock = NSLock()
    private var calls: [Int: Call] = [:]
    private var lastCall = 0
    private var refusals: [String] = []
    private var closed = false

    private struct Call {
        let continuation: CheckedContinuation<SourceAnswer, Error>
        let refusalsBefore: Int
    }

    init(name: String, runtime: String, script: String, fetch: ResolverFetch) {
        source = (name, runtime, script)
        self.fetch = fetch
        queue = DispatchQueue(label: "sozo.resolver.\(name)", qos: .userInitiated)
        queue.async { [weak self] in self?.load() }
    }
    deinit { fetch.close() }

    var isOpen: Bool { lock.withLock { !closed } }

    /// Calls `Provider.<function>(...arguments)`.
    func call(_ function: String, arguments: [Any], timeout: TimeInterval) async throws -> SourceAnswer {
        let json = String(decoding: try JSONSerialization.data(withJSONObject: arguments), as: UTF8.self)
        let id = lock.withLock { () -> Int in lastCall += 1; return lastCall }
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                let refused = lock.withLock { () -> Error? in
                    if Task.isCancelled { return CancellationError() }
                    if closed { return Closed() }
                    calls[id] = Call(continuation: continuation, refusalsBefore: refusals.count)
                    return nil
                }
                if let refused { continuation.resume(throwing: refused); return }
                DispatchQueue.global().asyncAfter(deadline: .now() + timeout) { [weak self] in
                    self?.abandon(id) { Failure(name: "Timeout", message: "The source did not answer in time.", refusal: $0) }
                }
                queue.async { [weak self] in self?.start(id, function: function, arguments: json) }
            }
        } onCancel: {
            abandon(id) { _ in CancellationError() }
        }
    }

    /// Ends every call and leaves the context to be freed.
    func close() {
        let waiting = lock.withLock { () -> [Call] in
            defer { calls = [:]; closed = true }
            return Array(calls.values)
        }
        fetch.close()
        waiting.forEach { $0.continuation.resume(throwing: CancellationError()) }
    }

    // MARK: Ending a call

    private func finish(_ id: Int, _ result: (String?) -> Result<SourceAnswer, Error>) {
        let ended = lock.withLock { () -> (Call, String?)? in
            guard let call = calls.removeValue(forKey: id) else { return nil }
            return (call, refusals.count > call.refusalsBefore ? refusals.last : nil)
        }
        guard let (call, refusal) = ended else { return }
        call.continuation.resume(with: result(refusal))
    }

    /// The viewer left or time ran out. JavaScript cannot say which request belongs to which
    /// call, so the context is dropped with everything in flight once no other call needs it.
    private func abandon(_ id: Int, _ error: (String?) -> Error) {
        let idle = lock.withLock { () -> Bool in
            guard calls[id] != nil else { return false }
            if calls.count == 1 { closed = true }
            return closed
        }
        finish(id) { .failure(error($0)) }
        if idle { fetch.close() }
    }

    // MARK: On the context's queue

    private func load() {
        guard isOpen, let context = JSContext(virtualMachine: JSVirtualMachine()) else { return }
        self.context = context
        context.exceptionHandler = { [weak self] _, error in
            guard let self, self.host == nil, self.loadFailure == nil else { return }
            self.loadFailure = Self.failure(error)
        }
        let native = JSValue(newObjectIn: context)!
        let request: @convention(block) (Int, String) -> Void = { [weak self] id, json in self?.open(id, json) }
        let wait: @convention(block) (Int, Double) -> Void = { [weak self] id, ms in self?.schedule(id, ms) }
        let done: @convention(block) (Int, String) -> Void = { [weak self] id, json in self?.finish(id) { .success(SourceAnswer(json: Data(json.utf8), refusal: $0)) } }
        let failed: @convention(block) (Int, String, String) -> Void = { [weak self] id, name, message in
            self?.finish(id) { .failure(Failure(name: name, message: message, refusal: $0)) }
        }
        let resolve: @convention(block) (String, String?) -> [String: String]? = { Self.parts(of: $0, base: $1) }
        for (name, block) in [("fetch", request as Any), ("wait", wait), ("done", done), ("failed", failed), ("url", resolve)] {
            native.setObject(block, forKeyedSubscript: name as NSString)
        }
        context.setObject(native, forKeyedSubscript: "__native" as NSString)
        let host = context.evaluateScript(Self.bootstrap)
        context.evaluateScript(source.runtime)
        guard loadFailure == nil else { return }
        // The wrapper keeps `Provider` and the source's own globals out of the shared scope.
        let provider = context.evaluateScript("(function () {\n\(source.script)\n;return typeof Provider === 'undefined' ? null : Provider; })()")
        guard loadFailure == nil else { return }
        guard let provider, provider.isObject else { loadFailure = Failure(name: "ReferenceError", message: "The script has no Provider."); return }
        host?.invokeMethod("use", withArguments: [provider])
        self.host = host
    }

    private func start(_ id: Int, function: String, arguments: String) {
        guard isOpen else { return }
        guard let host else {
            let failure = loadFailure ?? Failure(name: "ReferenceError", message: "The script could not be loaded.")
            finish(id) { _ in .failure(failure) }
            return
        }
        host.invokeMethod("call", withArguments: [id, function, arguments])
    }

    private func schedule(_ id: Int, _ milliseconds: Double) {
        let delay = milliseconds.isFinite ? min(max(milliseconds, 0), 120_000) / 1000 : 0
        queue.asyncAfter(deadline: .now() + delay) { [weak self] in
            guard let self, self.isOpen else { return }
            self.host?.invokeMethod("fire", withArguments: [id])
        }
    }

    private func open(_ id: Int, _ json: String) {
        guard isOpen else { return }
        guard let request = Self.request(json) else { deliver(id, ResolverFetch.Reply(), binary: false); return }
        fetch.send(request.value) { [weak self] reply in
            self?.queue.async { self?.deliver(id, reply, binary: request.binary) }
        }
    }

    private func deliver(_ id: Int, _ reply: ResolverFetch.Reply, binary: Bool) {
        if let refusal = reply.refusal { lock.withLock { refusals.append(refusal) } }
        // After closing, the script's promises simply never settle.
        guard isOpen, let host else { return }
        let body: Any = reply.status == 0 ? NSNull()
            : binary ? reply.body.base64EncodedString() : String(decoding: reply.body, as: UTF8.self)
        let isJSON = !binary && (reply.headers["content-type"] ?? "").lowercased().contains("application/json")
        host.invokeMethod("fetched", withArguments: [id, reply.status, body, isJSON, reply.headers, reply.url])
    }

    // MARK: Conversions

    static func request(_ json: String) -> (value: ResolverFetch.Request, binary: Bool)? {
        guard let raw = (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? [String: Any],
              let url = raw["url"] as? String, !url.isEmpty else { return nil }
        var request = ResolverFetch.Request(url: url)
        request.method = (raw["method"] as? String ?? "GET").uppercased()
        for (name, value) in raw["headers"] as? [String: Any] ?? [:] where !(value is NSNull) { request.headers[name] = "\(value)" }
        if let bytes = raw["bodyBase64"] as? String { request.body = Data(base64Encoded: bytes) }
        else if let text = raw["body"] as? String { request.body = Data(text.utf8) }
        else if let object = raw["body"], JSONSerialization.isValidJSONObject(object) {
            request.body = try? JSONSerialization.data(withJSONObject: object)
            if !request.headers.keys.contains(where: { $0.lowercased() == "content-type" }) { request.headers["Content-Type"] = "application/json" }
        }
        return (request, raw["responseType"] as? String == "base64")
    }

    private static func failure(_ error: JSValue?) -> Failure {
        Failure(name: error?.forProperty("name")?.toString() ?? "Error", message: error?.forProperty("message")?.toString() ?? "")
    }

    private static func parts(of address: String, base: String?) -> [String: String]? {
        guard let url = URL(sourceAddress: address, relativeTo: base.flatMap { URL(sourceAddress: $0) })?.absoluteURL,
              let parts = URLComponents(url: url, resolvingAgainstBaseURL: true), let scheme = parts.scheme?.lowercased() else { return nil }
        let host = (parts.encodedHost ?? "").lowercased()
        guard !host.isEmpty || !["http", "https"].contains(scheme) else { return nil }
        let port = parts.port.map { [80: "http", 443: "https"][$0] == scheme ? "" : String($0) } ?? ""
        let path = parts.percentEncodedPath.isEmpty && !host.isEmpty ? "/" : parts.percentEncodedPath
        return ["protocol": scheme + ":", "hostname": host, "port": port, "pathname": path,
                "search": parts.percentEncodedQuery.map { $0.isEmpty ? "" : "?" + $0 } ?? "",
                "hash": parts.percentEncodedFragment.map { $0.isEmpty ? "" : "#" + $0 } ?? ""]
    }

    private static let bootstrap = #"""
    (function () {
      'use strict';
      const native = globalThis.__native;
      delete globalThis.__native;
      const fetches = new Map(), timers = new Map();
      let last = 0, provider = null;

      globalThis.window = globalThis.self = globalThis;
      globalThis.dartFetch = function (request) {
        return new Promise(function (resolve) {
          const id = ++last;
          fetches.set(id, resolve);
          native.fetch(id, JSON.stringify(request || {}));
        });
      };

      function timer(repeats) {
        return function (run, ms, ...args) {
          const id = ++last;
          const delay = Math.max(repeats ? 10 : 0, Number(ms) || 0);
          timers.set(id, { run: run, args: args, delay: delay, repeats: repeats });
          native.wait(id, delay);
          return id;
        };
      }
      globalThis.setTimeout = timer(false);
      globalThis.setInterval = timer(true);
      globalThis.clearTimeout = globalThis.clearInterval = function (id) { timers.delete(id); };

      const quiet = function () {};
      globalThis.console = { log: quiet, info: quiet, warn: quiet, error: quiet, debug: quiet };

      const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
      globalThis.atob = function (text) {
        const clean = String(text).replace(/[\t\n\f\r ]/g, '').replace(/={1,2}$/, '');
        if (clean.length % 4 === 1 || /[^A-Za-z0-9+/]/.test(clean)) throw new Error('atob: invalid base64');
        let out = '', bits = 0, held = 0;
        for (const c of clean) {
          held = ((held << 6) | alphabet.indexOf(c)) & 0xffffff;
          bits += 6;
          if (bits >= 8) { bits -= 8; out += String.fromCharCode((held >> bits) & 0xff); }
        }
        return out;
      };
      globalThis.btoa = function (text) {
        const s = String(text);
        let out = '';
        for (let i = 0; i < s.length; i += 3) {
          const a = s.charCodeAt(i), b = s.charCodeAt(i + 1), c = s.charCodeAt(i + 2);
          if (a > 255 || b > 255 || c > 255) throw new Error('btoa: not a byte string');
          out += alphabet[a >> 2] + alphabet[((a & 3) << 4) | (b >> 4)]
            + (i + 1 < s.length ? alphabet[((b & 15) << 2) | (c >> 6)] : '=')
            + (i + 2 < s.length ? alphabet[c & 63] : '=');
        }
        return out;
      };

      class URLSearchParams {
        constructor(init) {
          const decode = function (s) { try { return decodeURIComponent(s.replace(/\+/g, ' ')); } catch (_) { return s; } };
          this.list = [];
          if (init && typeof init === 'object') this.list = Object.entries(init).map(e => [e[0], String(e[1])]);
          else for (const pair of String(init || '').replace(/^\?/, '').split('&')) {
            if (!pair) continue;
            const at = pair.indexOf('=');
            this.list.push(at < 0 ? [decode(pair), ''] : [decode(pair.slice(0, at)), decode(pair.slice(at + 1))]);
          }
        }
        get(name) { const e = this.list.find(p => p[0] === name); return e ? e[1] : null; }
        getAll(name) { return this.list.filter(p => p[0] === name).map(p => p[1]); }
        has(name) { return this.list.some(p => p[0] === name); }
        append(name, value) { this.list.push([String(name), String(value)]); }
        set(name, value) { this.delete(name); this.append(name, value); }
        delete(name) { this.list = this.list.filter(p => p[0] !== name); }
        forEach(visit) { this.list.forEach(p => visit(p[1], p[0], this)); }
        entries() { return this.list[Symbol.iterator](); }
        [Symbol.iterator]() { return this.entries(); }
        toString() { return this.list.map(p => p.map(v => encodeURIComponent(v).replace(/%20/g, '+')).join('=')).join('&'); }
      }
      globalThis.URLSearchParams = URLSearchParams;
      globalThis.URL = class URL {
        constructor(address, base) {
          const parts = native.url(String(address).trim(), base == null ? null : String(base));
          if (!parts) throw new TypeError('Invalid URL: ' + address);
          Object.assign(this, parts);
          this.host = this.hostname + (this.port ? ':' + this.port : '');
          this.origin = this.protocol + '//' + this.host;
          this.searchParams = new URLSearchParams(this.search);
          this.href = (this.host ? this.origin : this.protocol) + this.pathname + this.search + this.hash;
        }
        toString() { return this.href; }
        toJSON() { return this.href; }
      };

      return {
        use(value) { provider = value; },
        call(id, name, json) {
          Promise.resolve().then(function () {
            if (typeof provider[name] !== 'function') throw new Error('This source cannot do that yet (' + name + ').');
            return provider[name](...JSON.parse(json));
          }).then(function (value) {
            native.done(id, JSON.stringify(value === undefined ? null : value));
          }).catch(function (error) {
            const known = error !== null && typeof error === 'object';
            native.failed(id, String((known && error.name) || 'Error'), String(known ? error.message || '' : error));
          });
        },
        fetched(id, status, body, isJSON, headers, url) {
          const resolve = fetches.get(id);
          fetches.delete(id);
          let data = body;
          if (isJSON && body) { try { data = JSON.parse(body); } catch (_) {} }
          if (resolve) resolve(status ? { status: status, data: data, headers: headers, url: url } : { status: 0, data: null, headers: {} });
        },
        fire(id) {
          const entry = timers.get(id);
          if (!entry) return;
          if (entry.repeats) native.wait(id, entry.delay); else timers.delete(id);
          if (typeof entry.run === 'function') entry.run(...entry.args);
        },
      };
    })()
    """#
}
#endif
