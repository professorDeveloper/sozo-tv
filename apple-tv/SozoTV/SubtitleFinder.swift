import Foundation

/// Asks the account's subtitle service for the title that is playing.
@MainActor
final class SubtitleFinder: ObservableObject {
    enum State: Equatable { case searching, translating, ready, failed(String) }
    @Published private(set) var state = State.ready
    @Published private(set) var results: [OnlineSubtitle] = []
    @Published private(set) var quota: SubtitleQuota?
    /// Focus set while the screen still slides in is lost.
    @Published var isOnScreen = false
    private let session: SessionStore
    private let subject: SubtitleSubject
    private var searches: UInt64 = 0

    init(session: SessionStore, subject: SubtitleSubject) { self.session = session; self.subject = subject }

    var busy: Bool { state == .searching || state == .translating }

    /// `title` is what the viewer typed; an unchanged one can use the number the source gave.
    func find(title: String, language: String) async {
        let title = SubtitleSubject.searchable(title)
        guard !title.isEmpty else { return }
        searches &+= 1
        let search = searches
        state = .searching; results = []
        do {
            var id = title == subject.title ? subject.imdbID : nil
            if id == nil { id = try await imdbID(title) }
            guard let id else { throw SourceFailure(reason: localized("This title is not in the film index. Check its name and search again.")) }
            let answer: OnlineSubtitles = try await session.request("contents/subtitles", query: SubtitleSearch.query(subject, imdbID: id, want: language), timeout: 45)
            guard search == searches, !Task.isCancelled else { return }
            results = SubtitleSearch.ordered(answer.items, chosen: language); state = .ready
            if quota == nil, !results.isEmpty, !results.contains(where: { $0.language == language }) {
                let value: SubtitleQuota? = try? await session.request("contents/subtitles/quota")
                if search == searches { quota = value }
            }
        } catch {
            guard search == searches, !Task.isCancelled else { return }
            state = .failed(error.localizedDescription)
        }
    }

    func translate(_ source: OnlineSubtitle, to language: String) async -> SubtitleTrack? {
        guard !busy else { return nil }
        state = .translating
        do {
            let answer: TranslatedSubtitle = try await session.request("contents/subtitles/translate", method: "POST",
                body: ["url": source.url, "targetLang": language, "from": source.language, "title": subject.title], timeout: 120)
            guard let url = URL(string: answer.url), SidecarSubtitles.isRemoteURL(url), !PlaybackSourcePolicy.isUnencrypted(url) else { throw APIError.invalidResponse }
            guard !Task.isCancelled else { return nil }
            state = .ready
            return SubtitleTrack(label: localized("\(AppLanguage.name(of: language) ?? language.uppercased()) (AI)"), file: answer.url, language: language, isFound: true)
        } catch {
            if !Task.isCancelled { state = .failed(error.localizedDescription) }
            return nil
        }
    }

    private func imdbID(_ title: String) async throws -> String? {
        guard let url = SubtitleSearch.imdbLookup(title: title, isSerial: subject.isSerial) else { return nil }
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("--browse-ui-fixture") { return nil }
        #endif
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false; config.timeoutIntervalForRequest = 15
        let transport = URLSession(configuration: config)
        defer { transport.finishTasksAndInvalidate() }
        let (data, response) = try await transport.data(from: url)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw SourceFailure(reason: localized("The film index did not answer. Please try again.")) }
        // A name the viewer typed is their own choice, and the source's year may be what was wrong.
        return SubtitleSearch.imdbID(fromLookup: data, title: title, year: title == subject.title ? subject.year : nil, isSerial: subject.isSerial)
    }
}
