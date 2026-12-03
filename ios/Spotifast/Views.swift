import SafariServices
import SwiftUI
import UniformTypeIdentifiers

let redirectURI = "http://127.0.0.1:8989/login"

extension URL: @retroactive Identifiable {
    public var id: String { absoluteString }
}

// ----- Root -----

struct RootView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let p = makePalette(app.appearance, accent: app.accent, systemDark: scheme == .dark, cover: app.cover, custom: app.customPalette)
        ZStack {
            p.background.ignoresSafeArea()
            if app.status.webSignedIn {
                // Adding songs to playlists, from any song menu (PlaylistViews.swift).
                MainView().modifier(AddToPlaylistPresenter(inPlayer: false))
            } else {
                SetupView()
            }
            if let busy = app.busy, app.loginURL == nil {
                BusyOverlay(message: busy)
            }
            if let notice = app.notice {
                VStack {
                    Spacer()
                    Text(notice)
                        .padding(.horizontal, 16).padding(.vertical, 10)
                        .background(p.raised, in: Capsule())
                        .padding(.bottom, 120)
                }
                .transition(.opacity)
                .allowsHitTesting(false)
            }
            UndoBar()
        }
        .environment(\.palette, p)
        .fontDesign(p.design)
        .tint(p.accent)
        .foregroundStyle(p.text)
        .preferredColorScheme(app.appearance == .system ? nil : (p.dark ? .dark : .light))
        .sheet(item: $app.loginURL, onDismiss: { app.cancelLogin() }) { url in
            SafariView(url: url).ignoresSafeArea()
        }
        .fullScreenCover(isPresented: $app.showNowPlaying) {
            NowPlayingView()
                .modifier(AddToPlaylistPresenter(inPlayer: true))
                .environmentObject(app)
                .environment(\.palette, p)
                .fontDesign(p.design)
                .tint(p.accent)
                .foregroundStyle(p.text)
                .preferredColorScheme(app.appearance == .system ? nil : (p.dark ? .dark : .light))
        }
        .alert("Spotifast", isPresented: Binding(get: { app.error != nil }, set: { if !$0 { app.error = nil } })) {
            Button("OK", role: .cancel) { app.error = nil }
        } message: {
            Text(app.error ?? "")
        }
        .modifier(ExportPresenter(app: app))
    }
}

struct SafariView: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> SFSafariViewController { SFSafariViewController(url: url) }
    func updateUIViewController(_ controller: SFSafariViewController, context: Context) {}
}

struct BusyOverlay: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    let message: String

    var body: some View {
        ZStack {
            p.background.opacity(0.85).ignoresSafeArea()
            VStack(spacing: 16) {
                ProgressView().controlSize(.large)
                Text(message)
                Button("Cancel") { app.cancelBusy() }
            }
        }
    }
}

// ----- Sign-in -----

struct SetupView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @State private var clientId = ""

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Circle().fill(p.accent).frame(width: 64, height: 64)
                    .overlay(Image(systemName: "play.fill").font(.title).foregroundStyle(p.onAccent))
                    .padding(.top, 24)
                Text("Spotifast").font(.largeTitle.bold())
                Text("Spotify, light and fast. Playback needs Spotify Premium.").foregroundStyle(p.muted)
                VStack(alignment: .leading, spacing: 8) {
                    Text("1. Register Spotifast with Spotify").fontWeight(.semibold)
                    Text("In the Spotify developer dashboard (developer.spotify.com/dashboard), choose Create app, tick Web API, and add this redirect URI:")
                        .foregroundStyle(p.muted)
                    HStack {
                        Text(redirectURI).foregroundStyle(p.accent).textSelection(.enabled)
                        Spacer()
                        Button("Copy") { UIPasteboard.general.string = redirectURI }
                    }
                    Text("Already use Spotifast elsewhere? The same Client ID works here.")
                        .font(.footnote).foregroundStyle(p.muted)
                }
                .padding()
                .background(p.surface, in: RoundedRectangle(cornerRadius: 12))
                Text("2. Paste the Client ID").fontWeight(.semibold)
                TextField("Client ID", text: $clientId)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(12)
                    .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                    .submitLabel(.go)
                    .onSubmit { if clientId.count == 32 { app.signIn(clientId: clientId) } }
                Button {
                    app.signIn(clientId: clientId)
                } label: {
                    Text("Sign in with Spotify").frame(maxWidth: .infinity).padding(.vertical, 6)
                }
                .buttonStyle(.borderedProminent)
                .foregroundStyle(p.onAccent)
                .disabled(clientId.trimmingCharacters(in: .whitespaces).count != 32)
            }
            .padding(24)
        }
        .onAppear { clientId = app.status.clientId ?? clientId }
    }
}

// ----- Main -----

struct MainView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p

    var body: some View {
        VStack(spacing: 0) {
            NavigationStack(path: $app.stack) {
                Group {
                    switch app.tab {
                    case .home: HomeView()
                    case .library: LibraryView()
                    case .search: SearchView()
                    case .stats: StatsView()
                    }
                }
                .navigationDestination(for: MusicList.self) { c in
                    if c.uri == profilePageUri {
                        ProfileView()
                    } else if c.kind == .artist {
                        ArtistView(artist: c)
                    } else if c.kind == .folder {
                        FolderView(collection: c)
                    } else {
                        CollectionView(collection: c)
                    }
                }
            }
            MiniPlayer()
            HStack {
                tabButton(.home, "Home", "house")
                tabButton(.library, "Library", "music.note.list")
                tabButton(.search, "Search", "magnifyingglass")
                tabButton(.stats, "Stats", "chart.bar")
            }
            .padding(.top, 6)
            .background(p.surface.ignoresSafeArea(edges: .bottom))
        }
    }

    private func tabButton(_ tab: Tab, _ title: LocalizedStringKey, _ icon: String) -> some View {
        Button {
            app.stack = []
            app.tab = tab
        } label: {
            VStack(spacing: 2) {
                Image(systemName: icon).font(.title3)
                Text(title).font(.caption)
            }
            .frame(maxWidth: .infinity)
            .foregroundStyle(app.tab == tab ? p.accent : p.muted)
        }
    }
}

