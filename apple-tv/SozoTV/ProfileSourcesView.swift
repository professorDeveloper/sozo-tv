import SwiftUI

struct ProfileSourcesView: View {
    @EnvironmentObject private var session: SessionStore
    @StateObject private var request = ProfileRequestState()
    @State private var sources: [Provider] = []
    @State private var selected = ""
    @State private var checking: String?
    @State private var verified = Set<String>()
    @State private var query = ""
    @State private var category = "all"
    @State private var language = "all"
    @State private var selectionTask: Task<Void, Never>?
    private var available: [Provider] { SourceCatalog.available(sources) }
    private var leftOut: [(source: Provider, reason: String)] { SourceCatalog.leftOut(sources) }
    private var visibleSources: [Provider] { SourceCatalog.filtered(sources, query: query, category: category, language: language) }
    private var selectedName: String { sources.first { $0.id == selected }.map(SourceCatalog.title) ?? localized("Choose a source") }
    init() {
        #if DEBUG
        if let seed = ProcessInfo.processInfo.arguments.first(where: { $0.hasPrefix("--source-query=") }) {
            _query = State(initialValue: String(seed.dropFirst("--source-query=".count)))
        }
        #endif
    }
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 26) {
                HStack(spacing: 24) {
                    Image(systemName: "rectangle.stack.fill").font(.system(size: 34))
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Home source · \(session.activeProfile?.name ?? localized("Current profile"))").font(.system(size: 21)).foregroundStyle(.secondary)
                        Text(selectedName).font(.system(size: 34, weight: .semibold)).accessibilityIdentifier("sources.selected")
                    }
                    Spacer()
                    Button { selectionTask?.cancel(); selectionTask = Task { await load() } } label: {
                        SozoActionLabel(title: "Refresh", symbol: "arrow.clockwise")
                    }.buttonStyle(SozoProfileButtonStyle()).disabled(request.busy).accessibilityIdentifier("sources.refresh")
                }.padding(26).sozoContentSurface().focusSection()
                Text("Choose where to browse movies and series. We check the catalog before saving; your other profiles keep their own choices.")
                    .font(.system(size: 23)).foregroundStyle(.secondary)
                SozoGlassGroup {
                    HStack(spacing: 24) {
                        TextField("Search by name, language or content", text: $query).font(.system(size: 25))
                            .accessibilityIdentifier("sources.search").frame(maxWidth: .infinity)
                        filterMenu(title: category == "all" ? localized("All content") : SourceCatalog.categoryName(category), symbol: "square.grid.2x2", id: "sources.category") {
                            Button("All content") { category = "all" }
                            ForEach(Array(Set(available.map(SourceCatalog.category))).sorted(), id: \.self) { value in
                                Button(SourceCatalog.categoryName(value)) { category = value }
                            }
                        }
                        filterMenu(title: language == "all" ? localized("All languages") : SourceCatalog.languageName(language), symbol: "globe", id: "sources.language") {
                            Button("All languages") { language = "all" }
                            ForEach(Array(Set(available.map(SourceCatalog.language))).sorted(), id: \.self) { value in
                                Button(SourceCatalog.languageName(value)) { language = value }
                            }
                        }
                    }
                }.focusSection()
                if request.busy { SozoLoadingState(title: checking == nil ? "Loading sources…" : "Checking source catalog…") }
                if let error = request.error {
                    Text(error).font(.system(size: 24)).foregroundStyle(.red).accessibilityIdentifier("sources.error")
                    Text(checking == nil && sources.isEmpty ? "Refresh to try loading again." : "Your previous Home source is unchanged. Choose another source or try again.")
                        .font(.system(size: 21)).foregroundStyle(.secondary)
                }
                if let notice = request.notice { Label(notice, systemImage: "checkmark.circle").font(.system(size: 23)).foregroundStyle(.green) }
                HStack {
                    Text("\(visibleSources.count) of \(available.count) sources").font(.system(size: 23, weight: .semibold)).accessibilityIdentifier("sources.count")
                    Spacer()
                    if !query.isEmpty || category != "all" || language != "all" {
                        Button { query = ""; category = "all"; language = "all" } label: { SozoActionLabel(title: "Clear filters", symbol: "xmark") }
                            .buttonStyle(SozoProfileButtonStyle()).accessibilityIdentifier("sources.clear")
                    }
                }.focusSection()
                if visibleSources.isEmpty && !request.busy && request.error == nil {
                    SozoEmptyState(title: available.isEmpty ? "No Apple TV sources available" : "No matching sources", message: available.isEmpty ? localized("Refresh the catalog to try again.") : localized("Clear your filters or search for another name."), symbol: "rectangle.stack")
                }
                SozoGlassGroup {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 610, maximum: 760), spacing: 28)], alignment: .leading, spacing: 28) {
                        ForEach(visibleSources) { source in
                            Button { choose(source) } label: { sourceCard(source) }
                                .buttonStyle(SozoProfileButtonStyle()).disabled(request.busy)
                                .accessibilityIdentifier("sources.\(source.id)")
                                .accessibilityAddTraits(selected == source.id ? [.isSelected] : [])
                        }
                    }
                }.focusSection()
                VStack(alignment: .leading, spacing: 12) {
                    Label("About availability", systemImage: "info.circle").font(.system(size: 24, weight: .semibold))
                    Text("A checked catalog does not guarantee every video. Titles, quality and availability depend on the source. Apple TV plays compatible direct HLS and video streams; embedded web pages are not videos.").font(.system(size: 21)).foregroundStyle(.secondary)
                    if SourceRouting.current.deviceResolvers {
                        Text("Some sources refuse Sozo's server. For those, this app downloads the source's script from Sozo and runs it on this Apple TV, so the source sees your own internet address.").font(.system(size: 21)).foregroundStyle(.secondary)
                    }
                }.padding(26).sozoContentSurface()
                if !leftOut.isEmpty {
                    VStack(alignment: .leading, spacing: 2) {
                        Label("Not available on Apple TV (\(leftOut.count))", systemImage: "tv.slash").font(.system(size: 24, weight: .semibold)).padding(.bottom, 10)
                        ForEach(leftOut, id: \.source.id) { entry in
                            LeftOutSource(title: SourceCatalog.title(entry.source), reason: entry.reason)
                                .accessibilityIdentifier("sources.leftOut.\(entry.source.id)")
                        }
                    }.padding(26).frame(maxWidth: .infinity, alignment: .leading).sozoContentSurface().focusSection()
                }
            }.frame(maxWidth: 1540).padding(.horizontal, 70).padding(.vertical, 30).frame(maxWidth: .infinity)
        }.scrollClipDisabled().scrollIndicators(.hidden).background { SozoBackdrop() }.navigationTitle("Sources")
            .task(id: session.profileScopeIdentity) { await load() }
            .onDisappear { selectionTask?.cancel(); request.cancel() }
    }
    private func filterMenu<Content: View>(title: String, symbol: String, id: String, @ViewBuilder content: () -> Content) -> some View {
        Menu(content: content) { SozoActionLabel(verbatim: title, symbol: symbol) }
            .buttonStyle(SozoProfileButtonStyle()).accessibilityLabel(Text(verbatim: title)).accessibilityIdentifier(id)
    }
    private func sourceCard(_ source: Provider) -> some View {
        HStack(alignment: .top, spacing: 22) {
            Text(String(SourceCatalog.title(source).prefix(1)).uppercased()).font(.system(size: 32, weight: .bold))
                .frame(width: 64, height: 64).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 16)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 13) {
                HStack {
                    Text(SourceCatalog.title(source)).font(.system(size: 28, weight: .semibold)).lineLimit(1)
                    Spacer()
                    if selected == source.id { Image(systemName: "checkmark.circle.fill").foregroundStyle(.white).accessibilityLabel("Selected") }
                }
                Text(verbatim: "\(SourceCatalog.categoryName(SourceCatalog.category(source))) · \(SourceCatalog.languageName(SourceCatalog.language(source)))")
                    .font(.system(size: 20)).foregroundStyle(.secondary).lineLimit(2)
                Text(checking == source.id ? "Checking…" : verified.contains(source.id) ? "Catalog checked · Select to check again" : selected == source.id ? "Current Home source · Select to check" : "Select to check and use on Home")
                    .font(.system(size: 20)).foregroundStyle(.secondary).lineLimit(2)
            }
        }.padding(24).frame(maxWidth: .infinity, minHeight: 160, alignment: .topLeading)
    }
    private func load() async {
        checking = nil; request.notice = nil; verified = []
        let scope = session.profileScopeIdentity
        await request.run {
            try await SourceDirectory.shared.load(for: scope, from: session)
        } apply: { values in
            guard scope == session.profileScopeIdentity else { return }
            sources = values
            selected = SourceCatalog.selectedID(values, preferred: HouseholdProfileSettings(scope: scope).selectedProvider) ?? ""
        }
    }
    private func choose(_ source: Provider) {
        guard !request.busy, SourceRouting.current.isAvailable(source) else { return }
        let scope = session.profileScopeIdentity
        checking = source.id; request.notice = nil
        selectionTask?.cancel()
        selectionTask = Task {
            await request.run {
                try await SourceContent(source: source, server: session).home()
            } apply: { _ in
                guard scope == session.profileScopeIdentity else { return }
                HouseholdProfileSettings(scope: scope).selectedProvider = source.id
                selected = source.id; verified.insert(source.id)
                request.notice = localized("Home source updated")
            }
            checking = nil
        }
    }
}

/// Focusable although it does nothing: the remote scrolls only as far as focus can go, and a
/// build without source scripts lists more sources here than fit on the screen.
private struct LeftOutSource: View {
    let title: String
    let reason: String
    @FocusState private var focused: Bool
    var body: some View {
        (Text(verbatim: title).foregroundStyle(.primary) + Text(verbatim: " · " + reason)).font(.system(size: 21)).foregroundStyle(.secondary)
            .padding(.horizontal, 14).padding(.vertical, 7).frame(maxWidth: .infinity, alignment: .leading)
            .background(.white.opacity(focused ? 0.16 : 0), in: RoundedRectangle(cornerRadius: 12))
            .focusable().focused($focused)
    }
}
