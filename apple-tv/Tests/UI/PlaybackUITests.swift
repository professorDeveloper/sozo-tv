import XCTest

final class PlaybackUITests: XCTestCase {
    let app = XCUIApplication()
    let clip = "/tmp/sozo-tvos-playback-smoke.mp4"
    private func launch(autoPlay: Bool = true) throws {
        try XCTSkipUnless(FileManager.default.fileExists(atPath: clip), "Generate the local test clip using scripts/check-playback.sh")
        continueAfterFailure = false
        app.launchArguments = ["--player-smoke"] + (autoPlay ? [] : ["--autoplay-off"])
        app.launchEnvironment["SOZO_PLAYBACK_FILE"] = clip
        app.launch()
    }
    private func expect(_ prefix: String) {
        let state = app.staticTexts["playback.probe"]
        XCTAssertTrue(state.waitForExistence(timeout: 10))
        let expected = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label BEGINSWITH %@", prefix), object: state)
        XCTAssertEqual(XCTWaiter.wait(for: [expected], timeout: 15), .completed, app.debugDescription)
    }
    func testNativePlaybackResumesAndRemotePauses() throws {
        try launch()
        expect("Playing")
        let seconds = Int(app.staticTexts["playback.probe"].label.components(separatedBy: " • ").last?.dropLast() ?? "") ?? 0
        XCTAssertGreaterThanOrEqual(seconds, 10)
        XCUIRemote.shared.press(.playPause)
        expect("Paused")
        XCUIRemote.shared.press(.playPause)
        expect("Playing")
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = "Native AVKit resumed playback"; shot.lifetime = .keepAlways; add(shot)
    }
    func testAutoPlayOffWaitsForRemote() throws {
        try launch(autoPlay: false)
        expect("Paused")
        XCUIRemote.shared.press(.playPause)
        expect("Playing")
    }
    func testUnreadableVideoShowsRecoveryAction() throws {
        continueAfterFailure = false
        let broken = FileManager.default.temporaryDirectory.appendingPathComponent("sozo-unreadable-player-fixture.mp4")
        try Data("not a video".utf8).write(to: broken)
        defer { try? FileManager.default.removeItem(at: broken) }
        app.launchArguments = ["--player-smoke"]
        app.launchEnvironment["SOZO_PLAYBACK_FILE"] = broken.path
        app.launch()
        XCTAssertTrue(app.alerts["Playback unavailable"].waitForExistence(timeout: 15), app.debugDescription)
        XCTAssertTrue(app.buttons["Choose another source"].exists)
        XCTAssertTrue(app.buttons["Close"].exists)
        XCTAssertFalse(app.buttons["Retry"].exists, "Retrying the same unreadable file cannot help")
    }

    func testRemoteSelectShowsNativeTimelineAndPlaybackControls() throws {
        try launch(); expect("Playing")
        XCUIRemote.shared.press(.select)
        XCTAssertTrue(app.otherElements["Media Controls"].waitForExistence(timeout: 6), app.debugDescription)
        XCTAssertTrue(app.cells["AVAudibleSettings"].exists, app.debugDescription)
        XCTAssertTrue(app.cells.matching(NSPredicate(format: "label CONTAINS 'Playback options'")).firstMatch.exists, app.debugDescription)
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = "Native player controls and timeline"; shot.lifetime = .keepAlways; add(shot)
    }