struct Cover: View {
    @Environment(\.palette) private var p
    let url: String?
    let size: CGFloat
    var round = false
    var liked = false
    /// A drawn cover for Liked Songs and the lists the app makes (LibraryFeatures.swift).
    var art: CoverArt? = nil
    /// For a song with no picture: its album's name, for colours and a letter.
    var seed: String? = nil

    var body: some View {
        ZStack {
            if let drawn = art ?? (liked ? CoverArt.liked : nil), url == nil {
                DrawnCover(art: drawn, size: size)
            } else if let url, let link = URL(string: url) {
                AsyncImage(url: link) { image in
                    image.resizable().scaledToFill()
                } placeholder: {
                    p.surface
                }
            } else if let seed, !seed.trimmingCharacters(in: .whitespaces).isEmpty {
                LetterCover(seed: seed, size: size)
            } else {
                p.surface
                Image(systemName: "music.note").foregroundStyle(p.muted)
            }
        }
        .frame(width: size, height: size)
        .clipShape(round ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: 6)))
    }
}

struct CollectionRow: View {
    @Environment(\.palette) private var p
    let collection: MusicList
    /// While rows are being chosen: whether this one is.
    var selected: Bool? = nil

    var body: some View {
        HStack(spacing: 12) {
            Cover(url: collection.imageUrl, size: 56, round: collection.kind == .artist, art: collection.coverArt)
            VStack(alignment: .leading, spacing: 2) {
                Text(collection.name).lineLimit(1)
                Text(collection.subtitle).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
            }
            Spacer()
            if let selected {
                Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                    .font(.title3)
                    .foregroundStyle(selected ? p.accent : p.muted)
            }
        }
        .contentShape(Rectangle())
    }
}

struct SongRow: View {
    @Environment(\.palette) private var p
    let song: Song
    let current: Bool
    let onTap: () -> Void
    let onQueue: () -> Void
    /// The list the row is in, for what only it offers (removing the song from it).
    var collection: MusicList? = nil

    var body: some View {
        HStack(spacing: 12) {
            Cover(url: song.imageUrl, size: 48, seed: song.album.isEmpty ? song.name : song.album)
            VStack(alignment: .leading, spacing: 2) {
                Text(song.name).lineLimit(1)
                    .foregroundStyle(current ? p.accent : (song.playable ? p.text : p.muted))
                Text(song.artists).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
            }
            Spacer()
            Menu {
                SongMenuItems(song: song, collection: collection, onQueue: onQueue)
            } label: {
                Image(systemName: "ellipsis").foregroundStyle(p.muted).padding(8)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { if song.playable { onTap() } }
        .contextMenu { SongMenuItems(song: song, collection: collection, onQueue: onQueue) }
    }
}

private struct Chip: View {
    @Environment(\.palette) private var p
    let title: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title).font(.subheadline)
                .padding(.horizontal, 14).padding(.vertical, 7)
                .background(selected ? p.raised : Color.clear, in: Capsule())
                .overlay(Capsule().stroke(p.track, lineWidth: selected ? 0 : 1))
                .foregroundStyle(p.text)
        }
    }
}

private struct FilterField: View {
    @Environment(\.palette) private var p
    let hint: LocalizedStringKey
    @Binding var text: String

    var body: some View {
        HStack {
            Image(systemName: "magnifyingglass").foregroundStyle(p.muted)
            TextField(hint, text: $text).autocorrectionDisabled()
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(p.muted) }
            }
        }
        .padding(10)
        .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
    }
}

// ----- Library -----

