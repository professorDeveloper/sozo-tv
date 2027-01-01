import AVKit
import SwiftUI

struct PlaybackItem: Identifiable {
    var id = UUID()
    /// Which link of the same title this is: 0, then one more for each automatic switch.
    var attempt = 0
    let url: URL
    let title: String
    let headers: [String: String]
    var history: PlaybackHistoryContext? = nil
    var subtitles: [SubtitleTrack] = []
    /// The history had been read when this play began, so no saved place means there is none.
    var knewPlace = true
    /// nil follows the profile's setting.
    var autoPlay: Bool? = nil
    var notice: String? = nil
    var skip: SkipTimes? = nil
    /// Another episode comes after this one.
    var hasNext = false
    /// What a subtitle search goes by; nil leaves the search out.
    var subject: SubtitleSubject? = nil
    var subtitleStart = SubtitleStart.remembered
}

/// Which subtitle file a video starts with.
enum SubtitleStart {
    /// The profile's usual one, if the video has it.
    case remembered
    /// What was on when the link behind the same video changed.
    case off, track(SubtitleTrack)
    /// The episode before had one from a search, so look for this one's.
    case search(language: String)
}

/// How a link that stopped working, or the way to the next episode, was dealt with.
enum PlaybackRecovery { case play(PlaybackItem), failed(reason: String?) }

/// Keeps one player on screen while the link behind it changes.
struct PlaybackStage: View {
    @State private var item: PlaybackItem
    private let changeSource: (Double?) -> Void
    private let nextEpisode: (PlaybackItem) async -> PlaybackRecovery
    private let retry: (PlaybackItem, Double?) -> Void
    private let recover: (PlaybackItem, PlaybackTrouble) async -> PlaybackRecovery

    init(item: PlaybackItem, changeSource: @escaping (Double?) -> Void, nextEpisode: @escaping (PlaybackItem) async -> PlaybackRecovery, retry: @escaping (PlaybackItem, Double?) -> Void, recover: @escaping (PlaybackItem, PlaybackTrouble) async -> PlaybackRecovery) {
        _item = State(initialValue: item)
        self.changeSource = changeSource; self.nextEpisode = nextEpisode; self.retry = retry; self.recover = recover
    }
    var body: some View {
        let item = item
        TVPlayerView(item: item, changeSource: changeSource, nextEpisode: item.hasNext ? { await nextEpisode(item) } : nil,
                     retry: { retry(item, $0) },
                     recover: { await recover(item, $0) },
                     replace: { self.item = $0 })
            .id(item.attempt)
    }
}

struct TVPlayerView: UIViewControllerRepresentable {
    @EnvironmentObject private var session: SessionStore
    @Environment(\.dismiss) private var dismiss
    let item: PlaybackItem
    var changeSource: ((Double?) -> Void)? = nil
    var nextEpisode: (() async -> PlaybackRecovery)? = nil
    var retry: ((Double?) -> Void)? = nil
    var recover: ((PlaybackTrouble) async -> PlaybackRecovery)? = nil
    var replace: ((PlaybackItem) -> Void)? = nil

