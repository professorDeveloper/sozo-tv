import SwiftUI

/// Opens over the player, which waits behind it.
struct SubtitleSearchView: View {
    @ObservedObject private var finder: SubtitleFinder
    @State private var title: String
    @State private var language: String
    @State private var work: Task<Void, Never>?
    @State private var focusing: Task<Void, Never>?
    @FocusState private var focus: Field?
    private enum Field: Hashable { case title, search, result(String), translate }
    private let playing: String
    private let settings: HouseholdProfileSettings
    private let pick: (SubtitleTrack) -> Void
    private let close: () -> Void

    init(finder: SubtitleFinder, session: SessionStore, subject: SubtitleSubject, pick: @escaping (SubtitleTrack) -> Void, close: @escaping () -> Void) {
        self.finder = finder
        _title = State(initialValue: subject.title)
        settings = HouseholdProfileSettings(scope: session.profileScopeIdentity)
        _language = State(initialValue: settings.subtitleLanguage ?? AppLanguage.code)
        playing = subject.title; self.pick = pick; self.close = close
    }
    private var languageName: String { AppLanguage.name(of: language) ?? language.uppercased() }
    private var translationSource: OnlineSubtitle? {
        finder.results.contains { $0.language == language } ? nil : SubtitleSearch.translationSource(finder.results, target: language)
    }

    var body: some View {
        ZStack {
            Color.black.opacity(0.88).ignoresSafeArea()
            VStack(alignment: .leading, spacing: 28) {
                Text("Search for subtitles").font(.system(size: 42, weight: .bold)).accessibilityAddTraits(.isHeader)
                HStack(spacing: 24) {
                    TextField("Title", text: $title).focused($focus, equals: .title)
                        .onSubmit(search).accessibilityIdentifier("subtitles.title")
                    Menu {
                        ForEach(Self.languages(first: language), id: \.self) { code in
                            Button { language = code; settings.subtitleLanguage = code; search(after: .milliseconds(600)) } label: {
                                if code == language { Label(AppLanguage.name(of: code) ?? code, systemImage: "checkmark") } else { Text(verbatim: AppLanguage.name(of: code) ?? code) }
                            }
                        }
                    } label: { Label { Text(verbatim: languageName) } icon: { Image(systemName: "globe") } }
                        .accessibilityLabel(Text("Subtitle language: \(languageName)")).accessibilityIdentifier("subtitles.language")
                    Button(action: search) { Label("Search", systemImage: "magnifyingglass") }
                        .focused($focus, equals: .search).accessibilityIdentifier("subtitles.search")
                }.disabled(finder.state == .translating)
                content
                Spacer(minLength: 0)
            }.padding(70)
        }
        .onExitCommand { work?.cancel(); close() }
        .onAppear { focus = .search; search() }
        .onDisappear { work?.cancel(); focusing?.cancel() }
        .onChange(of: finder.state) { _, _ in focusBest() }
        .onChange(of: finder.isOnScreen) { _, _ in focusBest() }
        .onChange(of: finder.quota?.enabled) { _, _ in
            if case .result(let id) = focus, id == finder.results.first?.id { focusBest() }
        }
    }
    private var best: Field? {
        guard finder.state == .ready, let first = finder.results.first else { return nil }
        return translationSource != nil && finder.quota?.enabled == true ? .translate : .result(first.id)
    }
    /// Straight to the file most likely wanted, one press away.
    private func focusBest() {
        guard finder.isOnScreen, best != nil else { return }
        focusing?.cancel()
        focusing = Task {
            // The row can take the focus only once the list has made it, and the offer to
            // translate can come in between.
            for _ in 0..<10 where !Task.isCancelled && best != nil && focus != best {
                focus = best
                try? await Task.sleep(for: .milliseconds(100))
            }
        }
    }

    @ViewBuilder private var content: some View {
        switch finder.state {
        case .searching: SozoLoadingState(title: "Searching for subtitles…")
        case .translating: SozoLoadingState(title: "Translating the subtitles. This can take a minute…")
        case .failed(let reason): SozoEmptyState(title: "Subtitles were not found", message: reason, symbol: "captions.bubble")
        case .ready where finder.results.isEmpty:
            SozoEmptyState(title: "Subtitles were not found", message: localized("Nobody has shared subtitles for this title yet, or its name is spelled differently."), symbol: "captions.bubble")
        case .ready:
            ScrollView {
                LazyVStack(spacing: 18) {
                    if let source = translationSource, let quota = finder.quota, quota.enabled { translation(of: source, left: quota.remaining) }
                    ForEach(finder.results) { result in
                        Button { settings.subtitleLanguage = language; pick(result.track) } label: {
                            HStack(spacing: 18) {
                                Image(systemName: "captions.bubble").accessibilityHidden(true)
                                Text(verbatim: result.title).font(.system(size: 28, weight: result.language == language ? .bold : .regular))
                                if result.hearingImpaired { Text("For the hard of hearing").font(.system(size: 22)).foregroundStyle(.secondary) }
                                Spacer()
                            }.padding(22)
                        }.buttonStyle(SozoProfileButtonStyle()).focused($focus, equals: .result(result.id))
                            .accessibilityIdentifier("subtitles.result.\(result.language).\(result.variant)")
                    }
                }.padding(.horizontal, 24).padding(.vertical, 16)
            }
        }
    }
    private func translation(of source: OnlineSubtitle, left: Int) -> some View {
        Button {
            work = Task { if let track = await finder.translate(source, to: language) { settings.subtitleLanguage = language; pick(track) } }
        } label: {
            HStack(spacing: 18) {
                Image(systemName: "sparkles").accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 6) {
                    Text("Translate to \(languageName) with AI").font(.system(size: 28, weight: .bold))
                    Text("From \(source.title) · \(left) left today").font(.system(size: 22)).foregroundStyle(.secondary)
                }
                Spacer()
            }.padding(22)
        }.buttonStyle(SozoProfileButtonStyle()).disabled(left <= 0).focused($focus, equals: .translate).accessibilityIdentifier("subtitles.translate")
    }
    private func search() { search(after: .zero) }
    /// A closing menu takes the focus back, also from a result that was given it meanwhile.
    private func search(after pause: Duration) {
        work?.cancel()
        work = Task {
            try? await Task.sleep(for: pause)
            guard !Task.isCancelled else { return }
            await finder.find(title: title, language: language)
        }
    }

    static func languages(first: String) -> [String] {
        let known = AppLanguage.all.map(\.code) + ["ar", "uk", "it", "fa", "hi", "ur", "bn", "ms", "th", "vi", "ja", "ko", "zh", "pl", "ro", "el", "sv", "hu", "kk", "az"]
        return known.contains(first) ? known : [first] + known
    }
}