struct LibraryView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @State private var filtering = false
    @State private var themes = false
    @State private var extra: LibraryExtra?
    @State private var creating = false
    @State private var importing = false
    @State private var showBlocked = false
    @State private var filing: FolderFiling?
    @State private var selecting = false
    @State private var selected: Set<String> = []
    @State private var removing: [MusicList] = []

    var body: some View {
        let shown = app.library
        let rows = app.folderRows + shown
        let text = app.libraryText.trimmingCharacters(in: .whitespaces).lowercased()
        let showLiked = (app.libraryShow == .all || app.libraryShow == .playlists) &&
            (text.isEmpty || app.liked.name.lowercased().contains(text))
        let showSpecial = showLiked && app.showSpecial && text.isEmpty && !selecting
        List {
            Section {
                if filtering {
                    FilterField(hint: "Filter playlists and albums", text: $app.libraryText)
                }
                filters
                if app.privateListening {
                    Text("Private listening: nothing played goes to your history").font(.footnote).foregroundStyle(p.accent)
                }
                Menu {
                    Picker("Sort", selection: $app.librarySort) {
                        ForEach(LibrarySort.allCases) { Text($0.label).tag($0) }
                    }
                } label: {
                    Label(app.librarySort.label, systemImage: "arrow.up.arrow.down").font(.subheadline)
                }
                if app.libraryLoading { ProgressView().frame(maxWidth: .infinity) }
                if !app.status.playbackSignedIn {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Play music on this phone").fontWeight(.semibold)
                        Text("Approve playback once in the browser. This phone then shows up in Spotify Connect as Spotifast.")
                            .foregroundStyle(p.muted)
                        Button("Set up playback here") { app.setUpPlayback() }
                            .buttonStyle(.borderedProminent)
                            .foregroundStyle(p.onAccent)
                    }
                    .padding()
                    .background(p.surface, in: RoundedRectangle(cornerRadius: 12))
                }
                if showLiked && !selecting {
                    CollectionRow(collection: app.liked).onTapGesture { app.open(app.liked) }
                }
                if showSpecial {
                    // The lists the app makes on the phone (LibraryFeatures.swift).
                    ForEach(app.specialLists, id: \.uri) { c in
                        CollectionRow(collection: c).onTapGesture { app.open(c) }
                    }
                }
                ForEach(Array(rows.enumerated()), id: \.offset) { _, c in
                    row(c)
                }
                if rows.isEmpty && !app.libraryLoading {
                    Text("Nothing matches.").foregroundStyle(p.muted)
                }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(p.background)
        .navigationTitle(selecting ? String(localized: "\(selected.count) selected") : String(localized: "Your Library"))
        .toolbarBackground(p.background, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                if selecting {
                    Button("Done") { endSelection() }
                } else {
                    Button { app.openProfile() } label: { profilePicture }
                        .accessibilityLabel("Your profile")
                }
            }
            ToolbarItemGroup(placement: .topBarTrailing) {
                if selecting {
                    Button("Select all") { selected = Set(rows.map(\.uri)) }
                    selectionMenu(rows.filter { selected.contains($0.uri) })
                } else {
                    Button { creating = true } label: { Image(systemName: "plus") }
                        .accessibilityLabel("New playlist")
                    Button {
                        filtering.toggle()
                        if !filtering { app.libraryText = "" }
                    } label: { Image(systemName: "magnifyingglass") }
                    mainMenu
                }
            }
        }
        .sheet(isPresented: $themes) { ThemeSheet().environmentObject(app).environment(\.palette, p) }
        .sheet(isPresented: $creating) {
            PlaylistFormSheet(title: String(localized: "New playlist"), confirm: String(localized: "Create")) { name, description, isPublic, _ in
                app.createPlaylist(name: name, description: description, isPublic: isPublic) { app.open($0) }
            }
            .environmentObject(app).environment(\.palette, p)
        }
        .sheet(isPresented: $showBlocked) { BlockedSheet().environmentObject(app).environment(\.palette, p) }
        .sheet(item: $filing) { request in
            FolderPickSheet(uris: request.uris) { endSelection() }
                .environmentObject(app).environment(\.palette, p)
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.m3uPlaylist, .commaSeparatedText, .plainText, .data]) { result in
            if case .success(let url) = result { app.importFile(url) }
        }
        .confirmationDialog(removing.count == 1 ? String(localized: "Remove 1 item from your library?")
                                                : String(localized: "Remove \(removing.count) items from your library?"),
                            isPresented: Binding(get: { !removing.isEmpty }, set: { if !$0 { removing = [] } }),
                            titleVisibility: .visible) {
            let items = removing
            Button("Remove", role: .destructive) {
                app.removeFromLibrary(items)
                removing = []
                endSelection()
            }
            Button("Cancel", role: .cancel) { removing = [] }
        } message: {
            Text("Playlists you made can be brought back with Undo right after.")
        }
        .libraryExtras($extra, app: app, palette: p)
    }

    private func endSelection() {
        selecting = false
        selected = []
    }

    private var profilePicture: some View {
        Group {
            if let url = app.userImage.flatMap({ URL(string: $0) }) {
                AsyncImage(url: url) { image in
                    image.resizable().scaledToFill()
                } placeholder: {
                    Image(systemName: "person.crop.circle")
                }
                .frame(width: 28, height: 28)
                .clipShape(Circle())
            } else {
                Image(systemName: "person.crop.circle")
            }
        }
    }

    /// What to show, and whose, each a select (Android's "library filters as selects").
    private var filters: some View {
        let kinds: [LibraryShow] = app.hideTalk ? [.all, .playlists, .albums] : [.all, .playlists, .albums, .podcasts]
        let kind = kinds.contains(app.libraryShow) ? app.libraryShow : .all
        let owners: [LibraryShow] = [.all, .mine, .bySpotify]
        let owner = owners.contains(app.libraryShow) ? app.libraryShow : .all
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Menu {
                    Picker("Show", selection: Binding(get: { kind }, set: { app.libraryShow = $0 })) {
                        ForEach(kinds) { Text($0.label).tag($0) }
                    }
                } label: {
                    selectLabel(kind.label, active: kind != .all)
                }
                Menu {
                    Picker("Owner", selection: Binding(get: { owner }, set: { app.libraryShow = $0 })) {
                        ForEach(owners) { Text($0 == .all ? String(localized: "Any owner") : $0.label).tag($0) }
                    }
                    Divider()
                    Toggle("Special playlists", isOn: $app.showSpecial)
                } label: {
                    selectLabel(owner == .all ? String(localized: "Any owner") : owner.label, active: owner != .all)
                }
            }
        }
    }

    private func selectLabel(_ title: String, active: Bool) -> some View {
        Label(title, systemImage: "chevron.down").font(.subheadline)
            .labelStyle(TrailingIcon())
            .padding(.horizontal, 14).padding(.vertical, 7)
            .background(active ? p.raised : Color.clear, in: Capsule())
            .overlay(Capsule().stroke(p.track, lineWidth: active ? 0 : 1))
            .foregroundStyle(p.text)
    }

    private var mainMenu: some View {
        Menu {
            Section {
                Button { app.loadLibrary() } label: { Label("Refresh", systemImage: "arrow.clockwise") }
                Button { creating = true } label: { Label("New playlist", systemImage: "plus") }
                Button { filing = FolderFiling(uris: []) } label: { Label("New folder", systemImage: "folder.badge.plus") }
                Button { importing = true } label: { Label("Import playlist (M3U or CSV)", systemImage: "square.and.arrow.down") }
                Button { app.exportLibrary() } label: { Label("Export library (JSON)", systemImage: "square.and.arrow.up") }
            }
            Section {
                Button { app.shuffleTogether() } label: { Label("Shuffle the whole library", systemImage: "shuffle") }
                Button { app.randomAlbum() } label: { Label("Random album", systemImage: "dice") }
                Button { extra = .smart } label: { Label("Smart playlists", systemImage: "wand.and.stars") }
                Button { extra = .releases } label: { Label("New releases", systemImage: "sparkles") }
            }
            Section {
                Toggle("Private listening", isOn: $app.privateListening)
                Toggle("Hide podcasts and audiobooks", isOn: $app.hideTalk)
                Toggle("Skip explicit songs", isOn: $app.skipExplicit)
                Toggle("Only explicit when both exist", isOn: $app.onlyExplicitEdition)
            }
            Section {
                Button { showBlocked = true } label: { Label("Blocked", systemImage: "hand.raised") }
                Button { themes = true } label: { Label("Theme", systemImage: "paintpalette") }
                Button { app.transfer() } label: { Label("Play what's on my other device here", systemImage: "iphone.and.arrow.forward") }
                Button(role: .destructive) { app.signOut() } label: { Label("Sign out", systemImage: "rectangle.portrait.and.arrow.right") }
            }
        } label: { Image(systemName: "ellipsis.circle") }
    }

    private func selectionMenu(_ picked: [MusicList]) -> some View {
        let removable = picked.filter { $0.kind != .folder }
        return Menu {
            Button {
                let lists = app.expandFolders(picked)
                if !lists.isEmpty { app.shuffleTogether(lists) }
                endSelection()
            } label: { Label("Shuffle together", systemImage: "shuffle") }
            if !picked.isEmpty && picked.allSatisfy({ $0.kind == .playlist }) {
                Button { filing = FolderFiling(uris: picked.map(\.uri)) } label: {
                    Label("Move to folder", systemImage: "folder")
                }
            }
            if !removable.isEmpty {
                Button(role: .destructive) { removing = removable } label: {
                    Label("Remove from library", systemImage: "trash")
                }
            }
        } label: { Image(systemName: "ellipsis.circle") }
        .disabled(picked.isEmpty)
    }

    private func row(_ c: MusicList) -> some View {
        CollectionRow(collection: c, selected: selecting ? selected.contains(c.uri) : nil)
            .onTapGesture {
                if selecting {
                    if selected.contains(c.uri) { selected.remove(c.uri) } else { selected.insert(c.uri) }
                } else {
                    app.open(c)
                }
            }
            .contextMenu {
                if !selecting {
                    Button {
                        selecting = true
                        selected = [c.uri]
                    } label: { Label("Select", systemImage: "checkmark.circle") }
                    if c.kind == .playlist {
                        Button { filing = FolderFiling(uris: [c.uri]) } label: { Label("Move to folder", systemImage: "folder") }
                    }
                    if c.kind != .folder {
                        Button(role: .destructive) { removing = [c] } label: {
                            Label(c.ownedBy(app.userId) ? String(localized: "Delete playlist") : String(localized: "Remove from library"),
                                  systemImage: "trash")
                        }
                    }
                }
            }
    }
}

