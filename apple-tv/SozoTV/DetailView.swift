import SwiftUI

struct DetailView: View {
    @EnvironmentObject private var session: SessionStore
    @ObservedObject private var watched = WatchHistory.shared
    @ObservedObject private var saved = SavedTitles.shared
    let card: MediaCard
    let provider: String
    var resume: PlaybackHistoryContext? = nil
    @State private var detail: MediaDetail?
    @State private var episodeList: [Episode] = []
    @State private var selectedSeason: Int?
    /// The episode the page opens on.
    @State private var standing: Episode.ID?
    private var seasons: [Int] { EpisodeCatalog.seasons(in: episodeList) }
    private var visibleEpisodes: [Episode] { seasons.isEmpty ? episodeList : EpisodeCatalog.episodes(in: episodeList, season: selectedSeason) }
    @State private var movieSources: [VideoSource] = []
    @State private var movieSubtitles: [SubtitleTrack] = []
    @State private var movieHeaders: [String: String] = [:]
    @State private var movieSkip: SkipTimes?
    @State private var episodeSerial: Bool?
    @State private var playback: PlaybackItem?
    @State private var reopenSourcePicker = false
    @State private var sourceSwitchPositionMs: Int64?
    @State private var error: String?
    @State private var notice: String?
    @State private var pendingRetry: (episode: Episode, source: VideoSource?, positionMs: Int64?)?
    @State private var playingSource: VideoSource?
    @State private var ladder: PlaybackLadder?
    @State private var primaryFocused = false
    @FocusState private var focus: DetailFocus?
    private enum DetailFocus: Hashable { case primary, episode(Int) }
    @State private var saving = false
    @State private var resolving = false
    @State private var loading = false
    @State private var loadingPage = false
    @State private var page = 0
    @State private var hasMore = false
    @State private var loadComplete = false
    @State private var actionTask: Task<Void, Never>?
    @State private var candidates: [VideoSource] = []
    @State private var candidateSubtitles: [SubtitleTrack] = []
    @State private var candidateHeaders: [String: String] = [:]
    @State private var candidateSkip: SkipTimes?
    /// The tile that shows it is being opened.
    @State private var opening: Episode.ID?
    @State private var selectedEpisode: Episode?
    /// The history was there when this play was chosen.
    @State private var knewPlace = true
    @State private var showingSources = false
    @State private var visible = true
    /// The episode the player was closed on.
    @State private var returning: Episode.ID?
    @State private var hasExternalSubtitles = false
    private var busy: Bool { loading || loadingPage || saving || resolving }
    private var favorite: Bool? { saved.isFavorite(url) }
    private var url: String { card.contentUrl ?? card.slug ?? "" }
    private var title: String { detail?.title ?? card.title ?? "Sozo" }
    private var isSerial: Bool { detail?.isSerial ?? episodeSerial ?? (card.type == "series" || card.type == "anime") }
    private var choiceKey: String { HouseholdProfileSettings(scope: session.profileScopeIdentity).key("source.\(provider)") }
    private var audioKey: String { HouseholdProfileSettings(scope: session.profileScopeIdentity).key("audio.\(provider)") }
    private func isChoice(_ source: VideoSource) -> Bool {
        source.quality == UserDefaults.standard.string(forKey: choiceKey) && (source.audio == nil || source.audio == UserDefaults.standard.string(forKey: audioKey))
    }

