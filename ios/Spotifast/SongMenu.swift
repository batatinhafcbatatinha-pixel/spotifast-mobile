import SwiftUI

// What a song's menu offers, as the Android app's song menu does: play
// next, radio, playlists, Liked Songs, listen later, artist and album,
// share, stars and tags, "tired of this song", the playlists holding it,
// blocking, removing it from the list shown, and its credits.

/// The words of `text` split at commas, trimmed, each once whatever its case.
func parseTags(_ text: String) -> [String] {
    var seen = Set<String>()
    return text.split(separator: ",")
        .map { $0.trimmingCharacters(in: .whitespaces) }
        .filter { !$0.isEmpty && seen.insert($0.lowercased()).inserted }
}

/// The open.spotify.com link of a Spotify URI, or nil for one without a page.
func spotifyLink(_ uri: String) -> URL? {
    let parts = uri.split(separator: ":", omittingEmptySubsequences: false)
    guard parts.count == 3, parts[0] == "spotify", !parts[2].isEmpty else { return nil }
    return URL(string: "https://open.spotify.com/\(parts[1])/\(parts[2])")
}

/// One role in a song's credits (performers, writers, producers) and who had it.
struct CreditRole: Equatable {
    let role: String
    let names: [String]
}

/// The roles in the credits answer Spotify's clients read.
func parseCredits(_ text: String) -> [CreditRole] {
    parseJSON(text).objects("roleCredits").compactMap { role in
        let names = role.objects("artists").map { $0.text("name") }
            .filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        return names.isEmpty ? nil : CreditRole(role: role.text("roleTitle"), names: names)
    }
}

/// An artist of a song, to open their page.
struct ArtistLink: Hashable {
    let uri: String
    let name: String
}

/// Each artist of `song` with a page, in order, with their names.
func artistLinks(_ song: Song) -> [ArtistLink] {
    let names = song.artistNames.isEmpty ? song.artists.components(separatedBy: ", ") : song.artistNames
    return song.artistUris.enumerated().map { i, uri in
        ArtistLink(uri: uri, name: i < names.count ? names[i] : song.artists)
    }
}

extension NowPlaying {
    /// The song playing, as a row of a list would have it.
    var song: Song {
        var s = Song(uri: uri, name: title, artists: artists, album: album, imageUrl: artUrl,
                     durationMs: durationMs, playable: true)
        s.artistUris = artistUris
        s.artistNames = artistNames
        return s
    }
}

/// A sheet a song's menu opens, over the screen showing it.
enum SongSheet: Identifiable {
    case rate(Song)
    case snooze(Song)
    case containing(Song)
    case credits(uri: String, title: String)

    var id: String {
        switch self {
        case .rate(let song): "rate:\(song.uri)"
        case .snooze(let song): "snooze:\(song.uri)"
        case .containing(let song): "containing:\(song.uri)"
        case .credits(let uri, _): "credits:\(uri)"
        }
    }
}

// ----- What the menu does -----

extension AppModel {
    /// Puts `song` right after the one playing. When Spotifast handed the
    /// player the list, the list is loaded again with the song in place, the
    /// playing song carrying on where it is; otherwise it goes to Spotify's
    /// queue, which plays before the rest of a playlist anyway.
    func playNext(_ song: Song) {
        guard let list = handedList, let current = player.track?.uri,
              let at = list.firstIndex(of: current) else {
            queue(song)
            showNotice(String(localized: "Added to the queue"))
            return
        }
        var next = list
        next.insert(song.uri, at: min(at + 1, next.count))
        send(["cmd": "load", "uris": next, "index": at, "shuffle": false,
              "position_ms": max(0, player.positionNow())])
        showNotice(String(localized: "\(song.name) plays next"))
    }

    // ----- Liked Songs -----

    /// Whether the song is liked, when known: asked this session, or in Liked Songs as read.
    func isLiked(_ uri: String) -> Bool? {
        if let known = likedSongs[uri] { return known }
        return songs[liked.uri].map { list in list.contains { $0.uri == uri } }
    }