// ----- A playlist, album, artist or Liked Songs -----

struct CollectionView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    let collection: MusicList
    @State private var filtering = false
    /// Songs being chosen for an action, by `songKey`.
    @State private var selecting = false
    @State private var selected: Set<String> = []
    /// The playlist's songs while they are put in order.
    @State private var draft: [Song]?
    /// An order waiting for "Save this order" to be confirmed.
    @State private var pendingOrder: [Song]?
    @State private var editing = false
    @State private var confirmingRemove = false
    @State private var naming = false
    @State private var newName = ""

    var body: some View {
        // The library's version, which shows an edit at once.
        let c = app.latest(collection)
        let all = app.songs[collection.uri]
        let songs = app.shownSongs(collection) ?? []
        let loading = app.loading(collection)
        let owned = c.ownedBy(app.userId)
        let chosen = songs.filter { selected.contains(songKey($0)) }
        List {
            Section {
                header(c, songs: songs, owned: owned)
                if filtering && draft == nil {
                    FilterField(hint: "Filter by title, artist or album", text: $app.songFilter.text)
                }
                if let all {
                    if draft == nil { controls(all: all, shownCount: songs.count, loading: loading) }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
                if let draft {
                    ForEach(Array(draft.enumerated()), id: \.offset) { index, song in
                        ReorderRow(song: song, canMoveUp: index > 0, canMoveDown: index < draft.count - 1) { delta in
                            move(index, by: delta)
                        }
                    }
                } else if selecting {
                    ForEach(Array(songs.enumerated()), id: \.offset) { _, song in
                        let key = songKey(song)
                        SelectableSongRow(song: song, selected: selected.contains(key))
                            .onTapGesture {
                                if selected.contains(key) { selected.remove(key) } else { selected.insert(key) }
                            }
                    }
                } else {
                    ForEach(Array(songs.enumerated()), id: \.offset) { index, song in
                        SongRow(song: song, current: song.uri == app.player.track?.uri,
                                onTap: { app.playShown(collection, songs, from: index) },
                                onQueue: { app.queue(song) }, collection: collection)
                    }
                }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(p.background)
        .navigationTitle(selecting ? String(localized: "\(selected.count) selected") : (draft != nil ? String(localized: "Reorder") : c.name))
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(selecting || draft != nil)
        .toolbarBackground(p.background, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                if selecting {
                    Button("Done") { endSelection() }
                } else if draft != nil {
                    Button("Cancel") { draft = nil }
                }
            }
            ToolbarItemGroup(placement: .topBarTrailing) {
                if selecting {
                    Button("Select all") { selected = Set(songs.map { songKey($0) }) }
                    selectionMenu(c, chosen: chosen)
                } else if let draft {
                    Button("Save this order") { pendingOrder = draft }
                } else {
                    Button {
                        filtering.toggle()
                        if !filtering { app.songFilter.text = "" }
                    } label: { Image(systemName: "magnifyingglass") }
                    CollectionExtrasMenu(collection: collection)
                    headerMenu(c, all: all, songs: songs, loading: loading != nil, owned: owned)
                }
            }
        }
        .sheet(isPresented: $editing) {
            PlaylistFormSheet(title: String(localized: "Edit playlist"), confirm: String(localized: "Save"),
                              name: c.name, description: c.description, isPublic: c.isPublic == true,
                              allowsCover: true) { name, description, isPublic, cover in
                app.savePlaylist(app.latest(collection), name: name, description: description, isPublic: isPublic, cover: cover)
            }
            .environmentObject(app).environment(\.palette, p)
        }
        .confirmationDialog(String(localized: "Remove 1 item from your library?"), isPresented: $confirmingRemove, titleVisibility: .visible) {
            Button("Remove", role: .destructive) { app.removeFromLibrary([c]) }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Playlists you made can be brought back with Undo right after.")
        }
        .confirmationDialog(String(localized: "Save this order"),
                            isPresented: Binding(get: { pendingOrder != nil }, set: { if !$0 { pendingOrder = nil } }),
                            titleVisibility: .visible) {
            let order = pendingOrder ?? []
            Button("Save") {
                app.saveOrder(c, order)
                draft = nil
                pendingOrder = nil
            }
            Button("Cancel", role: .cancel) { pendingOrder = nil }
        } message: {
            Text("The playlist will keep the order on screen. Spotify then shows every song as added today.")
        }
        .alert("Save as playlist", isPresented: $naming) {
            TextField("Name", text: $newName)
            Button("Create") {
                app.createPlaylist(name: newName, uris: chosen.map(\.uri)) { created in
                    app.showNotice(String(localized: "Added to \(created.name)."))
                }
                endSelection()
            }
            .disabled(newName.trimmingCharacters(in: .whitespaces).isEmpty)
            Button("Cancel", role: .cancel) {}
        }
    }

    /// A song's place in its list with its URI, which tells repeated copies apart.
    private func songKey(_ song: Song) -> String { "\(song.order):\(song.uri)" }

    private func endSelection() {
        selecting = false
        selected = []
    }

    private func move(_ index: Int, by delta: Int) {
        guard var list = draft, list.indices.contains(index), list.indices.contains(index + delta) else { return }
        list.swapAt(index, index + delta)
        draft = list
    }

    private func header(_ c: MusicList, songs: [Song], owned: Bool) -> some View {
        let line = [c.subtitle, visibility(c)].filter { !$0.isEmpty }.joined(separator: " · ")
        return VStack(spacing: 10) {
            Cover(url: c.imageUrl, size: 180, round: c.kind == .artist, art: c.coverArt)
                .onTapGesture { if owned { editing = true } }
            Text(c.name).font(.title2.bold()).multilineTextAlignment(.center)
            if !c.description.isEmpty {
                Text(c.description).font(.footnote).foregroundStyle(p.muted).lineLimit(3).multilineTextAlignment(.center)
            }
            Text(line).foregroundStyle(p.muted)
            HStack(spacing: 12) {
                Button { app.playShown(collection, songs, from: nil) } label: {
                    Label("Play", systemImage: "play.fill")
                }
                .buttonStyle(.borderedProminent)
                .foregroundStyle(p.onAccent)
                Button { app.playShown(collection, songs, from: nil, shuffle: true) } label: {
                    Label("Shuffle", systemImage: "shuffle")
                }
                .buttonStyle(.bordered)
            }
            .disabled(songs.isEmpty)
        }
        .frame(maxWidth: .infinity)
    }

    /// Whether a playlist is public, private or collaborative; empty for the rest.
    private func visibility(_ c: MusicList) -> String {
        guard c.kind == .playlist else { return "" }
        if c.collaborative { return String(localized: "Collaborative") }
        if let isPublic = c.isPublic { return isPublic ? String(localized: "Public") : String(localized: "Private") }
        return ""
    }

    /// The list's own menu: reading again, radio, editing, reordering and the like.
    private func headerMenu(_ c: MusicList, all: [Song]?, songs: [Song], loading: Bool, owned: Bool) -> some View {
        let editable = c.editableBy(app.userId) && c.kind == .playlist
        let ready = !(all ?? []).isEmpty && !loading
        let ordered = app.songSort == .standard && !app.songFilter.active
        let saved = app.inLibrary(c)
        return Menu {
            Section {
                Button { app.refresh(collection) } label: { Label("Refresh", systemImage: "arrow.clockwise") }
                if ready {
                    Button { selecting = true } label: { Label("Select songs", systemImage: "checkmark.circle") }
                    Button { app.pickPlaylists(for: all ?? []) } label: {
                        Label("Add to other playlist", systemImage: "text.badge.plus")
                    }
                }
                if c.kind == .playlist || c.kind == .album {
                    Button { app.startRadio(c.uri) } label: { Label("Start radio", systemImage: "dot.radiowaves.left.and.right") }
                }
                if (c.kind == .playlist || c.kind == .album || c.kind == .show) && !saved {
                    Button { app.saveToLibrary(c) } label: { Label("Save to library", systemImage: "plus.square.on.square") }
                }
            }
            Section {
                if owned {
                    Button { editing = true } label: { Label("Edit playlist", systemImage: "pencil") }
                }
                if editable && ordered {
                    Button { draft = (all ?? []).sorted { $0.order < $1.order } } label: {
                        Label("Reorder", systemImage: "arrow.up.arrow.down")
                    }
                    .disabled(!ready)
                }
                if editable && !ordered && !app.songFilter.active {
                    Button { pendingOrder = songs } label: { Label("Save this order", systemImage: "list.number") }
                        .disabled(!ready)
                }
                if editable {
                    Button { app.removeDuplicates(c) } label: {
                        Label("Remove duplicates", systemImage: "line.3.horizontal.decrease")
                    }
                    .disabled(!ready)
                }
                if c.kind == .playlist || c.kind == .album {
                    Button { app.likeAll(c) } label: { Label("Like all songs", systemImage: "heart") }
                        .disabled(loading)
                }
                if ready, let all {
                    ShareLink(item: M3USongsFile(name: c.name, songs: all), preview: SharePreview(c.name)) {
                        Label("Export as M3U", systemImage: "square.and.arrow.up")
                    }
                }
            }
            if saved {
                Button(role: .destructive) { confirmingRemove = true } label: {
                    Label(owned ? String(localized: "Delete playlist") : String(localized: "Remove from library"), systemImage: "trash")
                }
            }
        } label: { Image(systemName: "ellipsis.circle") }
    }

    /// What can be done with the songs chosen.
    private func selectionMenu(_ c: MusicList, chosen: [Song]) -> some View {
        let removeLabel = c.kind == .liked ? String(localized: "Remove from Liked Songs")
            : c.uri == app.listenLaterList.uri ? String(localized: "Remove from Listen later")
            : String(localized: "Remove from this playlist")
        return Menu {
            Button {
                app.pickPlaylists(for: chosen)
                endSelection()
            } label: { Label("Add to playlist", systemImage: "text.badge.plus") }
            Button {
                for song in chosen { app.queue(song) }
                endSelection()
            } label: { Label("Add to queue", systemImage: "text.append") }
            Button {
                app.playList(chosen, from: nil, shuffle: true)
                endSelection()
            } label: { Label("Shuffle together", systemImage: "shuffle") }
            Button {
                newName = ""
                naming = true
            } label: { Label("Save as playlist", systemImage: "plus.rectangle.on.rectangle") }
            if app.canRemoveSongs(from: c) {
                Button(role: .destructive) {
                    app.removeSongs(c, chosen)
                    endSelection()
                } label: { Label(removeLabel, systemImage: "minus.circle") }
            }
        } label: { Image(systemName: "ellipsis.circle") }
        .disabled(chosen.isEmpty)
    }

    @ViewBuilder
    private func controls(all: [Song], shownCount: Int, loading: (Int, Int)?) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Menu {
                    Picker("Sort", selection: $app.songSort) {
                        ForEach(songSorts(all)) { Text($0.label).tag($0) }
                    }
                } label: {
                    Label(app.songSort.label, systemImage: "arrow.up.arrow.down").font(.subheadline)
                }
                Spacer()
                Text(loading.map { String(localized: "Loading \($0.0) of \($0.1)…") }
                    ?? (app.songFilter.active ? String(localized: "\(shownCount) of \(all.count)") : String(localized: "\(all.count) songs")))
                    .font(.footnote).foregroundStyle(p.muted)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    Menu {
                        Picker("Length", selection: $app.songFilter.length) {
                            ForEach(LengthFilter.allCases) { Text($0.label).tag($0) }
                        }
                    } label: {
                        Text(app.songFilter.length.label).font(.subheadline)
                            .padding(.horizontal, 14).padding(.vertical, 7)
                            .background(app.songFilter.length != .any ? p.raised : Color.clear, in: Capsule())
                            .overlay(Capsule().stroke(p.track, lineWidth: app.songFilter.length != .any ? 0 : 1))
                            .foregroundStyle(p.text)
                    }
                    if all.contains(where: \.explicit) {
                        Chip(title: String(localized: "Hide explicit"), selected: app.songFilter.hideExplicit) {
                            app.songFilter.hideExplicit.toggle()
                        }
                    }
                    if app.songFilter.active {
                        Button("Clear filters") { app.songFilter = SongFilter() }.font(.subheadline)
                    }
                }
            }
            if let loading {
                ProgressView(value: Double(loading.0), total: Double(max(loading.1, 1)))
            }
            if shownCount == 0 && !all.isEmpty {
                Text("No songs match these filters.").foregroundStyle(p.muted)
            }
        }
    }
}