    func makeCoordinator() -> Coordinator { Coordinator(session: session, history: item.history, close: { dismiss() }, changeSource: changeSource, nextEpisode: nextEpisode, retry: retry, recover: recover, replace: replace, item: item) }

    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let asset: AVURLAsset
        if HLSPlaylistRelay.needsManifestProxy(item.url), let relayed = HLSPlaylistRelay.loaderURL(item.url) {
            // The loader sends the headers on playlists; the asset option still covers direct segments and keys.
            let loader = RelayedPlaylistLoader(headers: item.headers, endpoint: APIClient.mediaSegmentEndpoint)
            asset = AVURLAsset(url: relayed, options: ["AVURLAssetHTTPHeaderFieldsKey": item.headers])
            asset.resourceLoader.setDelegate(loader, queue: loader.queue)
            context.coordinator.playlistLoader = loader
        } else {
            asset = AVURLAsset(url: item.url, options: ["AVURLAssetHTTPHeaderFieldsKey": item.headers])
        }
        let playerItem = AVPlayerItem(asset: asset)
        let title = AVMutableMetadataItem()
        title.identifier = .commonIdentifierTitle
        title.value = item.title as NSString
        title.extendedLanguageTag = "und"
        playerItem.externalMetadata = [title]
        let settings = HouseholdProfileSettings(scope: session.profileScopeIdentity)
        if let height = settings.maximumHeight {
            playerItem.preferredMaximumResolution = CGSize(width: Double(height) * 16 / 9, height: Double(height))
        }
        playerItem.preferredPeakBitRate = settings.preferredPeakBitRate
        let controller = AVPlayerViewController()
        controller.showsPlaybackControls = true
        controller.playbackControlsIncludeTransportBar = true
        controller.playbackControlsIncludeInfoViews = true
        controller.transportBarIncludesTitleView = true
        controller.requiresLinearPlayback = false
        controller.isSkipForwardEnabled = true
        controller.isSkipBackwardEnabled = true
        controller.view.accessibilityIdentifier = "player.surface"
        controller.delegate = context.coordinator
        controller.player = AVPlayer(playerItem: playerItem)
        context.coordinator.attach(controller.player!, controller: controller, autoPlay: item.autoPlay ?? settings.autoPlay)
        return controller
    }

    func updateUIViewController(_ controller: AVPlayerViewController, context: Context) {}

    static func dismantleUIViewController(_ controller: AVPlayerViewController, coordinator: Coordinator) {
        coordinator.finish()
        controller.player?.pause()
        controller.player = nil
    }

    @MainActor
    final class Coordinator: NSObject, AVPlayerViewControllerDelegate, UIGestureRecognizerDelegate {
        private let session: SessionStore
        private let scope: String
        private let revision: UInt64
        private let history: PlaybackHistoryContext?
        private let close: () -> Void
        private let changeSource: ((Double?) -> Void)?
        private let nextEpisode: (() async -> PlaybackRecovery)?
        private let settings: HouseholdProfileSettings
        private let retry: ((Double?) -> Void)?
        private let recover: ((PlaybackTrouble) async -> PlaybackRecovery)?
        private let replace: ((PlaybackItem) -> Void)?
        private let item: PlaybackItem
        var playlistLoader: RelayedPlaylistLoader?
        #if DEBUG
        private var positionProbe: UILabel?
        #endif
        private var subtitleLabel: UILabel?
        private var captionAttributes: [NSAttributedString.Key: Any] = [:]
        private var subtitleBottom: NSLayoutConstraint?
        private var subtitleTask: Task<Void, Never>?
        private var subtitleObserver: Any?
        private var cues: [SubtitleCue] = []
        private var selectedSubtitle: SubtitleTrack?
        private var subtitleTracks: [SubtitleTrack] = []
        private var subtitleSearch: Task<Void, Never>?
        private var offers: PlayerOffers
        private var offered: PlayerOffers.Offer?
        private var offerLabel: UILabel?
        private var offerBottom: NSLayoutConstraint?
        private var controlsShown = false
        /// Menu takes the countdown away first; the next press leaves the player. Left to itself
        /// AVKit would hide only the buttons and let the countdown go on.
        private lazy var menuPress: UITapGestureRecognizer = {
            let press = UITapGestureRecognizer(target: self, action: #selector(menuPressed))
            press.allowedPressTypes = [NSNumber(value: UIPress.PressType.menu.rawValue)]
            press.isEnabled = false; press.delegate = self
            return press
        }()
        private var leaving = false
        private var legibleGroup: AVMediaSelectionGroup?
        private var previousLegibleOption: AVMediaSelectionOption?
        private var hintTask: Task<Void, Never>?
        private var hint: UILabel?
        private var recovery: Task<Void, Never>?
        private var resumeTarget: Double?
        private var wantsPlay: Bool?
        private weak var controller: AVPlayerViewController?
        private var lifecycleObservers: [NSObjectProtocol] = []
        private var startupTimeout: Task<Void, Never>?
        private var failurePresented = false
        private var stallTimeout: Task<Void, Never>?
        private var lastLogStatus: Int?
        private var lastLogComment: String?
        private var lastLogTime = 0.0
        private var timeControlObservation: NSKeyValueObservation?
        private var player: AVPlayer?
        private var observer: Any?
        private var statusObservation: NSKeyValueObservation?
        private var lastPosition: Double?
        private var lastTick = ProcessInfo.processInfo.systemUptime
        private var playedSeconds = 0.0
        private var sinceSave = 0.0
        private var didResume = false
        private var startupState = PlaybackStartupState(autoPlay: false)
        private var interruptedByBackground = false
        private struct Snapshot { let body: [String: Any]; let position: Double; let duration: Double; let at: Date }
        private var pending: Snapshot?
        private var knowsPlace: Bool
        private var saving = false

        init(session: SessionStore, history: PlaybackHistoryContext?, close: @escaping () -> Void, changeSource: ((Double?) -> Void)?, nextEpisode: (() async -> PlaybackRecovery)?, retry: ((Double?) -> Void)?, recover: ((PlaybackTrouble) async -> PlaybackRecovery)?, replace: ((PlaybackItem) -> Void)?, item: PlaybackItem) {
            self.close = close; self.changeSource = changeSource
            self.nextEpisode = nextEpisode; self.retry = retry; self.item = item
            self.recover = recover; self.replace = replace; knowsPlace = item.knewPlace
            self.session = session; self.history = history
            scope = session.profileScopeIdentity; revision = session.revision
            settings = HouseholdProfileSettings(scope: scope)
            offers = PlayerOffers(times: item.skip, hasNext: nextEpisode != nil, countsDown: settings.playsNextEpisode)
            super.init()
        }
        private var sameScope: Bool { session.profileScopeIdentity == scope && session.revision == revision }
        func attach(_ player: AVPlayer, controller: AVPlayerViewController, autoPlay: Bool) {
            self.player = player; self.controller = controller
            controller.view.addGestureRecognizer(menuPress)
            startupState = PlaybackStartupState(autoPlay: autoPlay)
            if UIApplication.shared.applicationState == .background { startupState.enteredBackground() }
            var files = Set<String>()
            subtitleTracks = item.subtitles.filter { opens($0) && files.insert($0.file).inserted }
            if case .track(let track) = item.subtitleStart, track.isFound, files.insert(track.file).inserted { subtitleTracks.append(track) }
            showMenus()
            if let overlay = controller.contentOverlayView {
                let captions = PaddedLabel()
                captions.numberOfLines = 4; captions.textAlignment = .center
                captions.layer.cornerRadius = 12; captions.clipsToBounds = true
                captions.isHidden = true; captions.accessibilityIdentifier = "player.sidecar.text"
                captions.translatesAutoresizingMaskIntoConstraints = false
                #if DEBUG
                if ProcessInfo.processInfo.arguments.contains("--native-detail-playback") {
                    let probe = UILabel()
                    probe.accessibilityIdentifier = "player.position"
                    probe.text = "0"
                    probe.textColor = .white
                    probe.font = .systemFont(ofSize: 18)
                    probe.translatesAutoresizingMaskIntoConstraints = false
                    overlay.addSubview(probe)
                    NSLayoutConstraint.activate([probe.trailingAnchor.constraint(equalTo: overlay.trailingAnchor, constant: -84), probe.topAnchor.constraint(equalTo: overlay.topAnchor, constant: 50)])
                    positionProbe = probe
                }
                #endif
                overlay.addSubview(captions)
                let bottom = captions.bottomAnchor.constraint(equalTo: overlay.bottomAnchor, constant: -160)
                subtitleBottom = bottom
                NSLayoutConstraint.activate([captions.centerXAnchor.constraint(equalTo: overlay.centerXAnchor), bottom, captions.widthAnchor.constraint(lessThanOrEqualTo: overlay.widthAnchor, multiplier: 0.8)])
                subtitleLabel = captions
                styleCaptions()
                showHint(item.notice ?? localized("Select: playback controls  ·  Play/Pause: pause or resume"), for: 7)
            }
            startSubtitle()
            watchStartup()
            lifecycleObservers.append(NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
                Task { @MainActor [weak self] in
                    self?.interruptedByBackground = true
                    self?.startupState.enteredBackground()
                    self?.enqueueSnapshot(); self?.player?.pause()
                }
            })
            lifecycleObservers.append(NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
                Task { @MainActor [weak self] in
                    guard let self, self.sameScope else { return }
                    self.styleCaptions()
                    // AVKit can restore its pre-background rate before this notification.
                    if self.interruptedByBackground {
                        self.interruptedByBackground = false
                        self.player?.pause()
                    }
                    self.applyStartupAction(self.startupState.becameActive())
                }
            })
            lifecycleObservers.append(NotificationCenter.default.addObserver(forName: AVPlayerItem.mediaSelectionDidChangeNotification, object: player.currentItem, queue: .main) { [weak self] _ in
                Task { @MainActor [weak self] in
                    guard let self, self.selectedSubtitle != nil, let group = self.legibleGroup,
                          self.player?.currentItem?.currentMediaSelection.selectedMediaOption(in: group) != nil else { return }
                    // A native subtitle choice takes precedence over the external caption overlay.
                    self.subtitleTask?.cancel(); self.cues = []; self.selectedSubtitle = nil
                    self.settings.subtitle = nil; self.showMenus()
                    self.legibleGroup = nil; self.previousLegibleOption = nil
                    self.subtitleLabel?.text = nil; self.subtitleLabel?.isHidden = true
                }
            })
            lifecycleObservers.append(NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: player.currentItem, queue: .main) { [weak self] _ in
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.enqueueSnapshot()
                    self.finished()
                }
            })
            lifecycleObservers.append(NotificationCenter.default.addObserver(forName: .AVPlayerItemFailedToPlayToEndTime, object: player.currentItem, queue: .main) { [weak self] note in
                let error = note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.showFailure(self.failure(for: error))
                }
            })
            lifecycleObservers.append(NotificationCenter.default.addObserver(forName: AVPlayerItem.newErrorLogEntryNotification, object: player.currentItem, queue: .main) { [weak self] note in
                let event = (note.object as? AVPlayerItem)?.errorLog()?.events.last
                let status = event?.errorStatusCode, comment = event?.errorComment
                Task { @MainActor [weak self] in
                    self?.lastLogStatus = status; self?.lastLogComment = comment
                    self?.lastLogTime = ProcessInfo.processInfo.systemUptime
                }
            })
            lifecycleObservers.append(NotificationCenter.default.addObserver(forName: AVPlayer.rateDidChangeNotification, object: player, queue: .main) { [weak self] note in
                // A stream that breaks also drops the rate to 0; only a request says what the viewer wants.
                guard note.userInfo?[AVPlayer.rateDidChangeReasonKey] as? AVPlayer.RateDidChangeReason == .setRateCalled,
                      let rate = (note.object as? AVPlayer)?.rate else { return }
                Task { @MainActor [weak self] in
                    guard let self, !self.failurePresented else { return }
                    self.wantsPlay = rate > 0
                }
            })
            timeControlObservation = player.observe(\.timeControlStatus) { [weak self] _, _ in
                Task { @MainActor [weak self] in self?.watchStall() }
            }
            statusObservation = player.currentItem?.observe(\.status, options: [.initial, .new]) { [weak self] _, _ in
                Task { @MainActor [weak self] in self?.ready() }
            }
            observer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 1, preferredTimescale: 600), queue: .main) { [weak self] _ in
                Task { @MainActor [weak self] in self?.tick() }
            }
        }
        func playerViewController(_ playerViewController: AVPlayerViewController, willTransitionToVisibilityOfTransportBar visible: Bool, with coordinator: AVPlayerViewControllerAnimationCoordinator) {
            controlsShown = visible
            placeOverlays()
            coordinator.addCoordinatedAnimations({ [weak self] in
                self?.subtitleLabel?.superview?.layoutIfNeeded()
            }, completion: nil)
        }
        /// Clear of the timeline and of each other.
        private func placeOverlays() {
            menuPress.isEnabled = offerLabel != nil && !controlsShown
            let clear: CGFloat = controlsShown ? -310 : -160
            offerBottom?.constant = clear
            subtitleBottom?.constant = offerLabel == nil ? clear : clear - 80
        }
        private func overlayLabel(_ identifier: String, size: CGFloat) -> UILabel {
            let label = PaddedLabel()
            label.font = .systemFont(ofSize: size, weight: .medium)
            label.textColor = .white
            label.backgroundColor = UIColor.black.withAlphaComponent(0.65)
            label.layer.cornerRadius = 12; label.clipsToBounds = true
            label.accessibilityIdentifier = identifier
            label.translatesAutoresizingMaskIntoConstraints = false
            return label
        }
        private func showHint(_ text: String, for seconds: Double?) {
            hintTask?.cancel(); hintTask = nil
            hint?.removeFromSuperview()
            guard let overlay = controller?.contentOverlayView else { return }
            let label = overlayLabel("player.hint", size: 22)
            label.text = text
            overlay.addSubview(label)
            NSLayoutConstraint.activate([label.leadingAnchor.constraint(equalTo: overlay.leadingAnchor, constant: 84), label.topAnchor.constraint(equalTo: overlay.topAnchor, constant: 50), label.trailingAnchor.constraint(lessThanOrEqualTo: overlay.trailingAnchor, constant: -84)])
            hint = label
            UIAccessibility.post(notification: .announcement, argument: text)
            guard let seconds else { return }
            hintTask = Task { [weak label] in
                try? await Task.sleep(for: .seconds(seconds))
                guard !Task.isCancelled else { return }
                label?.removeFromSuperview()
            }
        }
        private func opens(_ track: SubtitleTrack) -> Bool {
            guard !track.file.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                  let url = URL(string: track.file, relativeTo: item.url)?.absoluteURL else { return false }
            #if DEBUG
            if url.isFileURL && ProcessInfo.processInfo.arguments.contains("--player-smoke") { return true }
            #endif
            return SidecarSubtitles.isRemoteURL(url)
        }
        private func showMenus() {
            var actions: [UIMenuElement] = [
                UIAction(title: localized("Back 10 seconds"), image: UIImage(systemName: "gobackward.10")) { [weak self] _ in self?.seek(by: -10) },
                UIAction(title: localized("Forward 10 seconds"), image: UIImage(systemName: "goforward.10")) { [weak self] _ in self?.seek(by: 10) },
                UIAction(title: localized("Play from the beginning"), image: UIImage(systemName: "backward.end")) { [weak self] _ in self?.playFromStart() }
            ]
            if changeSource != nil {
                actions.append(UIAction(title: localized("Source & quality"), image: UIImage(systemName: "rectangle.stack")) { [weak self] _ in
                    guard let self, self.sameScope else { return }
                    let position = self.sourceSwitchPosition
                    self.enqueueSnapshot(); self.player?.pause(); self.changeSource?(position)
                })
            }
            if nextEpisode != nil {
                actions.append(UIAction(title: localized("Next episode"), image: UIImage(systemName: "forward.end")) { [weak self] _ in self?.goOn() })
            }
            var menus = [UIMenu(title: localized("Playback options"), image: UIImage(systemName: "slider.horizontal.3"), children: actions)]
            var tracks: [UIMenuElement] = []
            if !subtitleTracks.isEmpty {
                tracks.append(UIAction(title: localized("External subtitles off"), state: selectedSubtitle == nil ? .on : .off) { [weak self] _ in self?.choose(nil) })
                for track in subtitleTracks {
                    tracks.append(UIAction(title: track.label ?? localized("Subtitle"), image: UIImage(systemName: "captions.bubble"), state: track == selectedSubtitle ? .on : .off) { [weak self] _ in self?.choose(track) })
                }
            }
            if item.subject != nil {
                tracks.append(UIAction(title: localized("Search for subtitles…"), image: UIImage(systemName: "magnifyingglass")) { [weak self] _ in self?.searchSubtitles() })
            }
            if !tracks.isEmpty {
                menus.append(UIMenu(title: localized("External subtitles"), image: UIImage(systemName: "captions.bubble"), children: tracks))
            }
            controller?.transportBarCustomMenuItems = menus
        }
        /// The viewer's own choice, which the profile keeps for the next video.
        private func choose(_ track: SubtitleTrack?) {
            subtitleSearch?.cancel(); subtitleSearch = nil
            settings.subtitle = track.map { ($0.label, $0.language ?? SubtitleChoice.language(of: $0)) }
            selectSubtitle(track, chosen: true)
        }
        private func startSubtitle() {
            let usual = settings.subtitle.map { SubtitleTrack(label: $0.label, file: "", language: $0.language) }
            let known = SubtitleChoice.index(in: subtitleTracks, remembered: usual).map { subtitleTracks[$0] }
            switch item.subtitleStart {
            case .off: break
            case .track(let track):
                // A fresh link brings fresh addresses for its own subtitles.
                let same = track.isFound ? nil : SubtitleChoice.index(in: subtitleTracks, remembered: track).map { subtitleTracks[$0] }
                selectSubtitle(same ?? track, chosen: false)
            case .remembered: if let known { selectSubtitle(known, chosen: false) }
            case .search(let language):
                if let known { selectSubtitle(known, chosen: false); return }
                guard let subject = item.subject else { return }
                let finder = SubtitleFinder(session: session, subject: subject)
                subtitleSearch = Task { [weak self] in
                    await finder.find(title: subject.title, language: language)
                    guard !Task.isCancelled, let self, self.sameScope else { return }
                    self.subtitleSearch = nil
                    guard let found = finder.results.first, found.language == language else {
                        self.showHint(localized("No subtitles in your language were found for this episode."), for: 5)
                        return
                    }
                    self.subtitleTracks.append(found.track)
                    self.selectSubtitle(found.track, chosen: false)
                }
            }
        }
        private func searchSubtitles() {
            guard sameScope, let subject = item.subject, let controller else { return }
            let playing = (player?.rate ?? 0) > 0
            let close = { [weak self, weak controller] in
                controller?.dismiss(animated: true)
                guard let self, self.sameScope, playing else { return }
                self.player?.play()
            }
            let finder = SubtitleFinder(session: session, subject: subject)
            let search = SubtitleSearchView(finder: finder, session: session, subject: subject, pick: { [weak self] track in
                if let self, self.sameScope {
                    if !self.subtitleTracks.contains(where: { $0.file == track.file }) { self.subtitleTracks.append(track) }
                    self.choose(track)
                }
                close()
            }, close: close)
            let screen = UIHostingController(rootView: search.environment(\.locale, AppLanguage.locale))
            screen.modalPresentationStyle = .overFullScreen
            screen.view.backgroundColor = .clear
            Task { [weak self, weak controller] in
                // The menu this was chosen from is still closing.
                for _ in 0..<40 where controller?.presentedViewController != nil { try? await Task.sleep(for: .milliseconds(50)) }
                guard let self, self.sameScope, !self.leaving, let controller, controller.presentedViewController == nil else { return }
                self.player?.pause()
                controller.present(screen, animated: true) { finder.isOnScreen = true }
            }
        }
        private func selectSubtitle(_ track: SubtitleTrack?, chosen: Bool) {
            subtitleTask?.cancel(); cues = []; selectedSubtitle = track
            showMenus()
            if let subtitleObserver { player?.removeTimeObserver(subtitleObserver) }
            subtitleObserver = nil
            subtitleLabel?.text = nil; subtitleLabel?.isHidden = true
            guard let track else {
                if let legibleGroup { player?.currentItem?.select(previousLegibleOption, in: legibleGroup) }
                legibleGroup = nil; previousLegibleOption = nil
                return
            }
            showCaption(localized("Loading subtitles…"))
            subtitleTask = Task { [weak self] in
                guard let self else { return }
                do {
                    guard let url = URL(string: track.file, relativeTo: item.url)?.absoluteURL else { throw URLError(.badURL) }
                    let data: Data
                    #if DEBUG
                    if url.isFileURL && ProcessInfo.processInfo.arguments.contains("--player-smoke") {
                        data = try Data(contentsOf: url)
                    } else {
                        data = try await subtitleData(url, isFound: track.isFound)
                    }
                    #else
                    data = try await subtitleData(url, isFound: track.isFound)
                    #endif
                    let cipher = track.cipher, language = track.language ?? SubtitleChoice.language(of: track)
                    let parsed = try await Task.detached(priority: .userInitiated) {
                        let plain = try cipher.map {
                            try SidecarSubtitles.decryptCueText(data, alg: $0.alg, key: $0.key, iv: $0.iv, scope: $0.scope, encoding: $0.encoding)
                        } ?? data
                        return try SidecarSubtitles.parse(plain, language: language)
                    }.value
                    guard !Task.isCancelled, sameScope, selectedSubtitle == track else { return }
                    let group = try? await player?.currentItem?.asset.loadMediaSelectionGroup(for: .legible)
                    guard !Task.isCancelled, sameScope, selectedSubtitle == track else { return }
                    cues = parsed
                    if let group {
                        if legibleGroup == nil { previousLegibleOption = player?.currentItem?.currentMediaSelection.selectedMediaOption(in: group) }
                        legibleGroup = group
                        player?.currentItem?.select(nil, in: group)
                    }
                    updateSubtitles()
                    if subtitleObserver == nil, let player {
                        subtitleObserver = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.1, preferredTimescale: 600), queue: .main) { [weak self] _ in
                            Task { @MainActor [weak self] in self?.updateSubtitles() }
                        }
                    }
                } catch {
                    guard !Task.isCancelled, sameScope, selectedSubtitle == track else { return }
                    // A failed replacement must not leave the previously selected native track off.
                    selectSubtitle(nil, chosen: chosen)
                    let message = localized("This subtitle file could not be loaded. Try another subtitle track.")
                    // Nobody asked for it just now, so it does not interrupt the video.
                    guard chosen, let controller, controller.presentedViewController == nil else { showHint(message, for: 6); return }
                    let alert = UIAlertController(title: localized("Subtitles unavailable"), message: message, preferredStyle: .alert)
                    alert.addAction(UIAlertAction(title: localized("OK"), style: .default))
                    controller.present(alert, animated: true)
                }
            }
        }
        private func subtitleData(_ url: URL, isFound: Bool) async throws -> Data {
            guard SidecarSubtitles.isRemoteURL(url) else { throw URLError(.badURL) }
            var request = URLRequest(url: url, timeoutInterval: 15)
            // What the video's source asks for is no business of the subtitle service.
            for (name, value) in isFound ? [:] : item.headers {
                if ["referer", "origin", "user-agent", "accept-language"].contains(name.lowercased()) {
                    request.setValue(value, forHTTPHeaderField: name)
                }
            }
            let config = URLSessionConfiguration.ephemeral
            config.httpShouldSetCookies = false
            let transport = URLSession(configuration: config)
            defer { transport.invalidateAndCancel() }
            let (bytes, response) = try await transport.bytes(for: request)
            guard let response = response as? HTTPURLResponse, (200..<300).contains(response.statusCode), response.expectedContentLength <= SidecarSubtitles.maximumBytes else { throw URLError(.badServerResponse) }
            var data = Data()
            for try await byte in bytes {
                try Task.checkCancellation()
                guard data.count < SidecarSubtitles.maximumBytes else { throw URLError(.dataLengthExceedsMaximum) }
                data.append(byte)
            }
            return data
        }
        private func updateSubtitles() {
            guard sameScope, let player else { subtitleLabel?.isHidden = true; return }
            let text = SidecarSubtitles.text(at: player.currentTime().seconds, cues: cues)
            showCaption(text)
        }
        private func updateOffer() {
            guard !leaving, !failurePresented, let player, let current = player.currentItem else { return }
            let offer = offers.offer(at: player.currentTime().seconds, duration: current.duration.seconds)
            guard offer != offered else { return }
            let before = offered
            offered = offer
            switch offer {
            case .skipIntro(let end): showActions([skip(localized("Skip intro"), to: end)])
            case .skipCredits(let end): showActions([skip(localized("Skip credits"), to: end)])
            case .nextEpisode(let seconds):
                let text = localized("Next episode in \(seconds) s")
                if case .nextEpisode = before { offerLabel?.text = text; return }
                showActions([UIAction(title: localized("Next episode")) { [weak self] _ in self?.goOn() },
                             UIAction(title: localized("Cancel")) { [weak self] _ in self?.declineNext() }])
                guard let overlay = controller?.contentOverlayView else { return }
                let label = overlayLabel("player.next", size: 28)
                label.text = text
                overlay.addSubview(label)
                let bottom = label.bottomAnchor.constraint(equalTo: overlay.bottomAnchor)
                offerLabel = label; offerBottom = bottom
                placeOverlays()
                NSLayoutConstraint.activate([label.trailingAnchor.constraint(equalTo: overlay.trailingAnchor, constant: -84), bottom])
                UIAccessibility.post(notification: .announcement, argument: text)
            case .goOn: goOn()
            case nil: showActions([])
            }
        }
        private func showActions(_ actions: [UIAction]) {
            offerLabel?.removeFromSuperview(); offerLabel = nil; offerBottom = nil
            placeOverlays()
            controller?.contextualActions = actions
        }
        private func skip(_ title: String, to end: Double) -> UIAction {
            UIAction(title: title) { [weak self] _ in
                guard let self, let player = self.player else { return }
                self.showActions([])
                player.seek(to: CMTime(seconds: end, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: CMTime(seconds: 1, preferredTimescale: 600))
            }
        }
        private func declineNext() {
            offers.declineNext(); offered = nil; showActions([])
        }
        @objc private func menuPressed() { declineNext() }
        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
        private func finished() {
            guard sameScope, !leaving else { return }
            switch offers.atEnd(position: player?.currentTime().seconds ?? 0) {
            case .goOn: goOn()
            case .leave: leaving = true; close()
            case .ask: askForNextEpisode(title: localized("Episode finished"), message: localized("Continue with the next episode?"), action: localized("Next episode"))
            }
        }
        /// The player stays on screen while the next episode is looked up.
        private func goOn() {
            guard sameScope, !leaving, let nextEpisode else { return }
            leaving = true
            enqueueSnapshot(); player?.pause(); startupTimeout?.cancel(); stallTimeout?.cancel(); showActions([])
            showHint(localized("Loading the next episode…"), for: nil)
            let found = selectedSubtitle.flatMap { $0.isFound ? $0.language : nil }
            recovery = Task { [weak self] in
                let outcome = await nextEpisode()
                guard !Task.isCancelled, let self, self.sameScope else { return }
                switch outcome {
                case .play(var next):
                    if let found { next.subtitleStart = .search(language: found) }
                    self.replace?(next)
                case .failed(let reason):
                    self.hint?.removeFromSuperview(); self.leaving = false
                    self.askForNextEpisode(title: localized("The next episode did not open"), message: reason ?? localized("Please try again."), action: localized("Try again"))
                }
            }
        }
        private func askForNextEpisode(title: String, message: String, action: String) {
            Task { [weak self] in
                // The menu this was chosen from is still closing when the answer comes back quickly.
                for _ in 0..<60 where self?.controller?.presentedViewController != nil { try? await Task.sleep(for: .milliseconds(50)) }
                self?.showNextEpisodeQuestion(title: title, message: message, action: action)
            }
        }
        private func showNextEpisodeQuestion(title: String, message: String, action: String) {
            guard sameScope, !leaving, let controller, controller.presentedViewController == nil else { return }
            let alert = UIAlertController(title: title, message: message, preferredStyle: .alert)
            alert.addAction(UIAlertAction(title: action, style: .default) { [weak self] _ in self?.goOn() })
            if isMidEpisode {
                alert.addAction(UIAlertAction(title: localized("Continue watching"), style: .default) { [weak self] _ in self?.player?.play() })
            }
            alert.addAction(UIAlertAction(title: localized("Back to episodes"), style: .cancel) { [weak self] _ in self?.close() })
            controller.present(alert, animated: true)
        }
        /// Asked for from the menu, the next episode can fail with half of this one unseen.
        private var isMidEpisode: Bool {
            guard let player, let length = player.currentItem?.duration.seconds, length.isFinite else { return false }
            return player.currentTime().seconds < length - 1
        }
        private var sourceSwitchPosition: Double? {
            guard let player, didResume || player.currentItem?.status == .readyToPlay else { return nil }
            return PlaybackPosition.kept(current: player.currentTime().seconds, lastSeen: lastPosition, resumingTo: resumeTarget)
        }
        private func seek(by seconds: Double) {
            guard let player, let item = player.currentItem, item.status == .readyToPlay,
                  item.duration.seconds.isFinite, item.duration.seconds > 0 else { return }
            let position = min(max(0, player.currentTime().seconds + seconds), max(0, item.duration.seconds - 0.1))
            player.seek(to: CMTime(seconds: position, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
        }
        private func styleCaptions() {
            let style = CaptionStyle(size: settings.captionSize), text = subtitleLabel?.text
            captionAttributes = style.attributes
            subtitleLabel?.backgroundColor = style.background; subtitleLabel?.attributedText = nil
            if subtitleLabel?.isHidden == false { showCaption(text) }
        }
        private func showCaption(_ text: String?) {
            if subtitleLabel?.text != text {
                subtitleLabel?.attributedText = text.map { NSAttributedString(string: $0, attributes: captionAttributes) }
                subtitleLabel?.textAlignment = .center
            }
            subtitleLabel?.isHidden = text == nil
        }
        private func playFromStart() {
            guard sameScope, let player, player.currentItem?.status == .readyToPlay else { return }
            knowsPlace = true; resumeTarget = nil
            player.seek(to: .zero, toleranceBefore: .zero, toleranceAfter: .zero)
            player.play()
        }
        private func ready() {
            #if DEBUG
            defer { reportProbe() }
            #endif
            guard sameScope else { player?.pause(); close(); return }
            if player?.currentItem?.status == .failed {
                showFailure(failure(for: player?.currentItem?.error))
                return
            }
            guard !didResume, let player, player.currentItem?.status == .readyToPlay else { return }
            didResume = true
            if let history, history.positionMs > 0 {
                let duration = player.currentItem?.duration.seconds ?? 0
                let position = Double(history.positionMs) / 1000
                if duration.isFinite && position < duration - 1 {
                    guard startupState.becameReady(needsResume: true) == .seek else { return }
                    resumeTarget = position
                    watchStartup()
                    player.seek(to: CMTime(seconds: position, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] succeeded in
                        Task { @MainActor [weak self] in
                            guard let self, self.sameScope, let player = self.player else { return }
                            let position = player.currentTime().seconds
                            if PlaybackPosition.landed(seekFinished: succeeded, at: position) { self.started() }
                            self.lastPosition = position
                            self.applyStartupAction(self.startupState.resumeCompleted(success: succeeded))
                        }
                    }
                    return
                }
            }
            started()
            applyStartupAction(startupState.becameReady(needsResume: false))
        }
        /// Covers loading and then the jump to the saved place: an item can be ready while the
        /// segments at that place never arrive, and AVPlayer reports nothing.
        private func watchStartup() {
            startupTimeout?.cancel()
            startupTimeout = Task { [weak self] in
                try? await Task.sleep(for: .seconds(35))
                guard !Task.isCancelled else { return }
                self?.showFailure(.timedOut)
            }
        }
        private func started() { startupTimeout?.cancel(); startupTimeout = nil; resumeTarget = nil }
        private func applyStartupAction(_ action: PlaybackStartupState.Action) {
            // Defer initial Play during transient inactivity; a background event cancels it.
            // Checking live state also covers notification/seek-completion delivery races.
            let activity: PlaybackStartupState.Activity
            switch UIApplication.shared.applicationState {
            case .active: activity = .active
            case .background: activity = .background
            default: activity = .inactive
            }
            if startupState.apply(action, activity: activity) == .play { player?.play() }
        }
        private func tick() {
            #if DEBUG
            defer { reportProbe() }
            #endif
            guard sameScope else { player?.pause(); close(); return }
            guard let player, player.currentItem?.status == .readyToPlay else { return }
            updateOffer()
            let now = ProcessInfo.processInfo.systemUptime
            let position = player.currentTime().seconds
            defer { lastPosition = position; lastTick = now }
            guard position.isFinite, let previous = lastPosition else { return }
            let delta = position - previous
            // Seeking, buffering and paused time never count as playback.
            if player.rate > 0 && delta > 0 && delta < 3 {
                let elapsed = min(delta, max(0, now - lastTick))
                playedSeconds += elapsed; sinceSave += elapsed
                started()
            }
            if sinceSave >= 30 { enqueueSnapshot(); sinceSave = 0 }
        }
        private func enqueueSnapshot() {
            guard sameScope, playedSeconds >= 1, let player, let history,
                  player.currentItem?.status == .readyToPlay else { return }
            let position = player.currentTime().seconds, duration = player.currentItem?.duration.seconds ?? 0
            let at = Date()
            guard let body = history.payload(positionSeconds: position, durationSeconds: duration, at: at) else { return }
            let snapshot = Snapshot(body: body, position: position, duration: duration, at: at)
            // This also runs while SwiftUI takes the player down, when nothing may be published.
            if knowsPlace { Task { self.keep(snapshot) } }
            pending = snapshot
            guard !saving else { return }
            saving = true
            Task { [self] in
                defer { saving = false }
                while let next = pending, sameScope {
                    pending = nil
                    guard await mayReplace(next) else { continue }
                    do {
                        let _: MessageResponse = try await session.request("auth/history", method: "POST", body: next.body)
                        WatchHistory.shared.saved(at: next.at)
                    } catch {
                        // Retain newest progress for the next periodic save; never retry into another scope.
                        if pending == nil, sameScope { pending = next }
                        break
                    }
                }
            }
        }
        private func keep(_ snapshot: Snapshot) {
            guard let history else { return }
            WatchHistory.shared.keep(history, positionSeconds: snapshot.position, durationSeconds: snapshot.duration, scope: scope, at: snapshot.at)
        }
        /// The page could not read the history, so this play may have begun at the start of a
        /// title that was left further on. That place stays until the play has passed it.
        private func mayReplace(_ snapshot: Snapshot) async -> Bool {
            if knowsPlace { return true }
            await WatchHistory.shared.load(from: session)
            guard let history, sameScope, WatchHistory.shared.allows(history, positionSeconds: snapshot.position, scope: scope) else { return false }
            knowsPlace = true
            keep(snapshot)
            return true
        }
        #if DEBUG
        private func reportProbe() {
            if let position = player?.currentTime().seconds, position.isFinite {
                positionProbe?.text = String(Int(position))
            }
            guard ProcessInfo.processInfo.arguments.contains("--player-smoke"),
                  let player, player.currentItem?.status == .readyToPlay else { return }
            let position = player.currentTime().seconds
            guard position.isFinite else { return }
            NotificationCenter.default.post(name: .sozoPlaybackProbe, object: nil,
                userInfo: ["status": "\(player.rate > 0 ? "Playing" : "Paused") • \(Int(position))s"])
        }
        #endif
        /// AVPlayer usually recovers from a stall by itself; only a long one is reported. Its
        /// stall notification is not sent when the viewer jumps to a part that never loads.
        private func watchStall() {
            guard player?.timeControlStatus == .waitingToPlayAtSpecifiedRate else {
                stallTimeout?.cancel(); stallTimeout = nil
                return
            }
            guard stallTimeout == nil else { return }
            stallTimeout = Task { [weak self] in
                try? await Task.sleep(for: .seconds(30))
                guard !Task.isCancelled else { return }
                self?.showFailure(.stalled)
            }
        }
        /// Error-log entries AVPlayer already recovered from must not explain a later failure.
        private func failure(for error: Error?) -> PlaybackFailure {
            let recent = ProcessInfo.processInfo.systemUptime - lastLogTime < 10
            return PlaybackFailure(error: error, logStatus: recent ? lastLogStatus : nil, logComment: recent ? lastLogComment : nil)
        }
        private func showFailure(_ failure: PlaybackFailure) {
            guard !failurePresented, !leaving, sameScope, controller != nil else { return }
            let trouble = PlaybackTrouble(failure: failure, position: sourceSwitchPosition, playedSeconds: playedSeconds, wantsPlay: wantsPlay)
            failurePresented = true; player?.pause(); startupTimeout?.cancel(); stallTimeout?.cancel()
            enqueueSnapshot(); showActions([])
            guard let recover, let replace else { presentFailure(trouble, reason: nil); return }
            showHint(localized("This link did not play. Trying another one…"), for: nil)
            recovery = Task { [weak self] in
                let outcome = await recover(trouble)
                guard !Task.isCancelled, let self, self.sameScope else { return }
                switch outcome {
                case .play(var next):
                    // The same video goes on with the same subtitles.
                    next.subtitleStart = self.subtitleSearch != nil ? self.item.subtitleStart : self.selectedSubtitle.map(SubtitleStart.track) ?? .off
                    replace(next)
                case .failed(let reason):
                    self.hint?.removeFromSuperview()
                    self.presentFailure(trouble, reason: reason)
                }
            }
        }
        private func presentFailure(_ trouble: PlaybackTrouble, reason: String?) {
            guard let controller else { return }
            let position = trouble.position
            let alert = UIAlertController(title: localized("Playback unavailable"), message: reason ?? trouble.failure.message, preferredStyle: .alert)
            if trouble.failure.isRetryable, let retry {
                alert.addAction(UIAlertAction(title: localized("Retry"), style: .default) { [weak self] _ in
                    guard let self else { return }
                    if self.sameScope { retry(position) } else { self.close() }
                })
            }
            if let changeSource {
                alert.addAction(UIAlertAction(title: localized("Choose another source"), style: .default) { [weak self] _ in
                    guard let self else { return }
                    if self.sameScope { changeSource(position) } else { self.close() }
                })
            }
            alert.addAction(UIAlertAction(title: localized("Close"), style: .cancel) { [weak self] _ in self?.close() })
            (controller.presentedViewController ?? controller).present(alert, animated: true)
        }
        func finish() {
            startupState.finish()
            tick(); enqueueSnapshot()
            if let observer { player?.removeTimeObserver(observer) }
            if let subtitleObserver { player?.removeTimeObserver(subtitleObserver) }
            #if DEBUG
            positionProbe?.removeFromSuperview(); positionProbe = nil
            #endif
            subtitleObserver = nil; subtitleTask?.cancel(); subtitleTask = nil
            subtitleSearch?.cancel(); subtitleSearch = nil
            offerLabel?.removeFromSuperview(); offerLabel = nil; offerBottom = nil
            subtitleLabel?.removeFromSuperview(); subtitleLabel = nil; subtitleBottom = nil; cues = []
            observer = nil; statusObservation = nil; timeControlObservation = nil; player = nil
            startupTimeout?.cancel(); startupTimeout = nil
            stallTimeout?.cancel(); stallTimeout = nil
            hintTask?.cancel(); hintTask = nil
            hint?.removeFromSuperview(); hint = nil
            recovery?.cancel(); recovery = nil
            lifecycleObservers.forEach { NotificationCenter.default.removeObserver($0) }
            lifecycleObservers = []; controller = nil
        }
    }
}

private final class PaddedLabel: UILabel {
    private let padding = UIEdgeInsets(top: 11, left: 18, bottom: 11, right: 18)
    override func drawText(in rect: CGRect) { super.drawText(in: rect.inset(by: padding)) }
    // Measured without the padding, or a full line would wrap once more and be cut.
    override func textRect(forBounds bounds: CGRect, limitedToNumberOfLines lines: Int) -> CGRect {
        let text = super.textRect(forBounds: bounds.inset(by: padding), limitedToNumberOfLines: lines)
        return CGRect(x: text.minX - padding.left, y: text.minY - padding.top, width: text.width + padding.left + padding.right, height: text.height + padding.top + padding.bottom)
    }
}
