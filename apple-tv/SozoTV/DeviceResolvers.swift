import Foundation

/// What a source's script returned.
struct SourceAnswer: Sendable {
    let json: Data
    /// The last thing the network refused on the way. Scripts often read a refused page as an
    /// empty one, so this is the only trace of why nothing was found.
    var refusal: String?
}

/// Runs a source's own script. `DeviceResolvers.shared` is nil in a build without that code.
protocol SourceResolving: Sendable {
    func call(_ extractor: SourceExtractor, _ function: String, arguments: [Any], timeout: TimeInterval) async throws -> SourceAnswer
}

#if SOZO_DEVICE_RESOLVERS

/// The scripts the Sozo API serves, kept by name and version.
actor ResolverScripts {
    private struct Manifest: Decodable {
        struct Runtime: Decodable { let version: Int }
        struct Script: Decodable { let name: String; let version: Int }
        let runtime: Runtime
        let items: LossyList<Script>?
    }
    private let api: APIClient
    private let folder: URL?
    private let runtimeAge: TimeInterval
    private var loaded: [String: (version: Int, code: String)] = [:]
    /// Script versions from the extractor list. An Apple TV can stay on for days with the
    /// source list it started with, and a script changes when its site does.
    private var listed: [String: Int] = [:]
    private var runtimeChecked: Date?
    private static let runtimeName = "runtime"

    init(api: APIClient = .shared, folder: URL? = ResolverScripts.defaultFolder, runtimeAge: TimeInterval = 3600) {
        self.api = api; self.folder = folder; self.runtimeAge = runtimeAge
    }

    static var defaultFolder: URL? {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first?.appendingPathComponent("SourceScripts", isDirectory: true)
    }

    /// The shared helpers every script is written against. Their version comes from the
    /// extractor list, asked for again after an hour.
    func runtime() async throws -> (version: Int, code: String) {
        if let checked = runtimeChecked, Date().timeIntervalSince(checked) < runtimeAge, let known = loaded[Self.runtimeName] { return known }
        let manifest: Manifest
        do { manifest = try await api.request("extractors") }
        catch {
            // A busy API must not stop a source whose script is already here.
            guard !Task.isCancelled, let known = loaded[Self.runtimeName] else { throw error }
            return known
        }
        listed = Dictionary((manifest.items?.items ?? []).map { ($0.name, $0.version) }, uniquingKeysWith: max)
        let value = try await script(Self.runtimeName, version: manifest.runtime.version)
        runtimeChecked = Date()
        return value
    }

    func script(_ name: String, version wanted: Int) async throws -> (version: Int, code: String) {
        let version = max(wanted, listed[name] ?? 0)
        // The source list may be older than the script the API serves by now.
        if let known = loaded[name], version > 0, known.version >= version { return known }
        if version > 0, let file = file(name, version), let code = try? String(contentsOf: file, encoding: .utf8), !code.isEmpty {
            loaded[name] = (version, code)
            return (version, code)
        }
        let answer = try await api.script(named: name)
        let served = answer.version ?? version
        loaded[name] = (served, answer.code)
        if served > 0 { store(name, served, answer.code) }
        return (served, answer.code)
    }

    private func file(_ name: String, _ version: Int) -> URL? {
        guard name.range(of: #"^[A-Za-z0-9_-]+$"#, options: .regularExpression) != nil else { return nil }
        return folder?.appendingPathComponent("\(name)@\(version).js")
    }

    private func store(_ name: String, _ version: Int, _ code: String) {
        guard let folder, let file = file(name, version) else { return }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        for old in (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        where old.lastPathComponent.hasPrefix(name + "@") { try? FileManager.default.removeItem(at: old) }
        try? code.write(to: file, atomically: true, encoding: .utf8)
    }
}

/// Keeps the last sources' contexts, so a title's page and its episode list share what the
/// script already loaded.
actor DeviceResolvers: SourceResolving {
    static let shared: (any SourceResolving)? = DeviceResolvers()
    private static let kept = 3

    private let scripts: ResolverScripts
    private let makeFetch: @Sendable () -> ResolverFetch
    private var runtimes: [(key: String, runtime: SourceRuntime)] = []

    init(scripts: ResolverScripts = ResolverScripts(), makeFetch: @escaping @Sendable () -> ResolverFetch = { ResolverFetch() }) {
        self.scripts = scripts; self.makeFetch = makeFetch
    }

    func call(_ extractor: SourceExtractor, _ function: String, arguments: [Any], timeout: TimeInterval) async throws -> SourceAnswer {
        do {
            do { return try await runtime(for: extractor).call(function, arguments: arguments, timeout: timeout) }
            catch is SourceRuntime.Closed { return try await runtime(for: extractor).call(function, arguments: arguments, timeout: timeout) }
        } catch let failure as SourceRuntime.Failure {
            throw SourceFailure(reason: SourceReason.text(name: failure.name, message: failure.message, refusal: failure.refusal))
        }
    }

    private func runtime(for extractor: SourceExtractor) async throws -> SourceRuntime {
        let helpers = try await scripts.runtime()
        let script = try await scripts.script(extractor.name, version: extractor.version)
        try Task.checkCancellation()
        let key = "\(extractor.name)@\(script.version)+\(helpers.version)"
        runtimes.removeAll { !$0.runtime.isOpen }
        if let index = runtimes.firstIndex(where: { $0.key == key }) {
            let known = runtimes.remove(at: index)
            runtimes.append(known)
            return known.runtime
        }
        let runtime = SourceRuntime(name: extractor.name, runtime: helpers.code, script: script.code, fetch: makeFetch())
        runtimes.append((key, runtime))
        if runtimes.count > Self.kept { runtimes.removeFirst() }
        return runtime
    }
}

#else

enum DeviceResolvers {
    static let shared: (any SourceResolving)? = nil
}

#endif
