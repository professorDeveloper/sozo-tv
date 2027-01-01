import SwiftUI

struct TVSettingsView: View {
    @FocusState private var appearanceFocus: String?
    @AppStorage("sozo.tv.glassEnabled") private var glassEnabled = true
    @AppStorage("sozo.tv.ambientColor") private var ambientColor = true
    @AppStorage(AppLanguage.key) private var language = ""
    @EnvironmentObject private var session: SessionStore
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private var supportsGlass: Bool {
        if #available(tvOS 26.0, *) { return true }
        return false
    }
    var body: some View {
        ZStack {
            SozoBackdrop()
            Form {
                Section("Appearance — this Apple TV") {
                    Toggle("Liquid Glass", isOn: $glassEnabled)
                        .disabled(!supportsGlass || reduceTransparency)
                        .focused($appearanceFocus, equals: "glass")
                        .foregroundStyle(appearanceFocus == "glass" ? Color.black : Color.white)
                        .accessibilityIdentifier("settings.liquidGlass")
                    Toggle("Ambient color", isOn: $ambientColor)
                        .disabled(reduceTransparency)
                        .focused($appearanceFocus, equals: "ambient")
                        .foregroundStyle(appearanceFocus == "ambient" ? Color.black : Color.white)
                        .accessibilityIdentifier("settings.ambientColor")
                    if #unavailable(tvOS 26.0) { Text("Liquid Glass requires tvOS 26. This Apple TV uses solid surfaces.").foregroundStyle(.secondary).font(.system(size: 22)) }
                    if reduceTransparency { Text("Reduce Transparency is enabled in Apple TV Accessibility settings. Surfaces stay solid.").foregroundStyle(.secondary).font(.system(size: 22)) }
                    if reduceMotion { Text("Reduce Motion is enabled. Focus remains visible without scaling.").foregroundStyle(.secondary).font(.system(size: 22)) }
                }
                Section("Language — this Apple TV") {
                    Picker("App language", selection: Binding(get: { language }, set: { AppLanguage.choose($0.isEmpty ? nil : $0) })) {
                        Text("Same as Apple TV").tag("")
                        ForEach(AppLanguage.all, id: \.code) { Text(verbatim: $0.name).tag($0.code) }
                    }.focused($appearanceFocus, equals: "language")
                        .foregroundStyle(appearanceFocus == "language" ? Color.black : Color.white)
                        .accessibilityIdentifier("settings.language")
                    Text("The app goes back to Home in the new language. The player’s own buttons follow the next time the app starts.").foregroundStyle(.secondary).font(.system(size: 22))
                }
                ScopedPlaybackSettings(scope: session.profileScopeIdentity)
                    .id(session.profileScopeIdentity)
            }.padding(.horizontal, 40)
        }.navigationTitle("Appearance & playback")
    }
}

private struct ScopedPlaybackSettings: View {
    @FocusState private var playbackFocus: String?
    @AppStorage private var maximumHeight: Int
    @AppStorage private var dataSaver: Bool
    @AppStorage private var autoPlay: Bool
    @AppStorage private var autoNext: Bool
    @AppStorage private var captionSize: String
    init(scope: String) {
        let settings = HouseholdProfileSettings(scope: scope)
        _maximumHeight = AppStorage(wrappedValue: 0, settings.key("maximumHeight"))
        _dataSaver = AppStorage(wrappedValue: false, settings.key("dataSaver"))
        _autoPlay = AppStorage(wrappedValue: true, settings.key("autoPlay"))
        _autoNext = AppStorage(wrappedValue: true, settings.key("autoNext"))
        _captionSize = AppStorage(wrappedValue: "", settings.key("captionSize"))
    }
    var body: some View {
        Section("Playback — current profile") {
            Picker("Maximum quality", selection: $maximumHeight) {
                Text("Auto").tag(0)
                ForEach([2160, 1080, 720, 480], id: \.self) { Text(verbatim: "\($0)p").tag($0) }
            }.focused($playbackFocus, equals: "quality")
                .foregroundStyle(playbackFocus == "quality" ? Color.black : Color.white)
                .accessibilityIdentifier("settings.maximumQuality")
            Text("Saved automatically for this profile. Applies when opening a video. Adaptive sources choose an available quality within your limit; a low-resolution source cannot be upgraded.").font(.system(size: 22)).foregroundStyle(.secondary)
            Toggle("Data saver", isOn: $dataSaver)
                .focused($playbackFocus, equals: "saver")
                .foregroundStyle(playbackFocus == "saver" ? Color.black : Color.white)
                .accessibilityIdentifier("settings.dataSaver")
            if dataSaver { Text("Requests a lower bitrate to use less data. Available source tracks determine the result.").font(.system(size: 22)).foregroundStyle(.secondary) }
            Toggle("Start playback automatically", isOn: $autoPlay)
                .focused($playbackFocus, equals: "autoplay")
                .foregroundStyle(playbackFocus == "autoplay" ? Color.black : Color.white)
                .accessibilityIdentifier("settings.autoPlay")
            Toggle("Play the next episode automatically", isOn: $autoNext)
                .focused($playbackFocus, equals: "autonext")
                .foregroundStyle(playbackFocus == "autonext" ? Color.black : Color.white)
                .accessibilityIdentifier("settings.autoNext")
            Text("A countdown shows in the last seconds of an episode, or when the credits start. Cancel stops it.").font(.system(size: 22)).foregroundStyle(.secondary)
            Picker("Subtitle size", selection: $captionSize) {
                Text("Same as Apple TV").tag(CaptionSize.system.rawValue)
                Text("Small").tag(CaptionSize.small.rawValue)
                Text("Medium").tag(CaptionSize.medium.rawValue)
                Text("Large").tag(CaptionSize.large.rawValue)
                Text("Very large").tag(CaptionSize.huge.rawValue)
            }.focused($playbackFocus, equals: "captions")
                .foregroundStyle(playbackFocus == "captions" ? Color.black : Color.white)
                .accessibilityIdentifier("settings.subtitleSize")
            Text("For external subtitles. Their font and colors follow the caption style in the Apple TV’s Accessibility settings.").font(.system(size: 22)).foregroundStyle(.secondary)
        }
    }
}