    /// Asks Spotify once a session whether the song is liked.
    func checkLiked(_ uri: String) {
        guard likedSongs[uri] == nil, uri.hasPrefix("spotify:") else { return }
        Task {
            if let known = try? await Spotify.inLibrary([uri]).first { likedSongs[uri] = known }
        }
    }

    func setLiked(_ uri: String, _ on: Bool) {
        let before = likedSongs[uri]
        likedSongs[uri] = on
        Task {
            do {
                try await Spotify.saveToLibrary([uri], save: on)
                // Liked Songs is read again, at once when it is open.
                if stack.contains(where: { $0.uri == liked.uri }) {
                    refresh(liked)
                } else {
                    songs[liked.uri] = nil
                }
                showNotice(on ? String(localized: "Saved to Liked Songs.") : String(localized: "Removed from Liked Songs."))
            } catch {
                likedSongs[uri] = before
                failed(error)
            }
        }
    }

    // ----- Stars and tags -----

    func setTags(_ uri: String, _ list: [String]) {
        tags[uri] = list.isEmpty ? nil : list
    }

    /// Every tag given so far, each once whatever its case, in order.
    var allTags: [String] {
        var seen = Set<String>()
        return tags.values.flatMap { $0 }
            .filter { seen.insert($0.lowercased()).inserted }
            .sorted { $0.localizedCaseInsensitiveCompare($1) == .orderedAscending }
    }

    // ----- Tired of a song -----

    /// Leaves `song` out of what plays for `days` days.
    func snooze(_ song: Song, days: Int) {
        let now = Date().timeIntervalSince1970
        var kept = snoozed.filter { $0.value > now }
        kept[song.uri] = now + Double(days) * 24 * 60 * 60
        snoozed = kept
        showNotice(String(localized: "Hidden for \(days) days"))
    }

    // ----- Where a song is -----

    /// The playlists the account may edit that hold `song`, from the songs
    /// kept on the phone when their version has not changed.
    func playlistsWith(_ song: Song) async -> [MusicList] {
        var found: [MusicList] = []
        for playlist in editablePlaylists where playlist.kind == .playlist {
            if Task.isCancelled { break }
            var list = songs[playlist.uri]
            if list == nil { list = try? await Spotify.allSongs(playlist) }
            if list?.contains(where: { $0.uri == song.uri }) == true { found.append(playlist) }
        }
        return found
    }

    /// Forgets the play the history row stands for.
    func removeFromHistory(_ song: Song) {
        guard let text = song.addedAt, let date = ISO8601DateFormatter().date(from: text) else { return }
        playLog.remove(song.uri, at: Int64(date.timeIntervalSince1970 * 1000))
        songs[history.uri] = historySongs()
    }

    /// The song's credits, empty when Spotify has none or cannot be asked.
    func credits(of uri: String) async -> [CreditRole] {
        guard let text = try? await background({ try Core.session("credits", uri) }) else { return [] }
        return parseCredits(text)
    }

    /// Opens the album of the song `uri`, asking Spotify for it when not known.
    func openAlbum(of uri: String, albumUri: String?) {
        if let albumUri {
            openUri(albumUri)
            return
        }
        guard uri.hasPrefix("spotify:track:"), let id = uri.split(separator: ":").last else { return }
        Task {
            do {
                let track = try await Spotify.get("/tracks/\(id)")
                if let album = track.object("album")?.string("uri") { openUri(album) }
            } catch {
                failed(error)
            }
        }
    }
}

// ----- The menu -----

/// A song's menu entries, for its ⋯ button and its long press.
struct SongMenuItems: View {
    @EnvironmentObject var app: AppModel
    let song: Song
    var collection: MusicList?
    let onQueue: () -> Void