// ----- Search -----

struct SearchView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p

    var body: some View {
        let r = app.shownResults
        let playing = app.player.track?.uri
        List {
            Section {
                FilterField(hint: "What do you want to listen to?", text: Binding(get: { app.query }, set: { app.search($0) }))
                SearchFiltersView()
                if app.searching { ProgressView().frame(maxWidth: .infinity) }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
            if !r.songs.isEmpty {
                Section("Songs") {
                    ForEach(Array(r.songs.enumerated()), id: \.offset) { _, song in
                        SongRow(song: song, current: song.uri == playing,
                                onTap: { app.play(nil, song) }, onQueue: { app.queue(song) })
                    }
                }
                .listRowBackground(p.background).listRowSeparator(.hidden)
            }
            results("Artists", r.artists)
            results("Albums", r.albums)
            results("Playlists", r.playlists)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(p.background)
        .navigationTitle("Search")
        .toolbarBackground(p.background, for: .navigationBar)
    }

    @ViewBuilder
    private func results(_ title: LocalizedStringKey, _ items: [MusicList]) -> some View {
        if !items.isEmpty {
            Section(title) {
                ForEach(Array(items.enumerated()), id: \.offset) { _, c in
                    CollectionRow(collection: c).onTapGesture { app.open(c) }
                }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
        }
    }
}

// ----- Stats -----

struct StatsView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p

    var body: some View {
        let period = app.statsPeriod
        let stats = app.stats[period]
        let playing = app.player.track?.uri
        List {
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        // The period is picked from a menu, so the kinds of ranking keep the row.
                        Menu {
                            Picker("Period", selection: Binding(get: { app.statsPeriod }, set: { app.showStats($0) })) {
                                ForEach(StatsPeriod.allCases) { Text($0.label).tag($0) }
                            }
                        } label: {
                            Label(period.label, systemImage: "chevron.down").font(.subheadline)
                                .labelStyle(TrailingIcon())
                                .padding(.horizontal, 14).padding(.vertical, 7)
                                .background(p.raised, in: Capsule())
                                .foregroundStyle(p.text)
                        }
                        ForEach(StatsKind.allCases) { kind in
                            Chip(title: kind.label, selected: app.statsKind == kind) { app.statsKind = kind }
                        }
                    }
                }
                if app.statsKind == .songs && !(stats?.songs.isEmpty ?? true) {
                    Button { app.saveTopAsPlaylist() } label: {
                        Label(String(localized: "Save as playlist"), systemImage: "text.badge.plus").font(.subheadline)
                    }
                    .buttonStyle(.borderless)
                }
                if app.statsLoading { ProgressView().frame(maxWidth: .infinity) }
                StatsNote(period: period, kind: app.statsKind, stats: stats)
                if let stats {
                    switch app.statsKind {
                    case .artists:
                        ForEach(Array(stats.artists.enumerated()), id: \.offset) { i, ranked in
                            let artist = ranked.collection
                            RankedRow(rank: i + 1, imageUrl: artist.imageUrl, round: true, title: artist.name,
                                      subtitle: playCount(ranked.plays) ?? String(localized: "Artist"))
                                .onTapGesture { if !artist.spotifyId.isEmpty { app.open(artist) } }
                        }
                    case .songs:
                        let songs = stats.songs.map(\.song)
                        ForEach(Array(stats.songs.enumerated()), id: \.offset) { i, ranked in
                            let song = ranked.song
                            RankedRow(rank: i + 1, imageUrl: song.imageUrl, title: song.name,
                                      subtitle: [song.artists.isEmpty ? nil : song.artists, playCount(ranked.plays)]
                                          .compactMap { $0 }.joined(separator: " · "),
                                      current: song.uri == playing, onQueue: { app.queue(song) })
                                .onTapGesture { app.playRanked(songs, from: i) }
                        }
                    case .albums:
                        ForEach(Array(stats.albums.enumerated()), id: \.offset) { i, ranked in
                            let album = ranked.collection
                            let detail = playCount(ranked.plays) ?? (ranked.songs == 1
                                ? String(localized: "1 of your top songs")
                                : String(localized: "\(ranked.songs) of your top songs"))
                            RankedRow(rank: i + 1, imageUrl: album.imageUrl, title: album.name,
                                      subtitle: [album.subtitle.isEmpty ? nil : album.subtitle, detail]
                                          .compactMap { $0 }.joined(separator: " · "))
                                .onTapGesture { if !album.spotifyId.isEmpty { app.open(album) } }
                        }
                    }
                    let empty = switch app.statsKind {
                    case .artists: stats.artists.isEmpty
                    case .songs: stats.songs.isEmpty
                    case .albums: stats.albums.isEmpty
                    }
                    if empty && !app.statsLoading {
                        Text("Nothing played in this period yet.").foregroundStyle(p.muted)
                    }
                }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(p.background)
        .navigationTitle("Your stats")
        .toolbarBackground(p.background, for: .navigationBar)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button { app.prepareGenreShuffle() } label: { Image(systemName: "shuffle") }
                    .accessibilityLabel(String(localized: "Shuffle by genre"))
                Button { app.loadStats(force: true) } label: { Image(systemName: "arrow.clockwise") }
                    .accessibilityLabel("Refresh")
            }
        }
        .sheet(isPresented: Binding(get: { app.genrePool != nil }, set: { if !$0 { app.genrePool = nil } })) {
            GenrePickerSheet().environmentObject(app).environment(\.palette, p)
        }
        .task(id: period) { app.loadStats() }
    }
}

