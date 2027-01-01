import Foundation

/// The server half of a source's content. SessionStore is the real one.
@MainActor
protocol SourceServer {
    func content<T: Decodable>(_ path: String, query: [URLQueryItem], timeout: TimeInterval) async throws -> T
}

extension SessionStore: SourceServer {
    func content<T: Decodable>(_ path: String, query: [URLQueryItem], timeout: TimeInterval) async throws -> T {
        try await request(path, query: query, timeout: timeout)
    }
}

/// An answer that can come back with nothing in it.
protocol SourcePart: Decodable { var isBlank: Bool { get } }
extension HomePayload: SourcePart { var isBlank: Bool { sections.allSatisfy(\.items.isEmpty) && banner?.isEmpty != false } }
extension CatalogPage: SourcePart { var isBlank: Bool { items.isEmpty } }
extension MediaDetail: SourcePart { var isBlank: Bool { title?.isEmpty != false } }
extension EpisodePage: SourcePart { var isBlank: Bool { episodes?.isEmpty != false && movieEnvelope.playbackSources.isEmpty } }
extension MediaEnvelope: SourcePart { var isBlank: Bool { playbackSources.isEmpty } }

/// One source's titles and links, wherever they come from.
@MainActor
struct SourceContent {
    static let catalogueTimeout: TimeInterval = 60
    static let mediaTimeout: TimeInterval = 45
    static let episodePageSize = 100

    let source: Provider
    let server: any SourceServer
    var resolver: (any SourceResolving)? = DeviceResolvers.shared
    var routing = SourceRouting.current
    var otherLanguagesTimeout = Duration.seconds(20)

    func home() async throws -> HomePayload {
        try await catalogue("getHome", [], path: "contents/home", query: [])
    }
    func search(_ term: String, page: Int) async throws -> CatalogPage {
        try await catalogue("search", [term, page], path: "contents/search", query: [.init(name: "q", value: term), .init(name: "page", value: String(page))])
    }
    func detail(_ url: String) async throws -> MediaDetail {
        try await catalogue("getDetail", [url], path: "contents/detail", query: [.init(name: "url", value: url)])
    }
    func episodes(_ url: String, page: Int) async throws -> EpisodePage {
        try await catalogue("getEpisodes", [url, ["page": page, "size": Self.episodePageSize, "sort": "asc"] as [String: Any]], path: "contents/episodes",
                            query: [.init(name: "url", value: url), .init(name: "page", value: String(page)), .init(name: "size", value: String(Self.episodePageSize))])
    }

    /// Every language is asked at once. The first one is waited for; another that is slow or
    /// fails is left out.
    func media(_ ref: String, languages: [String]) async throws -> MediaEnvelope {
        guard languages.count > 1 else { return try await media(ref, language: languages.first ?? "sub") }
        var answers: [Int: Result<MediaEnvelope, Error>] = [:]
        await withTaskGroup(of: (Int, Result<MediaEnvelope, Error>)?.self) { group in
            for (index, language) in languages.enumerated() {
                group.addTask {
                    do { return (index, .success(try await media(ref, language: language))) } catch { return (index, .failure(error)) }
                }
            }
            let patience = otherLanguagesTimeout
            group.addTask { try? await Task.sleep(for: patience); return nil }
            var late = false
            for await answer in group {
                if let answer { answers[answer.0] = answer.1 } else { late = true }
                if answers.count == languages.count || late && answers[0] != nil { break }
            }
            group.cancelAll()
        }
        try Task.checkCancellation()
        let found = languages.indices.compactMap { index in (try? answers[index]?.get()).map { (language: languages[index], media: $0) } }
        if found.isEmpty, case .failure(let error)? = answers[0] { throw error }
        return MediaLanguages.merged(found)
    }