    var body: some View {
        let spotifySong = song.uri.hasPrefix("spotify:track:")
        Section {
            Button { app.playNext(song) } label: {
                Label("Play next", systemImage: "text.line.first.and.arrowtriangle.forward")
            }
            Button { onQueue() } label: { Label("Add to queue", systemImage: "text.badge.plus") }
            if spotifySong {
                Button { app.startRadio(song.uri) } label: {
                    Label("Start radio", systemImage: "dot.radiowaves.left.and.right")
                }
            }
        }
        Section {
            if song.uri.hasPrefix("spotify:") {
                Button { app.pickPlaylists(for: [song]) } label: { Label("Add to playlist", systemImage: "text.badge.plus") }
            }
            if spotifySong && collection?.kind != .liked {
                let liked = app.isLiked(song.uri) == true
                Button { app.setLiked(song.uri, !liked) } label: {
                    Label(liked ? String(localized: "Remove from Liked Songs") : String(localized: "Add to Liked Songs"),
                          systemImage: liked ? "heart.slash" : "heart")
                }
            }
            Button { app.toggleListenLater(song) } label: {
                Label(app.isListenLater(song) ? String(localized: "Remove from Listen later") : String(localized: "Listen later"),
                      systemImage: "clock")
            }
        }
        Section {
            let artists = artistLinks(song)
            if artists.count == 1 {
                Button { app.openUri(artists[0].uri) } label: { Label("Go to artist", systemImage: "person") }
            } else if artists.count > 1 {
                Menu {
                    ForEach(artists, id: \.self) { artist in
                        Button(artist.name) { app.openUri(artist.uri) }
                    }
                } label: {
                    Label("Go to artist", systemImage: "person.2")
                }
            }
            if (song.albumUri != nil || spotifySong) && !(collection?.kind == .album && collection?.uri == song.albumUri) {
                Button { app.openAlbum(of: song.uri, albumUri: song.albumUri) } label: {
                    Label("Go to album", systemImage: "square.stack")
                }
            }
            if let link = spotifyLink(song.uri) {
                ShareLink(item: link) { Label("Share", systemImage: "square.and.arrow.up") }
            }
        }
        Section {
            Button { app.songSheet = .rate(song) } label: { Label("Stars and tags", systemImage: "star") }
            if spotifySong {
                Button { app.songSheet = .containing(song) } label: {
                    Label("In which playlists", systemImage: "magnifyingglass")
                }
                Button { app.songSheet = .credits(uri: song.uri, title: song.name) } label: {
                    Label("Credits", systemImage: "info.circle")
                }
            }
        }
        Section {
            Button { app.songSheet = .snooze(song) } label: { Label("Tired of this song", systemImage: "moon.zzz") }
            let songBlocked = app.blocked[song.uri] != nil
            Button {
                if songBlocked { app.unblock(song.uri) } else { app.block(song.uri, name: song.name) }
            } label: {
                Label(songBlocked ? String(localized: "Unblock song") : String(localized: "Block song"), systemImage: "nosign")
            }
            if let artist = artistLinks(song).first {
                let artistBlocked = app.blocked[artist.uri] != nil
                Button {
                    if artistBlocked { app.unblock(artist.uri) } else { app.block(artist.uri, name: artist.name) }
                } label: {
                    Label(artistBlocked ? String(localized: "Unblock \(artist.name)") : String(localized: "Block \(artist.name)"),
                          systemImage: "nosign")
                }
            }
            if let collection {
                if collection.kind == .history {
                    Button(role: .destructive) { app.removeFromHistory(song) } label: {
                        Label("Remove from history", systemImage: "trash")
                    }
                } else if collection.uri != app.listenLaterList.uri && app.canRemoveSongs(from: collection) {
                    // Listen later has its own entry above.
                    Button(role: .destructive) {
                        app.removeSongs(collection, [song])
                        if collection.kind == .liked { app.likedSongs[song.uri] = false }
                    } label: {
                        Label(collection.kind == .liked ? String(localized: "Remove from Liked Songs")
                                                        : String(localized: "Remove from this playlist"),
                              systemImage: "minus.circle")
                    }
                }
            }
        }
    }
}

// ----- The sheets the menu opens -----