private struct TrailingIcon: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 4) {
            configuration.title
            configuration.icon.imageScale(.small)
        }
    }
}

private func playCount(_ plays: Int?) -> String? {
    guard let plays else { return nil }
    return plays == 1 ? String(localized: "1 play") : String(localized: "\(plays) plays")
}

/// Where the period's numbers come from, and its totals when they are counted.
private struct StatsNote: View {
    @Environment(\.palette) private var p
    let period: StatsPeriod
    let kind: StatsKind
    let stats: ListeningStats?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let plays = stats?.plays, let minutes = stats?.minutes {
                let time = minutes >= 120
                    ? String(localized: "\(minutes / 60) h \(minutes % 60) min")
                    : String(localized: "\(minutes) min")
                Text(verbatim: "\(playCount(plays) ?? "") · \(time)").fontWeight(.semibold)
            }
            Text(note).font(.footnote).foregroundStyle(p.muted)
        }
    }

    private var note: String {
        if period == .week {
            return String(localized: "Counted from songs played in Spotifast on this phone, and the plays Spotify reports from your other devices. Spotify shows apps only its last 50, so open Spotifast now and then to keep them all.")
        }
        if kind == .albums {
            return String(localized: "Ranked from your top 50 songs: Spotify has no album ranking.")
        }
        return String(localized: "Ranked by Spotify from your listening on all your devices.")
    }
}