    var body: some View {
        ZStack {
            GeometryReader { geometry in
                TVArtwork(url: detail?.banner ?? detail?.thumbnail ?? card.thumbnail, width: geometry.size.width, height: geometry.size.height, cornerRadius: 0)
                    .overlay(.black.opacity(0.76))
            }.ignoresSafeArea().accessibilityHidden(true)
            ScrollViewReader { scroll in ScrollView {
                VStack(alignment: .leading, spacing: 26) {
                    Text(title).font(.system(size: 48, weight: .bold)).lineLimit(3)
                    Text(([detail?.year?.text].compactMap { $0 } + (detail?.genres ?? [])).joined(separator: " · ")).font(.system(size: 22)).foregroundStyle(.secondary)
                    Text(detail?.description ?? "").font(.system(size: 24)).foregroundStyle(.secondary).frame(maxWidth: 1100, alignment: .leading)
                    if loading || resolving || saving { SozoLoadingState(title: loading ? "Loading title…" : resolving ? "Finding playable sources…" : "Saving…") }
                    if let notice { Label(notice, systemImage: "checkmark.circle").foregroundStyle(.green) }
                    if let error {
                        Text(error).foregroundStyle(.red).accessibilityIdentifier("detail.error")
                        Button { run { await load() } } label: { SozoActionLabel(title: "Reload title", symbol: "arrow.clockwise") }.buttonStyle(SozoProfileButtonStyle())
                    }
                    SozoGlassGroup {
                        HStack(spacing: 24) {
                            Button { run { await toggleFavorite() } } label: {
                                SozoActionLabel(title: favorite == true ? "Remove from favorites" : "Add to favorites", symbol: favorite == true ? "heart.fill" : "heart")
                            }.accessibilityIdentifier("detail.favorite")
                            statusMenu
                        }.buttonStyle(SozoProfileButtonStyle()).disabled(url.isEmpty)
                    }.frame(maxWidth: .infinity, alignment: .leading).focusSection()
                    if loadComplete {
                        if isSerial {
                            Text("Episodes").font(.system(size: 30, weight: .bold))
                            if !seasons.isEmpty {
                                ScrollView(.horizontal) {
                                    HStack(spacing: 18) {
                                        ForEach(seasons, id: \.self) { season in
                                            Button { selectedSeason = season } label: {
                                                HStack { Text(season == 0 ? "Specials" : "Season \(season)"); if selectedSeason == season { Image(systemName: "checkmark").accessibilityHidden(true) } }.padding(18)
                                            }.buttonStyle(SozoProfileButtonStyle()).accessibilityIdentifier("detail.season.\(season)").accessibilityAddTraits(selectedSeason == season ? [.isSelected] : [])
                                        }
                                        if episodeList.contains(where: { EpisodeCatalog.season(of: $0) == nil }) {
                                            Button { selectedSeason = nil } label: { Text("Other episodes").padding(18) }.buttonStyle(SozoProfileButtonStyle()).accessibilityIdentifier("detail.season.other")
                                        }
                                    }.padding(.horizontal, 12).padding(.vertical, 18)
                                }.scrollIndicators(.hidden).focusSection()
                                Text("\(visibleEpisodes.count) episodes").font(.system(size: 22)).foregroundStyle(.secondary)
                            }
                            if episodeList.isEmpty { SozoEmptyState(title: "No episodes", message: localized("No episodes are available from this source."), symbol: "film.stack") }
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 260), spacing: 22)], spacing: 24) {
                                ForEach(visibleEpisodes) { episode in
                                    episodeButton(episode, index: episodeList.firstIndex(where: { $0.id == episode.id }) ?? 0, primary: episode.id == primaryEpisodeID)
                                }
                            }
                            if hasMore { Button { run { await loadPage() } } label: { SozoActionLabel(title: loadingPage ? "Loading episodes…" : "Load more episodes", symbol: "plus") }.buttonStyle(SozoProfileButtonStyle()).accessibilityIdentifier("detail.episodes.more")
                                // Reached from every column above it, not only from the first.
                                .frame(maxWidth: .infinity, alignment: .leading).focusSection() }
                        } else {
                            episodeButton(film, index: 0, primary: true)
                            if resumePosition(for: nil) > 0 {
                                Button { run { await resolve(film, fromStart: true) } } label: { SozoActionLabel(title: "Play from the beginning", symbol: "backward.end") }
                                    .buttonStyle(SozoProfileButtonStyle()).accessibilityIdentifier("detail.restart")
                            }
                        }
                    }
                }.padding(70)
            }
            .onChange(of: returning) { _, episode in
                guard let episode else { return }
                returning = nil
                show(episode, in: scroll)
            } }
        }
        .task(id: session.profileScopeIdentity) { visible = true; await load() }
        .task(id: session.profileScopeIdentity) { await loadLists() }
        .defaultFocus($focus, .primary)
        .onChange(of: loadComplete && !busy) { _, ready in
            // Land on Play or the episodes, not the save row above them.
            guard ready, !primaryFocused else { return }
            primaryFocused = true; focus = .primary
        }
        .onAppear { visible = true }
        .onDisappear { visible = false; actionTask?.cancel() }
        .fullScreenCover(item: $playback, onDismiss: {
            if let retry = pendingRetry {
                pendingRetry = nil
                run { await resolve(retry.episode, retrying: retry.source, positionMs: retry.positionMs) }
            }
            else if reopenSourcePicker {
                // Signed stream URLs expire, so another source starts from a fresh resolution.
                reopenSourcePicker = false
                if let episode = selectedEpisode { run { await resolve(episode, choosingSource: true) } }
            }
            else if let episode = selectedEpisode { returning = episode.id }
        }) { item in
            PlaybackStage(item: item, changeSource: { position in
                if let ms = PlaybackPosition.milliseconds(position) { sourceSwitchPositionMs = ms }
                reopenSourcePicker = true; playback = nil
            },
                          nextEpisode: nextEpisode, retry: retry, recover: recover).ignoresSafeArea()
        }
        .sheet(isPresented: $showingSources) {
            VStack(alignment: .leading, spacing: 24) {
                Text("Choose source & quality").font(.system(size: 38, weight: .bold))
                Text("Sources are ordered by your quality settings. Known progressive streams above your maximum quality are hidden. Unlabelled streams cannot guarantee a resolution limit.").font(.system(size: 22)).foregroundStyle(.secondary)
                if hasExternalSubtitles { Text("Subtitle tracks are available in the player.").font(.system(size: 22)).foregroundStyle(.secondary) }
                ScrollView {
                    VStack(spacing: 20) {
                        ForEach(Array(candidates.enumerated()), id: \.element.id) { index, source in
                            Button {
                                UserDefaults.standard.set(source.quality, forKey: choiceKey)
                                if let audio = source.audio { UserDefaults.standard.set(audio, forKey: audioKey) }
                                showingSources = false
                                start(source)
                            } label: {
                                HStack {
                                    Text(verbatim: [source.audio.map(MediaLanguages.label), source.quality ?? localized("Source \(index + 1)")].compactMap { $0 }.joined(separator: " · "))
                                    Spacer()
                                    if isChoice(source) { Image(systemName: "checkmark.circle.fill").accessibilityHidden(true) }
                                    Text(source.type?.uppercased() ?? localized("VIDEO")).font(.caption)
                                }.padding(20)
                            }.buttonStyle(SozoProfileButtonStyle()).accessibilityIdentifier("detail.source.\(index)").accessibilityAddTraits(isChoice(source) ? [.isSelected] : [])
                        }
                    }.padding(20)
                }
                Button { showingSources = false } label: { SozoActionLabel(title: "Cancel", symbol: "xmark") }.buttonStyle(SozoProfileButtonStyle())
            }.padding(60)
        }
    }
    /// Resolves again rather than replaying the URL, because signed links expire.
    private func retry(_ item: PlaybackItem, at position: Double?) {
        if let episode = selectedEpisode {
            pendingRetry = (episode, playingSource, PlaybackPosition.milliseconds(position) ?? item.history?.positionMs)
        }
        playback = nil
    }
    /// Finds the next link while the player stays on screen. The error is shown only when
    /// this one has nothing left to try.
    private func recover(_ item: PlaybackItem, from trouble: PlaybackTrouble) async -> PlaybackRecovery {
        let scope = session.profileScopeIdentity
        guard playback?.id == item.id, let failed = playingSource, let episode = selectedEpisode, var ladder else { return .failed(reason: nil) }
        var step = ladder.next(after: failed, failure: trouble.failure, playedSeconds: trouble.playedSeconds)
        var reason: String?
        if step == .resolveAgain {
            let answer: Result<Links, Error>
            do { answer = .success(try await links(for: episode, fresh: true)) } catch { answer = .failure(error) }
            guard !Task.isCancelled, session.profileScopeIdentity == scope, playback?.id == item.id else { return .failed(reason: nil) }
            switch answer {
            case .success(let found):
                adopt(found, for: episode)
                step = ladder.adopt(found.playable, after: failed)
            case .failure(let error):
                reason = error.localizedDescription
                step = ladder.resolveFailed()
            }
        }
        self.ladder = ladder
        guard case .play(let source) = step else { return .failed(reason: reason) }
        sourceSwitchPositionMs = PlaybackPosition.milliseconds(trouble.position) ?? item.history?.positionMs
        guard var next = playbackItem(source) else { return .failed(reason: reason) }
        next.id = item.id; next.attempt = item.attempt + 1; next.autoPlay = trouble.wantsPlay ?? item.autoPlay
        next.notice = source.quality.map { localized("The last link did not play. Now trying: \($0)") } ?? localized("The last link did not play. Now trying another one.")
        playingSource = source
        return .play(next)
    }
    /// The next episode with a link like the one that is playing. The player stays on screen, so
    /// nothing here may ask the viewer.
    private func nextEpisode(after item: PlaybackItem) async -> PlaybackRecovery {
        let scope = session.profileScopeIdentity
        guard playback?.id == item.id else { return .failed(reason: nil) }
        error = nil
        guard let next = await episodeAfterSelected() else { return .failed(reason: error) }
        do {
            let found = try await links(for: next, fresh: false)
            guard !Task.isCancelled, session.profileScopeIdentity == scope, playback?.id == item.id else { return .failed(reason: nil) }
            let playing = playingSource
            let voiced = found.playable.filter { $0.audio == playing?.audio }, offered = voiced.isEmpty ? found.playable : voiced
            guard let source = offered.first(where: { $0.quality == playing?.quality && $0.type == playing?.type })
                    ?? offered.first(where: { $0.quality == playing?.quality }) ?? offered.first else { return .failed(reason: nil) }
            adopt(found, for: next)
            selectedSeason = EpisodeCatalog.season(of: next); sourceSwitchPositionMs = nil; knewPlace = watched.isKnown(scope)
            guard var following = playbackItem(source) else { return .failed(reason: nil) }
            following.id = item.id; following.attempt = item.attempt + 1; following.autoPlay = true
            playingSource = source; ladder = PlaybackLadder(links: found.playable)
            return .play(following)
        } catch { return .failed(reason: error.localizedDescription) }
    }
    private var primaryEpisodeID: Episode.ID? {
        if let standing, visibleEpisodes.contains(where: { $0.id == standing }) { return standing }
        return visibleEpisodes.first?.id
    }
    private var film: Episode {
        Episode(episode: nil, label: resumePosition(for: nil) > 0 ? localized("Resume film") : localized("Play film"), mediaRef: episodeList.first?.mediaRef ?? url, image: card.thumbnail, availableLangs: episodeList.first?.availableLangs)
    }
    private func episodeButton(_ episode: Episode, index: Int, primary: Bool = false) -> some View {
        // Never disabled: a disabled button loses the focus, and the remote with it.
        Button { run { opening = episode.id; await resolve(episode); opening = nil } } label: {
            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 10) {
                    Text(verbatim: name(of: episode, index: index)).font(.system(size: 24, weight: .semibold)).lineLimit(2)
                    if isSerial && resumePosition(for: episode) > 0 { Label("Resume", systemImage: "play.circle").font(.caption) }
                }
                Spacer(minLength: 0)
                if opening == episode.id { ProgressView() }
            }.frame(maxWidth: .infinity, minHeight: 70, alignment: .leading).padding(20)
        }.buttonStyle(SozoProfileButtonStyle()).focused($focus, equals: primary ? .primary : .episode(index)).accessibilityIdentifier("detail.episode.\(index)")
            .contextMenu {
                if isSerial && resumePosition(for: episode) > 0 {
                    Button { run { opening = episode.id; await resolve(episode, fromStart: true); opening = nil } } label: { Label("Play from the beginning", systemImage: "backward.end") }
                }
            }
    }
    private func name(of episode: Episode, index: Int) -> String {
        episode.label ?? localized("Episode \(String(episode.episode ?? index + 1))")
    }
    /// Back to the episode that was playing, which may be another one than was opened.
    private func show(_ id: Episode.ID, in scroll: ScrollViewProxy) {
        guard let index = episodeList.firstIndex(where: { $0.id == id }), isSerial else { focus = .primary; return }
        let place: DetailFocus = id == primaryEpisodeID ? .primary : .episode(index)
        scroll.scrollTo(id, anchor: .center)
        // The tile can take the focus only once the grid has made it.
        Task { @MainActor in
            for _ in 0..<10 where focus != place {
                focus = place
                try? await Task.sleep(for: .milliseconds(100))
            }
        }
    }
    private var statusMenu: some View {
        let current = saved.status(url)
        return Menu {
            ForEach(TitleStatus.allCases) { status in
                Button { run { await setStatus(status == current ? nil : status) } } label: {
                    if status == current { Label(status.title, systemImage: "checkmark") } else { Text(status.title) }
                }
            }
        } label: { SozoActionLabel(title: current?.title ?? "Add to list", symbol: current == nil ? "bookmark" : "bookmark.fill") }
            .accessibilityLabel(Text(current?.title ?? "Add to list")).accessibilityIdentifier("detail.status")
    }
    private func run(_ work: @escaping () async -> Void) { guard !busy else { return }; actionTask = Task { await work() } }
    private func current(_ scope: String) -> Bool { (visible || playback != nil) && !Task.isCancelled && session.profileScopeIdentity == scope }
    private func history(for episode: Episode?, positionMs: Int64 = 0) -> PlaybackHistoryContext {
        PlaybackHistoryContext(provider: provider, contentUrl: url, title: title, thumbnail: detail?.thumbnail ?? card.thumbnail, isSerial: isSerial,
                               episodeIndex: episode.flatMap { selected in episodeList.firstIndex(where: { $0.id == selected.id }) },
                               episodeNumber: episode?.episode, positionMs: positionMs)
    }
    private var progress: TitleProgress {
        TitleProgress(rows: watched.rows(provider: provider, contentUrl: url, scope: session.profileScopeIdentity), opened: resume)
    }
    private func resumePosition(for episode: Episode?) -> Int64 { progress.startMs(of: isSerial ? episode : nil, in: episodeList) }
    private var savedBody: [String: Any] { ["provider": provider, "contentUrl": url, "title": title, "thumbnail": detail?.thumbnail ?? card.thumbnail ?? ""] }
    private func save(_ path: String, _ method: String, notice message: String, apply: () -> Void) async {
        let scope = session.profileScopeIdentity
        saving = true; notice = nil; error = nil
        defer { saving = false }
        do {
            let _: ProfileJSON = try await session.request(path, method: method, body: method == "DELETE" ? ["contentUrl": url] : savedBody)
            guard session.profileScopeIdentity == scope else { return }
            apply()
            if current(scope) { notice = message }
        } catch { if current(scope) { self.error = error.localizedDescription } }
    }
    private func toggleFavorite() async {
        let add = favorite != true
        await save(SavedTitles.favorites, add ? "POST" : "DELETE", notice: add ? localized("Added to favorites") : localized("Removed from favorites")) { saved.setFavorite(url, add) }
    }
    private func setStatus(_ status: TitleStatus?) async {
        if let status { await save(status.path, "POST", notice: status.addedNotice) { saved.setStatus(url, status) } }
        else if let old = saved.status(url) { await save(old.path, "DELETE", notice: localized("Removed from your list")) { saved.setStatus(url, nil) } }
    }
    /// A list that could not be read leaves the buttons on Add.
    private func loadLists() async {
        guard !url.isEmpty else { return }
        await saved.load(scope: session.profileScopeIdentity) { path in
            let value: ProfileJSON = try await session.request(path)
            return value["items"].array.map { $0["contentUrl"].string }
        }
    }
    private func load() async {
        let scope = session.profileScopeIdentity
        loading = true; error = nil; notice = nil; primaryFocused = false; loadComplete = false; episodeList = []; selectedSeason = nil; page = 0; hasMore = false; standing = nil; detail = nil; movieSources = []; movieSubtitles = []; movieHeaders = [:]; movieSkip = nil; episodeSerial = nil; hasExternalSubtitles = false
        defer { loading = false }
        do {
            async let history: Void = watched.load(from: session)
            let value = try await content().detail(url)
            guard current(scope) else { return }
            detail = value
            await loadPage()
            await history
            // A history index is across all pages, not just the first page's seasons.
            // Fetch only until the saved episode is present; leave ordinary browsing paginated.
            while current(scope), hasMore, error == nil,
                  let target = progress.index, target >= episodeList.count, page < 50 {
                await loadPage()
            }
            guard current(scope) else { return }
            let episode = progress.episode(in: episodeList)
            standing = episode?.id
            selectedSeason = episode.flatMap(EpisodeCatalog.season) ?? seasons.first
            loadComplete = page > 0
        } catch { if current(scope) { self.error = error.localizedDescription } }
    }
    private func loadPage() async {
        guard !loadingPage else { return }
        let scope = session.profileScopeIdentity, next = page + 1
        loadingPage = true
        defer { loadingPage = false }
        do {
            let value = try await content().episodes(url, page: next)
            guard current(scope) else { return }
            let incoming = value.episodes ?? []
            var ids = Set(episodeList.map(\.id))
            let fresh = incoming.filter { ids.insert($0.id).inserted }
            episodeList += fresh; page = next
            hasMore = CatalogPagination.hasMore(page: next, newCount: fresh.count, incomingCount: incoming.count, explicit: value.hasMore, totalPages: value.totalPages, pageSize: SourceContent.episodePageSize)
            if next == 1 {
                let movie = value.movieEnvelope
                movieSources = movie.videoSources ?? []; movieSubtitles = movie.subtitles ?? []
                movieHeaders = movie.headers ?? [:]; movieSkip = movie.skip; episodeSerial = value.isSerial
            }
        } catch { if current(scope) { self.error = error.localizedDescription } }
    }
    private func resolve(_ episode: Episode, retrying failed: VideoSource? = nil, positionMs: Int64? = nil, choosingSource: Bool = false, fromStart: Bool = false) async {
        let scope = session.profileScopeIdentity
        resolving = true; error = nil
        let goesOn = failed != nil || choosingSource
        if failed != nil { sourceSwitchPositionMs = positionMs } else if !choosingSource { sourceSwitchPositionMs = fromStart ? 0 : nil }
        defer { resolving = false }
        do {
            async let history: Void = watched.load(from: session)
            let found = try await links(for: episode, fresh: goesOn)
            await history
            guard current(scope) else { return }
            if !goesOn { knewPlace = fromStart || watched.isKnown(scope) }
            adopt(found, for: episode)
            let playable = found.playable
            let same = failed.flatMap { failed in
                playable.first { $0.videoUrl == failed.videoUrl } ?? playable.first { $0.quality == failed.quality && $0.type == failed.type && $0.audio == failed.audio }
            }
            if let source = same { start(source) }
            else if playable.count == 1 && !choosingSource { start(playable[0]) }
            else { showingSources = true }
        } catch {
            guard current(scope) else { return }
            if choosingSource, selectedEpisode?.id == episode.id, !candidates.isEmpty { showingSources = true; return }
            sourceSwitchPositionMs = nil
            self.error = error.localizedDescription
        }
    }
    private struct Links { let playable: [VideoSource]; let headers: [String: String]; let subtitles: [SubtitleTrack]; let skip: SkipTimes? }
    private func content() async throws -> SourceContent {
        SourceContent(source: try await SourceDirectory.shared.source(provider, for: session.profileScopeIdentity, from: session), server: session)
    }
    /// The links this Apple TV can open, best first, or the reason there is none.
    private func links(for episode: Episode, fresh: Bool) async throws -> Links {
        let envelope: MediaEnvelope
        let ownRef = episodeList.first?.mediaRef?.isEmpty == false, languages = MediaLanguages.of(episode)
        // The links that came with a film are only its first language's.
        if !isSerial && !movieSources.isEmpty && (!ownRef || languages.count < 2 && !PlaybackSourcePolicy.unique(movieSources).isEmpty) {
            if fresh { await refreshMovieSources(); try Task.checkCancellation() }
            envelope = MediaEnvelope(videoUrl: nil, type: nil, headers: movieHeaders, videoSources: movieSources, subtitles: movieSubtitles, skip: movieSkip)
        } else {
            guard let ref = episode.mediaRef, !ref.isEmpty else { throw APIError.noPlayableSource }
            envelope = try await content().media(ref, languages: languages)
        }
        let options = envelope.playbackSources
        let preferences = HouseholdProfileSettings(scope: session.profileScopeIdentity)
        let eligible = PlaybackSourcePolicy.constrained(options, maximumHeight: preferences.maximumHeight, dataSaver: preferences.preferredPeakBitRate > 0)
        guard !eligible.isEmpty else {
            throw SourceFailure(reason: PlaybackSourcePolicy.unique(options).isEmpty ? PlaybackSourcePolicy.unplayableReason(options) : localized("Every link for this title is above your maximum quality setting."))
        }
        return Links(playable: PlaybackSourcePolicy.preferred(eligible, quality: UserDefaults.standard.string(forKey: choiceKey), audio: languages.count < 2 ? nil : UserDefaults.standard.string(forKey: audioKey) ?? languages.first), headers: envelope.headers ?? [:], subtitles: envelope.subtitles ?? [], skip: envelope.skip)
    }
    private func adopt(_ links: Links, for episode: Episode) {
        candidates = links.playable; candidateHeaders = links.headers; candidateSubtitles = links.subtitles; candidateSkip = links.skip
        hasExternalSubtitles = !links.subtitles.isEmpty; selectedEpisode = episode
    }
    /// A film's links come with the first episode page; fetch it again so a retry gets fresh ones.
    private func refreshMovieSources() async {
        let scope = session.profileScopeIdentity
        guard let value = try? await content().episodes(url, page: 1), !Task.isCancelled, session.profileScopeIdentity == scope,
              let sources = value.movieEnvelope.videoSources, !sources.isEmpty else { return }
        let movie = value.movieEnvelope
        movieSources = sources; movieSubtitles = movie.subtitles ?? []; movieHeaders = movie.headers ?? [:]; movieSkip = movie.skip
    }
    private var hasNextEpisode: Bool {
        guard isSerial, let selectedEpisode,
              let index = episodeList.firstIndex(where: { $0.id == selectedEpisode.id }) else { return false }
        return index + 1 < episodeList.count || hasMore
    }
    private func episodeAfterSelected() async -> Episode? {
        guard let selectedEpisode,
              let index = episodeList.firstIndex(where: { $0.id == selectedEpisode.id }) else { return nil }
        var attempts = 0
        while index + 1 == episodeList.count && hasMore && error == nil && attempts < 50 {
            attempts += 1
            await loadPage()
            guard !Task.isCancelled else { return nil }
        }
        return episodeList.indices.contains(index + 1) ? episodeList[index + 1] : nil
    }
    private func start(_ source: VideoSource) {
        guard let item = playbackItem(source) else { return }
        playingSource = source; ladder = PlaybackLadder(links: candidates)
        playback = item
    }
    private func playbackItem(_ source: VideoSource) -> PlaybackItem? {
        guard let stream = PlaybackSourcePolicy.playableURL(source.videoUrl, type: source.type) else { return nil }
        let index = selectedEpisode.flatMap { selected in episodeList.firstIndex { $0.id == selected.id } } ?? 0
        let playbackTitle = isSerial ? title + " · " + (selectedEpisode.map { name(of: $0, index: index) } ?? "") : title
        let place = isSerial ? selectedEpisode.map { EpisodeCatalog.place(of: $0, in: episodeList) } : nil
        var item = PlaybackItem(url: stream, title: playbackTitle, headers: PlaybackSourcePolicy.headers(base: candidateHeaders, source: source.headers ?? [:]))
        item.history = history(for: selectedEpisode, positionMs: sourceSwitchPositionMs ?? resumePosition(for: selectedEpisode))
        item.subtitles = candidateSubtitles; item.knewPlace = knewPlace
        item.skip = candidateSkip; item.hasNext = hasNextEpisode
        item.history?.isFinale = isSerial && episodeList.count > 1 && !item.hasNext
        item.subject = SubtitleSubject(title: SubtitleSubject.searchable(title), isSerial: isSerial, season: place?.season, episode: place?.episode,
                                       imdbID: SubtitleSubject.imdbID(in: selectedEpisode?.mediaRef) ?? SubtitleSubject.imdbID(in: url),
                                       year: (detail?.year?.text).flatMap { Int($0.prefix(4)) })
        return item
    }
}

extension WatchHistory {
    func load(from session: SessionStore, always: Bool = false) async {
        await load(scope: session.profileScopeIdentity, always: always) {
            // A title's page waits for this, so not for long.
            let answer: ContinueWatchingEnvelope = try await session.request("auth/history", timeout: 6)
            return answer.items
        }
    }
}