/// Shows the song menu's sheets: over the main screens when `inPlayer` is
/// false, over Now Playing when it is true, so only one presents them.
struct SongSheets: ViewModifier {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    let inPlayer: Bool

    func body(content: Content) -> some View {
        content.sheet(item: Binding(
            get: { app.showNowPlaying == inPlayer ? app.songSheet : nil },
            set: { app.songSheet = $0 }
        )) { sheet in
            SongSheetView(sheet: sheet)
                .environmentObject(app)
                .environment(\.palette, p)
                .tint(p.accent)
        }
    }
}

struct SongSheetView: View {
    let sheet: SongSheet

    var body: some View {
        switch sheet {
        case .rate(let song): RateSheet(song: song)
        case .snooze(let song): SnoozeSheet(song: song)
        case .containing(let song): ContainingSheet(song: song)
        case .credits(let uri, let title): CreditsSheet(uri: uri, title: title)
        }
    }
}

/// The listener's own stars and tags for a song, kept on the phone.
struct RateSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let song: Song
    @State private var stars = 0
    @State private var text = ""
    @State private var loaded = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack(spacing: 12) {
                        ForEach(1...5, id: \.self) { n in
                            Button { stars = n == stars ? 0 : n } label: {
                                Image(systemName: n <= stars ? "star.fill" : "star")
                                    .font(.title2)
                                    .foregroundStyle(n <= stars ? p.accent : p.muted)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(String(localized: "\(n) stars"))
                        }
                    }
                }
                Section("Tags") {
                    TextField(String(localized: "rock, chill, workout"), text: $text)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                    let given = parseTags(text)
                    let known = app.allTags.filter { tag in
                        !given.contains { $0.caseInsensitiveCompare(tag) == .orderedSame }
                    }
                    if !known.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 6) {
                                ForEach(Array(known.prefix(8)), id: \.self) { tag in
                                    Button(tag) { text = (given + [tag]).joined(separator: ", ") }
                                        .buttonStyle(.bordered)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(song.name)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        app.rate(song, stars)
                        app.setTags(song.uri, parseTags(text))
                        dismiss()
                    }
                }
            }
            .onAppear {
                guard !loaded else { return }
                loaded = true
                stars = app.ratings[song.uri] ?? 0
                text = (app.tags[song.uri] ?? []).joined(separator: ", ")
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// Sets a song aside for a while instead of blocking it for good.
struct SnoozeSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let song: Song

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Text("It stays out of what plays for a while, then comes back by itself.")
                        .foregroundStyle(p.muted)
                }
                Section {
                    ForEach([7, 30, 90], id: \.self) { days in
                        Button(String(localized: "\(days) days")) {
                            app.snooze(song, days: days)
                            dismiss()
                        }
                    }
                }
            }
            .navigationTitle("Tired of this song")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium])
    }
}

/// The account's playlists holding a song.
struct ContainingSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let song: Song
    @State private var lists: [MusicList]?

    var body: some View {
        NavigationStack {
            List {
                if let lists {
                    if lists.isEmpty {
                        Text("In none of your playlists").foregroundStyle(p.muted)
                    } else {
                        ForEach(lists) { c in
                            CollectionRow(collection: c).onTapGesture {
                                dismiss()
                                app.showNowPlaying = false
                                app.open(c)
                            }
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .navigationTitle("In which playlists")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                }
            }
            .task { lists = await app.playlistsWith(song) }
        }
    }
}

/// A song's credits: each role and who had it.
struct CreditsSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let uri: String
    let title: String
    @State private var roles: [CreditRole]?

    var body: some View {
        NavigationStack {
            List {
                if let roles {
                    if roles.isEmpty {
                        Text("Spotify has no credits for this song").foregroundStyle(p.muted)
                    } else {
                        ForEach(Array(roles.enumerated()), id: \.offset) { _, role in
                            Section(role.role) {
                                ForEach(Array(role.names.enumerated()), id: \.offset) { _, name in
                                    Text(verbatim: name)
                                }
                            }
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                }
            }
            .task { roles = await app.credits(of: uri) }
        }
    }
}