private struct RankedRow: View {
    @Environment(\.palette) private var p
    let rank: Int
    let imageUrl: String?
    var round = false
    let title: String
    let subtitle: String
    var current = false
    var onQueue: (() -> Void)?

    var body: some View {
        HStack(spacing: 12) {
            Text(verbatim: "\(rank)").font(.subheadline.monospacedDigit()).foregroundStyle(p.muted)
                .frame(minWidth: 24, alignment: .trailing)
            Cover(url: imageUrl, size: 48, round: round)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).lineLimit(1).foregroundStyle(current ? p.accent : p.text)
                Text(subtitle).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
            }
            Spacer()
            if let onQueue {
                Menu {
                    Button { onQueue() } label: { Label("Add to queue", systemImage: "text.badge.plus") }
                } label: {
                    Image(systemName: "ellipsis").foregroundStyle(p.muted).padding(8)
                }
            }
        }
        .contentShape(Rectangle())
    }
}

// ----- Player -----

/// The position now, refreshed while visible.
struct PositionReader<Content: View>: View {
    @EnvironmentObject var app: AppModel
    @ViewBuilder let content: (Int) -> Content

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.25)) { _ in
            content(app.player.positionNow())
        }
    }
}

struct MiniPlayer: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p

    var body: some View {
        VStack(spacing: 0) {
        if let track = app.player.track {
            VStack(spacing: 0) {
                HStack(spacing: 10) {
                    Cover(url: track.artUrl, size: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(track.title).fontWeight(.semibold).lineLimit(1)
                        Text(track.artists).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
                    }
                    Spacer()
                    if app.player.loading {
                        ProgressView()
                    } else {
                        Button { app.toggle() } label: {
                            Image(systemName: app.player.playing ? "pause.fill" : "play.fill").font(.title3)
                        }
                        .accessibilityLabel("Play or pause")
                    }
                    Button { app.next() } label: { Image(systemName: "forward.fill").font(.title3) }
                        .accessibilityLabel("Next")
                }
                .foregroundStyle(p.text)
                .padding(8)
                PositionReader { position in
                    ProgressView(value: Double(position), total: Double(max(track.durationMs, 1)))
                        .tint(p.accent)
                }
            }
            .background(p.raised, in: RoundedRectangle(cornerRadius: 8))
            .padding(.horizontal, 8)
            .padding(.bottom, 4)
            .onTapGesture { app.showNowPlaying = true }
        }
        }
        // The song menus' sheets over the main screens (SongMenu.swift).
        .modifier(SongSheets(inPlayer: false))
    }
}