    /// The links for one episode or film. A hybrid source is asked on the device first; its
    /// server copy answers when the device gets nothing this player can open.
    func media(_ ref: String, language: String = "sub") async throws -> MediaEnvelope {
        try checkAvailable()
        let route = routing.media(source)
        guard route != .server, let extractor = source.extractor, let resolver else { return try await serverMedia(ref, language) }
        let reason: Error
        do {
            let answer: MediaEnvelope = try await device(resolver, extractor, "resolveMedia", [ref, ["lang": language]], timeout: Self.mediaTimeout)
            if !PlaybackSourcePolicy.unique(answer.playbackSources).isEmpty { return answer }
            reason = SourceFailure(reason: PlaybackSourcePolicy.unplayableReason(answer.playbackSources))
        } catch let error where Self.isCancellation(error) { throw CancellationError() }
        catch { reason = error }
        guard route == .deviceThenServer else { throw reason }
        do {
            let answer = try await serverMedia(ref, language)
            if !PlaybackSourcePolicy.unique(answer.playbackSources).isEmpty { return answer }
        } catch let error where Self.isCancellation(error) { throw CancellationError() }
        catch {}
        // The server is refused more often than the viewer's own address, so its error says less.
        throw reason
    }

    private func serverMedia(_ ref: String, _ language: String) async throws -> MediaEnvelope {
        try await server.content("contents/media", query: [provider, .init(name: "ref", value: ref), .init(name: "lang", value: language)], timeout: APIClient.mediaTimeout)
    }

    private func catalogue<T: SourcePart>(_ function: String, _ arguments: [Any], path: String, query: [URLQueryItem]) async throws -> T {
        try checkAvailable()
        let route = routing.catalogue(source)
        if route != .server, let extractor = source.extractor, let resolver {
            do { return try await device(resolver, extractor, function, arguments, timeout: Self.catalogueTimeout) }
            catch let error where Self.isCancellation(error) { throw CancellationError() }
            catch { if route == .device { throw error } }
        }
        return try await server.content(path, query: [provider] + query, timeout: APIClient.defaultTimeout)
    }

    private func device<T: SourcePart>(_ resolver: any SourceResolving, _ extractor: SourceExtractor, _ function: String, _ arguments: [Any], timeout: TimeInterval) async throws -> T {
        let answer = try await resolver.call(extractor, function, arguments: arguments, timeout: timeout)
        guard let part = try? JSONDecoder().decode(T.self, from: answer.json) else { throw SourceFailure(reason: answer.refusal ?? SourceReason.unreadable) }
        if part.isBlank, let refusal = answer.refusal { throw SourceFailure(reason: refusal) }
        return part
    }

    private func checkAvailable() throws {
        if let reason = routing.unavailableReason(source) { throw SourceFailure(reason: localized("\(SourceCatalog.title(source)) is not available on Apple TV. \(reason)")) }
    }
    private var provider: URLQueryItem { .init(name: "provider", value: source.id) }
    static func isCancellation(_ error: Error) -> Bool {
        error is CancellationError || (error as? URLError)?.code == .cancelled || Task.isCancelled
    }
}

/// The source list as last loaded, so a title opened from history knows how its source works.
@MainActor
final class SourceDirectory {
    static let shared = SourceDirectory()
    private var scope: String?
    private var sources: [Provider] = []

    func load(for scope: String, from server: any SourceServer) async throws -> [Provider] {
        let catalog: ProviderCatalog = try await server.content("contents/providers", query: [], timeout: APIClient.defaultTimeout)
        self.scope = scope
        sources = SourceCatalog.unique(catalog.items)
        return sources
    }

    /// An id the list no longer has is left for the server to answer for.
    func source(_ id: String, for scope: String, from server: any SourceServer) async throws -> Provider {
        let list = self.scope == scope && !sources.isEmpty ? sources : try await load(for: scope, from: server)
        return list.first { $0.id == id } ?? Provider(id: id, name: nil, image: nil, browseOnly: nil)
    }
}