    private func openPlayerMenu(_ title: String) {
        XCTAssertTrue(app.otherElements["player.surface"].waitForExistence(timeout: 10), app.debugDescription)
        let menu = app.cells.matching(NSPredicate(format: "label CONTAINS %@", title)).firstMatch
        for _ in 0..<12 {
            // The controls shown when a video starts hide by themselves, also between two checks here.
            guard menu.exists else {
                XCUIRemote.shared.press(.select)
                _ = menu.waitForExistence(timeout: 3)
                continue
            }
            if menu.hasFocus { XCUIRemote.shared.press(.select); return }
            let current = app.cells.matching(NSPredicate(format: "hasFocus == true")).firstMatch
            XCUIRemote.shared.press(!current.exists ? .up : current.frame.midX < menu.frame.midX ? .right : .left)
        }
        XCTFail("Could not focus \(title): \(app.debugDescription)")
    }
    private func choosePlayerAction(_ title: String) {
        let matches = app.cells.matching(NSPredicate(format: "label BEGINSWITH %@", title))
        XCTAssertTrue(matches.firstMatch.waitForExistence(timeout: 4), app.debugDescription)
        for _ in 0..<10 {
            if matches.matching(NSPredicate(format: "hasFocus == true")).firstMatch.exists { XCUIRemote.shared.press(.select); return }
            let current = app.cells.matching(NSPredicate(format: "hasFocus == true")).firstMatch
            XCUIRemote.shared.press(current.exists && current.frame.midY > matches.firstMatch.frame.midY ? .up : .down)
        }
        XCTFail("Could not focus \(title): \(app.debugDescription)")
    }
    func testNextEpisodeAndSourceChangeMenuReturnToCaller() throws {
        for (action, route) in [("Source & quality", "Source picker requested"), ("Next episode", "Next episode requested")] {
            try launch(); expect("Playing")
            openPlayerMenu("Playback options"); choosePlayerAction(action)
            XCTAssertTrue(app.staticTexts[route].waitForExistence(timeout: 6), app.debugDescription)
        }
    }
    func testExternalSubtitleTrackRendersAndCanBeDisabled() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("sozo-sidecar-smoke.vtt")
        try Data("WEBVTT\n\n00:00:00.000 --> 00:01:00.000\nFixture caption\n".utf8).write(to: file)
        defer { try? FileManager.default.removeItem(at: file) }
        app.launchEnvironment["SOZO_SUBTITLE_FILE"] = file.path
        try launch(); expect("Playing")
        openPlayerMenu("External subtitles"); choosePlayerAction("Fixture English")
        XCTAssertTrue(app.staticTexts["player.sidecar.text"].waitForExistence(timeout: 8), app.debugDescription)
        XCTAssertEqual(app.staticTexts["player.sidecar.text"].label, "Fixture caption")
        XCTAssertLessThan(app.staticTexts["player.sidecar.text"].frame.maxY, 810, "Captions must clear the native transport controls")
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = "External subtitles on native player"; shot.lifetime = .keepAlways; add(shot)
        openPlayerMenu("External subtitles"); choosePlayerAction("External subtitles off")
        let hidden = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.staticTexts["player.sidecar.text"])
        XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 5), .completed)
    }

    private func focusAndSelectButton(_ title: String) {
        let target = app.buttons[title]
        XCTAssertTrue(target.waitForExistence(timeout: 10), app.debugDescription)
        for _ in 0..<25 {
            if target.hasFocus { XCUIRemote.shared.press(.select); return }
            let current = app.buttons.matching(NSPredicate(format: "hasFocus == true")).firstMatch
            if current.exists && target.frame.maxY < current.frame.minY { XCUIRemote.shared.press(.up) }
            else if current.exists && target.frame.minY > current.frame.maxY { XCUIRemote.shared.press(.down) }
            else { XCUIRemote.shared.press(current.exists && target.frame.midX < current.frame.midX ? .left : .right) }
        }
        XCTFail("Cannot focus \(title): \(app.debugDescription)")
    }
    func testDetailPlayerChangesSourceAndAdvancesToNextEpisode() throws {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback"]
        app.launch()
        focusAndSelectButton("profile.pick.adult")
        focusAndSelectButton("home.featured")
        focusAndSelectButton("detail.episode.0")
        openPlayerMenu("External subtitles"); choosePlayerAction("English")
        XCTAssertTrue(app.staticTexts["player.sidecar.text"].waitForExistence(timeout: 8), app.debugDescription)
        XCTAssertEqual(app.staticTexts["player.sidecar.text"].label, "Local server subtitle")
        openPlayerMenu("Playback options"); choosePlayerAction("Forward 10 seconds")
        let position = app.staticTexts["player.position"]
        let advanced = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in (Int(position.label) ?? -1) >= 10 }, object: position)
        XCTAssertEqual(XCTWaiter.wait(for: [advanced], timeout: 8), .completed)
        let checkpoint = Int(position.label) ?? 0
        openPlayerMenu("Playback options"); choosePlayerAction("Source & quality")
        XCTAssertTrue(app.buttons["detail.source.0"].waitForExistence(timeout: 10), app.debugDescription)
        focusAndSelectButton("detail.source.0")
        let retained = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in (Int(position.label) ?? -1) >= checkpoint - 2 }, object: position)
        XCTAssertEqual(XCTWaiter.wait(for: [retained], timeout: 8), .completed, "Source changes must retain current playback time")
        openPlayerMenu("Playback options"); choosePlayerAction("Next episode")
        openPlayerMenu("Playback options")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Episode 2 · The crossing'")).firstMatch.waitForExistence(timeout: 10), app.debugDescription)
    }

    func testBrokenLinkIsReplacedByTheNextOneWithoutTheViewer() throws {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback", "--broken-first-link"]
        app.launch()
        focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("home.featured"); focusAndSelectButton("detail.episode.0")
        focusAndSelectButton("detail.source.0")
        let position = app.staticTexts["player.position"]
        let playing = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in position.exists && (Int(position.label) ?? 0) >= 2 }, object: position)
        XCTAssertEqual(XCTWaiter.wait(for: [playing], timeout: 25), .completed, "The second link must start by itself: \(app.debugDescription)")
        XCTAssertFalse(app.alerts["Playback unavailable"].exists)
        XCUIRemote.shared.press(.playPause)
        sleep(1)
        let held = position.label
        sleep(3)
        XCTAssertEqual(position.label, held, "The remote must control the new link's player")
    }
    func testLinkThatIsDeadAtTheSavedPlaceIsReplacedAtThatPlace() throws {
        continueAfterFailure = false
        for kind in ["refused", "silent"] {
            app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback", "--resume-pages", "--\(kind)-at-saved-place"]
            app.launch()
            focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("home.resume.fixture|https://fixture.invalid/title/1|3")
            focusAndSelectButton("detail.episode.2"); focusAndSelectButton("detail.source.0")
            let position = app.staticTexts["player.position"], hint = app.staticTexts["player.hint"]
            let switched = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in hint.exists && hint.label.contains("Now trying: 720p") }, object: hint)
            XCTAssertEqual(XCTWaiter.wait(for: [switched], timeout: 60), .completed, "\(kind): the next link must be tried: \(app.debugDescription)")
            let playing = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in position.exists && (Int(position.label) ?? 0) >= 27 }, object: position)
            XCTAssertEqual(XCTWaiter.wait(for: [playing], timeout: 15), .completed, "\(kind): it must go on from 25 s, not from the start: \(position.label)")
        }
    }
    func testJumpToAPartThatNeverLoadsMovesToTheNextLink() throws {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback", "--silent-at-saved-place"]
        app.launch()
        focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("home.featured"); focusAndSelectButton("detail.episode.0")
        focusAndSelectButton("detail.source.0")
        openPlayerMenu("External subtitles"); choosePlayerAction("English")
        for _ in 0..<2 { openPlayerMenu("Playback options"); choosePlayerAction("Forward 10 seconds") }
        let position = app.staticTexts["player.position"], hint = app.staticTexts["player.hint"]
        let switched = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in hint.exists && hint.label.contains("Now trying: 720p") }, object: hint)
        XCTAssertEqual(XCTWaiter.wait(for: [switched], timeout: 50), .completed, "AVPlayer sends no stall notification here: \(app.debugDescription)")
        let playing = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in position.exists && (Int(position.label) ?? 0) >= 18 }, object: position)
        XCTAssertEqual(XCTWaiter.wait(for: [playing], timeout: 15), .completed, "It must go on from the place the viewer chose: \(position.label)")
        XCTAssertTrue(app.staticTexts["player.sidecar.text"].waitForExistence(timeout: 6), "The subtitles must stay on: \(app.debugDescription)")
    }
    func testWhenEveryLinkIsBrokenTheViewerCanStillChoose() throws {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback", "--every-link-broken"]
        app.launch()
        focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("home.featured"); focusAndSelectButton("detail.episode.0")
        focusAndSelectButton("detail.source.0")
        XCTAssertTrue(app.alerts["Playback unavailable"].waitForExistence(timeout: 30), app.debugDescription)
        let choice = app.buttons.matching(NSPredicate(format: "label == 'Choose another source' AND hasFocus == true")).firstMatch
        // The alert shows its focus a moment after itself; a press too early goes past the choice.
        for key in [XCUIRemote.Button.down, .up, .up] where !choice.waitForExistence(timeout: 2) { XCUIRemote.shared.press(key) }
        XCTAssertTrue(choice.waitForExistence(timeout: 2), "The remote must reach the choices: \(app.debugDescription)")
        XCUIRemote.shared.press(.select)
        XCTAssertTrue(app.buttons["detail.source.1"].waitForExistence(timeout: 10), app.debugDescription)
    }

    func testPlayingAgainAfterMenuGoesOnFromWhereTheViewerLeft() throws {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback"]
        app.launch()
        focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("home.featured"); focusAndSelectButton("detail.episode.0")
        for _ in 0..<2 { openPlayerMenu("Playback options"); choosePlayerAction("Forward 10 seconds") }
        let position = app.staticTexts["player.position"], episode = app.buttons["detail.episode.0"]
        let advanced = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in (Int(position.label) ?? 0) >= 22 }, object: position)
        XCTAssertEqual(XCTWaiter.wait(for: [advanced], timeout: 12), .completed)
        for _ in 0..<3 where !episode.isHittable { XCUIRemote.shared.press(.menu); sleep(2) }
        focusAndSelectButton("detail.episode.0")
        let resumed = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in position.exists && (Int(position.label) ?? 0) >= 20 }, object: position)
        XCTAssertEqual(XCTWaiter.wait(for: [resumed], timeout: 10), .completed, "It must not start from the beginning: \(position.exists ? position.label : "-")")
    }

    private func openFilm() {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback", "--film-fixture"]
        app.launch()
        focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("media.fixture|https://fixture.invalid/title/2")
        XCTAssertTrue(app.buttons["detail.episode.0"].waitForExistence(timeout: 10), app.debugDescription)
    }
    /// Opened from a shelf, which says nothing about where it was left.
    func testFilmFromAShelfGoesOnAndStartsOverOnceFinished() throws {
        openFilm()
        picture("Film left at 25 seconds")
        XCTAssertEqual(app.buttons["detail.episode.0"].label, "Resume film")
        focusAndSelectButton("detail.episode.0")
        waitForPosition(25...45, timeout: 15, "It must go on from the saved place")
        let page = app.buttons["detail.episode.0"]
        let left = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in page.exists && page.isHittable }, object: page)
        XCTAssertEqual(XCTWaiter.wait(for: [left], timeout: 60), .completed, "The end of a film must lead back to its page: \(app.debugDescription)")
        XCTAssertEqual(page.label, "Play film", "A finished film starts over")
        XCTAssertFalse(app.buttons["detail.restart"].exists)
    }
    func testFilmCanBePlayedFromTheBeginning() throws {
        openFilm()
        focusAndSelectButton("detail.restart")
        waitForPosition(1...12, timeout: 15, "It must start from the beginning")
        openPlayerMenu("Playback options"); choosePlayerAction("Forward 10 seconds")
        waitForPosition(12...40, timeout: 10, "Forward")
        openPlayerMenu("Playback options"); choosePlayerAction("Play from the beginning")
        waitForPosition(0...8, timeout: 10, "The player offers it too")
    }
    func testVoiceIsChosenAndRemembered() throws {
        openFirstEpisode("--two-voices")
        XCTAssertTrue(app.buttons["detail.source.3"].waitForExistence(timeout: 10), app.debugDescription)
        picture("Voices in the source list")
        XCTAssertTrue(app.buttons["detail.source.0"].label.hasPrefix("Subtitled · 1080p"), app.buttons["detail.source.0"].label)
        XCTAssertTrue(app.buttons["detail.source.3"].label.hasPrefix("Dubbed · 720p"), app.buttons["detail.source.3"].label)
        focusAndSelectButton("detail.source.3")
        waitForPosition(1...20, timeout: 15, "The dubbed link plays")
        openPlayerMenu("Playback options"); choosePlayerAction("Source & quality")
        XCTAssertTrue(app.buttons["detail.source.0"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertTrue(app.buttons["detail.source.0"].label.hasPrefix("Dubbed · 720p"), app.buttons["detail.source.0"].label)
    }

    private func openFirstEpisode(_ arguments: String...) {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback"] + arguments
        app.launch()
        focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("home.featured"); focusAndSelectButton("detail.episode.0")
    }
    private func waitForPosition(_ range: ClosedRange<Int>, timeout: TimeInterval, _ message: String) {
        let position = app.staticTexts["player.position"]
        let there = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in position.exists && range.contains(Int(position.label) ?? -1) }, object: position)
        XCTAssertEqual(XCTWaiter.wait(for: [there], timeout: timeout), .completed, "\(message): \(position.exists ? position.label : "-") \(app.debugDescription)")
    }
    /// Leaves the last seconds of the one-minute clip to the test.
    private func forward(past place: Int) {
        let position = app.staticTexts["player.position"]
        XCTAssertTrue(position.waitForExistence(timeout: 12), app.debugDescription)
        for _ in 0..<6 where (Int(position.label) ?? 0) < place { openPlayerMenu("Playback options"); choosePlayerAction("Forward 10 seconds"); sleep(1) }
    }
    /// AVKit keeps its buttons over the video out of the test's tree, so these tests press them and
    /// check what happened. They take the remote once the timeline is gone.
    private func waitForControlsToHide() {
        // tvOS 26 keeps the hidden timeline in the tree, with its clock stopped.
        let timeline = app.otherElements["Media Controls"], clock = app.otherElements["AXElapsedTime"]
        let end = Date().addingTimeInterval(10)
        var shown = "", since = Date()
        while timeline.exists {
            let now = clock.exists ? clock.label : ""
            if now != shown { shown = now; since = Date() } else if Date().timeIntervalSince(since) > 2.2 { break }
            guard Date() < end else { return XCTFail("The controls stay on the picture: \(app.debugDescription)") }
            usleep(200_000)
        }
        usleep(400_000)
    }
    private func waitForFocus(_ id: String, timeout: TimeInterval, _ message: String) {
        let focused = app.buttons.matching(NSPredicate(format: "identifier == %@ AND hasFocus == true", id)).firstMatch
        XCTAssertTrue(focused.waitForExistence(timeout: timeout), "\(message): \(app.debugDescription)")
    }
    private func picture(_ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = name; shot.lifetime = .keepAlways; add(shot)
    }

    func testIntroIsSkippedAndTheCreditsLeadToTheNextEpisode() throws {
        openFirstEpisode("--skip-times")
        waitForPosition(1...10, timeout: 12, "The opening has begun")
        waitForControlsToHide()
        picture("Skip intro")
        XCUIRemote.shared.press(.select)
        waitForPosition(29...44, timeout: 6, "One press goes to the end of the opening")
        let countdown = app.staticTexts["player.next"]
        XCTAssertTrue(countdown.waitForExistence(timeout: 24), app.debugDescription)
        XCTAssertTrue(countdown.label.hasPrefix("Next episode in"), countdown.label)
        picture("Next episode countdown")
        waitForPosition(0...8, timeout: 20, "The next episode must start by itself")
        XCTAssertTrue(app.otherElements["player.surface"].exists)
        for _ in 0..<4 where !app.buttons["detail.episode.1"].isHittable { XCUIRemote.shared.press(.menu); sleep(2) }
        waitForFocus("detail.episode.1", timeout: 6, "The page must stand on the episode that was playing")
    }
    func testCancelledCountdownLeavesTheEpisodeAloneAndGoesBackToIt() throws {
        openFirstEpisode()
        forward(past: 38)
        let countdown = app.staticTexts["player.next"]
        XCTAssertTrue(countdown.waitForExistence(timeout: 12), app.debugDescription)
        waitForControlsToHide()
        XCUIRemote.shared.press(.right)
        picture("Cancel the countdown")
        XCUIRemote.shared.press(.select)
        XCTAssertTrue(countdown.waitForNonExistence(timeout: 3), app.debugDescription)
        // After the player closes by itself the simulator at times names no focused element at all,
        // so the remote answers instead: Select has to open this episode again.
        XCTAssertTrue(app.otherElements["player.surface"].waitForNonExistence(timeout: 20), "The end closes the player: \(app.debugDescription)")
        sleep(1)
        XCUIRemote.shared.press(.select)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'The Glass Horizon · Episode 1'")).firstMatch.waitForExistence(timeout: 12), "The page must stand on the episode that was playing: \(app.debugDescription)")
    }
    func testMenuTakesTheCountdownAwayBeforeThePlayer() throws {
        openFirstEpisode()
        forward(past: 38)
        let countdown = app.staticTexts["player.next"]
        XCTAssertTrue(countdown.waitForExistence(timeout: 12), app.debugDescription)
        // The first presses may go to the menu that is still closing and to the controls. One of
        // them has to reach the countdown, and none may close the player.
        for _ in 0..<3 where countdown.exists {
            XCUIRemote.shared.press(.menu)
            _ = countdown.waitForNonExistence(timeout: 1)
        }
        XCTAssertFalse(countdown.exists, app.debugDescription)
        let position = app.staticTexts["player.position"]
        XCTAssertTrue(position.exists, "Taking the countdown away must not close the player")
        XCTAssertFalse(app.staticTexts["Loading the next episode…"].exists, "The countdown ran out")
        XCTAssertGreaterThan(Int(position.label) ?? 0, 38, "The next episode must not start")
    }

    func testSearchedSubtitlesPlayAndComeBackOnTheNextEpisode() throws {
        openFirstEpisode("--subtitle-search")
        openPlayerMenu("External subtitles"); choosePlayerAction("Search for subtitles…")
        waitForFocus("subtitles.result.en.1", timeout: 10, "The best file must be one press away")
        XCTAssertTrue(app.buttons["subtitles.result.ru.1"].exists)
        picture("Subtitle search")
        XCUIRemote.shared.press(.select)
        let caption = app.staticTexts["player.sidecar.text"]
        let shown = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in caption.exists && caption.label == "Local server subtitle" }, object: caption)
        XCTAssertEqual(XCTWaiter.wait(for: [shown], timeout: 10), .completed, app.debugDescription)
        openPlayerMenu("Playback options"); choosePlayerAction("Next episode")
        let next = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'S2E2 · Chapter 2'")).matching(NSPredicate(format: "identifier != 'detail.episode.1'")).firstMatch
        XCTAssertTrue(next.waitForExistence(timeout: 10), app.debugDescription)
        let again = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in caption.exists && caption.label == "Local server subtitle" }, object: caption)
        XCTAssertEqual(XCTWaiter.wait(for: [again], timeout: 15), .completed, "The next episode must look for the same language: \(app.debugDescription)")
    }
    func testSubtitlesAreTranslatedWhenNobodySharedTheLanguage() throws {
        openFirstEpisode("--subtitle-search")
        openPlayerMenu("External subtitles"); choosePlayerAction("Search for subtitles…")
        waitForFocus("subtitles.result.en.1", timeout: 10, "Results first")
        let language = app.buttons["subtitles.language"]
        for _ in 0..<8 where !language.hasFocus {
            XCUIRemote.shared.press(app.textFields["subtitles.title"].hasFocus ? .right : app.buttons["subtitles.search"].hasFocus ? .left : .up)
        }
        XCUIRemote.shared.press(.select)
        let uzbek = app.cells.containing(NSPredicate(format: "label == 'Uzbek'")).firstMatch
        XCTAssertTrue(uzbek.waitForExistence(timeout: 5), app.debugDescription)
        for _ in 0..<4 where !uzbek.hasFocus { XCUIRemote.shared.press(.down) }
        XCUIRemote.shared.press(.select)
        waitForFocus("subtitles.translate", timeout: 12, "Without an Uzbek file the translation comes first")
        XCTAssertTrue(app.buttons["subtitles.translate"].label.contains("3 left today"), app.buttons["subtitles.translate"].label)
        picture("Subtitle translation")
        XCUIRemote.shared.press(.select)
        let caption = app.staticTexts["player.sidecar.text"]
        let shown = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in caption.exists && caption.label == "Oʻzbekcha tarjima" }, object: caption)
        XCTAssertEqual(XCTWaiter.wait(for: [shown], timeout: 12), .completed, app.debugDescription)
    }

    func testNextEpisodeThatFailsLeadsBackToThisOne() throws {
        openFirstEpisode("--next-episode-down")
        waitForPosition(1...20, timeout: 12, "The episode plays")
        openPlayerMenu("Playback options"); choosePlayerAction("Next episode")
        let alert = app.alerts["The next episode did not open"]
        XCTAssertTrue(alert.waitForExistence(timeout: 12), app.debugDescription)
        picture("Next episode failed")
        let back = alert.buttons["Continue watching"].firstMatch
        XCTAssertTrue(back.exists, app.debugDescription)
        for _ in 0..<4 where !back.hasFocus { XCUIRemote.shared.press(.down) }
        XCUIRemote.shared.press(.select)
        let left = Int(app.staticTexts["player.position"].label) ?? 0
        waitForPosition((left + 2)...59, timeout: 12, "The episode goes on")
        XCTAssertFalse(alert.exists)
    }

    func testNextEpisodeSkipsOverlappingEpisodePage() throws {
        continueAfterFailure = false
        app.launchArguments = ["--browse-ui-fixture", "--native-detail-playback", "--next-page-overlap"]
        app.launch(); focusAndSelectButton("profile.pick.adult"); focusAndSelectButton("home.featured"); focusAndSelectButton("detail.episode.1")
        openPlayerMenu("Playback options"); choosePlayerAction("Next episode")
        openPlayerMenu("Playback options")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Episode 3 · Homeward'")).firstMatch.waitForExistence(timeout: 8), app.debugDescription)
    }

    func testBackgroundReturnWaitsForExplicitRemotePlay() throws {
        try launch(); expect("Playing")
        XCUIRemote.shared.press(.home)
        let background = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in self.app.state != .runningForeground }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [background], timeout: 8), .completed)
        app.activate()
        expect("Paused")
        XCUIRemote.shared.press(.playPause)
        expect("Playing")
    }

}