private func time(_ ms: Int) -> String {
    let s = ms / 1000
    return String(format: "%d:%02d", s / 60, s % 60)
}

struct NowPlayingView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @State private var dragging: Double?
    @State private var sheet: PlayerSheet?
    @State private var fullScreen = false

    var body: some View {
        let state = app.player
        let track = state.track
        let duration = Double(max(track?.durationMs ?? 1, 1))
        ZStack {
            p.background.ignoresSafeArea()
            VStack(spacing: 16) {
                HStack {
                    Button { app.showNowPlaying = false } label: { Image(systemName: "chevron.down").font(.title3) }
                    Text(state.activeClient.isEmpty ? String(localized: "Now playing") : String(localized: "Playing from \(state.activeClient)"))
                        .font(.subheadline).foregroundStyle(p.muted)
                    Spacer()
                    NowPlayingMenu(fullScreen: $fullScreen)
                }
                Cover(url: track?.artUrl, size: UIScreen.main.bounds.width - 48)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                VStack(alignment: .leading, spacing: 4) {
                    // The title opens the album, the artists the first artist.
                    Text(track?.title ?? String(localized: "Nothing playing")).font(.title2.bold()).lineLimit(1)
                        .onTapGesture {
                            guard let uri = track?.uri, uri.hasPrefix("spotify:track:") else { return }
                            app.showNowPlaying = false
                            app.openAlbum(of: uri, albumUri: nil)
                        }
                    Text(track?.artists ?? "").foregroundStyle(p.muted).lineLimit(1)
                        .onTapGesture {
                            guard let artist = track?.artistUris.first else { return }
                            app.showNowPlaying = false
                            app.openUri(artist)
                        }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                PositionReader { position in
                    VStack(spacing: 4) {
                        Slider(
                            value: Binding(get: { dragging ?? min(Double(position) / duration, 1) }, set: { dragging = $0 }),
                            in: 0...1,
                            onEditingChanged: { editing in
                            if !editing, let value = dragging {
                                app.seek(Int(value * duration))
                                dragging = nil
                            }
                        })
                        .tint(p.accent)
                        HStack {
                            Text(time(dragging.map { Int($0 * duration) } ?? position))
                            Spacer()
                            Text(time(track?.durationMs ?? 0))
                        }
                        .font(.caption).foregroundStyle(p.muted)
                    }
                }
                HStack {
                    Button { app.setShuffle(!state.shuffle) } label: {
                        Image(systemName: "shuffle").foregroundStyle(state.shuffle ? p.accent : p.muted)
                    }
                    Spacer()
                    Button { app.previous() } label: { Image(systemName: "backward.fill").font(.title) }
                    Spacer()
                    Button { app.toggle() } label: {
                        ZStack {
                            Circle().fill(p.accent).frame(width: 72, height: 72)
                            if state.loading {
                                ProgressView().tint(p.onAccent)
                            } else {
                                Image(systemName: state.playing ? "pause.fill" : "play.fill")
                                    .font(.largeTitle).foregroundStyle(p.onAccent)
                            }
                        }
                    }
                    Spacer()
                    Button { app.next() } label: { Image(systemName: "forward.fill").font(.title) }
                    Spacer()
                    Button { app.cycleRepeat() } label: {
                        Image(systemName: state.repeatMode == "track" ? "repeat.1" : "repeat")
                            .foregroundStyle(state.repeatMode == "off" ? p.muted : p.accent)
                    }
                }
                .foregroundStyle(p.text)
                NowPlayingTools(sheet: $sheet)
                if let error = state.error {
                    Text(error).foregroundStyle(.red)
                }
                Spacer()
            }
            .padding(24)
            // Stars and tags, credits (SongMenu.swift).
            .modifier(SongSheets(inPlayer: true))
        }
        .sheet(item: $sheet) { shown in
            PlayerSheetView(sheet: shown)
                .environmentObject(app)
                .environment(\.palette, p)
                .tint(p.accent)
        }
        .fullScreenCover(isPresented: $fullScreen) {
            AmbientView()
                .environmentObject(app)
                .environment(\.palette, p)
        }
    }
}

// ----- Theme -----

struct ThemeSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(Appearance.allCases.filter { $0 != .custom }) { appearance in
                        Button {
                            app.appearance = appearance
                        } label: {
                            HStack {
                                Text(appearance.label).foregroundStyle(p.text)
                                Spacer()
                                if app.appearance == appearance {
                                    Image(systemName: "checkmark").foregroundStyle(p.accent)
                                }
                            }
                        }
                    }
                }
                if app.appearance.takesAccent {
                    Section("Accent colour") {
                        HStack(spacing: 12) {
                            ForEach(Accent.allCases) { accent in
                                Circle()
                                    .fill(p.dark ? accent.dark : accent.light)
                                    .frame(width: 36, height: 36)
                                    .overlay {
                                        if app.accent == accent {
                                            Image(systemName: "checkmark").foregroundStyle(.white)
                                        }
                                    }
                                    .onTapGesture { app.accent = accent }
                            }
                        }
                    }
                }
                CustomThemesSection()
            }
            .navigationTitle("Theme")
            .toolbar { Button("Done") { dismiss() } }
        }
    }
}
