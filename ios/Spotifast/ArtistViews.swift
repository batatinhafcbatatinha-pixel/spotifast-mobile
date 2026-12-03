import PhotosUI
import SwiftUI
import UIKit

/// The URI of the profile page in the navigation stack.
let profilePageUri = "spotifast:profile"

/// How many popular songs show before "Show all".
private let popularShown = 5

/// The groups an artist's releases are shown in.
enum ReleaseShelf: CaseIterable, Hashable {
    case albums, singles, appearsOn

    var label: String {
        switch self {
        case .albums: String(localized: "Albums")
        case .singles: String(localized: "Singles and EPs")
        case .appearsOn: String(localized: "Appears on")
        }
    }

    func holds(_ release: MusicList) -> Bool {
        switch self {
        case .albums: release.group == "album" || release.group == "compilation"
        case .singles: release.group == "single"
        case .appearsOn: release.group == "appears_on"
        }
    }
}

// ----- Artists and the profile -----

extension AppModel {
    /// The artist's popular songs as shown: one edition of songs Spotify has
    /// twice, and no explicit songs when they never play.
    func artistTopSongs(_ artist: MusicList) -> [Song]? {
        songs[artist.uri].map { all in
            keepEdition(all.filter { !(skipExplicit && $0.explicit) }, onlyExplicitEdition ? .explicit : .both)
        }
    }

    /// Whether the artist is followed, and their followers and picture.
    func checkArtist(_ artist: MusicList) {
        Task {
            if following[artist.uri] == nil, let followed = try? await Spotify.inLibrary([artist.uri]).first {
                following[artist.uri] = followed
            }
            if artistInfo[artist.uri] == nil, let info = try? await Spotify.artistInfo(artist.spotifyId) {
                artistInfo[artist.uri] = info
            }
        }
    }

    /// Follows or stops following an artist; shown at once, undone if Spotify refuses.
    func follow(_ artist: MusicList, _ on: Bool) {
        let before = following[artist.uri]
        following[artist.uri] = on
        Task {
            do {
                try await Spotify.saveToLibrary([artist.uri], save: on)
                if var p = profile {
                    p.following.removeAll { $0.uri == artist.uri }
                    if on { p.following.insert(artist, at: 0) }
                    profile = p
                }
            } catch {
                following[artist.uri] = before
                failed(error)
            }
        }
    }

    // ----- Pictures chosen on this phone -----

    var artistPhotoDirectory: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("spotifast").appendingPathComponent("artists")
    }

    /// The artist's picture: the one chosen on this phone, else Spotify's.
    func artistPicture(_ artist: MusicList) -> String? {
        if let name = artistImages[artist.uri] {
            return artistPhotoDirectory.appendingPathComponent(name).absoluteString
        }
        return artist.imageUrl ?? artistInfo[artist.uri]?.imageUrl
    }

    /// Keeps `data` as the artist's picture on this phone; nil goes back to Spotify's.
    func setArtistPhoto(_ artist: MusicList, _ data: Data?) {
        let files = FileManager.default
        let directory = artistPhotoDirectory
        if let old = artistImages[artist.uri] { try? files.removeItem(at: directory.appendingPathComponent(old)) }
        guard let data else {
            artistImages[artist.uri] = nil
            return
        }
        guard let image = UIImage(data: data), let jpeg = scaledDown(image, to: 800).jpegData(compressionQuality: 0.85) else {
            error = String(localized: "That picture could not be read.")
            artistImages[artist.uri] = nil
            return
        }
        let name = "\(artist.spotifyId)-\(Int(Date().timeIntervalSince1970)).jpg"
        do {
            try files.createDirectory(at: directory, withIntermediateDirectories: true)
            try jpeg.write(to: directory.appendingPathComponent(name), options: .atomic)
            artistImages[artist.uri] = name
        } catch {
            artistImages[artist.uri] = nil
            failed(error)
        }
    }

    // ----- The whole discography -----

    /// Adds every song of the artist's releases in `shelves`, oldest first,
    /// to `target`, or to a new playlist named after the artist when nil.
    /// Of a release the artist only appears on, only the artist's songs.
    func addDiscography(_ artist: MusicList, shelves: Set<ReleaseShelf>, to target: MusicList?) {
        runBusy(String(localized: "Gathering releases…")) { [weak self] in
            guard let self else { return }
            var all = self.releases[artist.uri] ?? []
            if all.isEmpty {
                all = try await Spotify.artistReleases(artist.spotifyId)
                self.releases[artist.uri] = all
            }
            let chosen = all.filter { release in shelves.contains { $0.holds(release) } }
                .sorted { ($0.releaseDate ?? "") < ($1.releaseDate ?? "") }
            var gathered: [Song] = []
            for (i, release) in chosen.enumerated() {
                try Task.checkCancellation()
                self.busy = String(localized: "Gathering songs \(i + 1) of \(chosen.count)…")
                let songs = (try? await Spotify.albumSongs(release.spotifyId)) ?? []
                gathered += songs.filter { release.group != "appears_on" || $0.artistUris.contains(artist.uri) }
            }
            try Task.checkCancellation()
            var seen = Set<String>()
            gathered = gathered.filter { !(self.skipExplicit && $0.explicit) && seen.insert($0.uri).inserted }
            guard !gathered.isEmpty else {
                self.showNotice(String(localized: "Nothing found."))
                return
            }
            if let target {
                self.add(gathered, to: target)
            } else {
                let created = try await self.makePlaylist(artist.name, description: "", isPublic: false, uris: gathered.map(\.uri))
                self.showNotice(String(localized: "Made \(created.name)"))
            }
        }
    }

    // ----- Profile -----

    /// The public playlists the account made: what its Spotify profile shows.
    var profilePlaylists: [MusicList] {
        playlists.filter { $0.ownedBy(userId) && $0.isPublic == true }
    }

    /// Opens the account's profile: its name, picture, followers, public
    /// playlists and the artists it follows.
    func openProfile() {
        showNowPlaying = false
        if stack.last?.uri != profilePageUri {
            stack.append(MusicList(spotifyId: "profile", uri: profilePageUri, name: String(localized: "Your profile"),
                                   subtitle: "", imageUrl: userImage, kind: .history))
        }
        Task {
            do {
                let me = try await Spotify.me()
                let followed = (try? await Spotify.followedArtists()) ?? []
                for artist in followed { following[artist.uri] = true }
                profile = Profile(
                    name: me.string("display_name") ?? me.text("id"),
                    imageUrl: imageUrl(me.objects("images")),
                    followers: (me.object("followers")?["total"] as? NSNumber)?.intValue,
                    following: followed
                )
            } catch {
                failed(error)
            }
        }
    }
}

private func scaledDown(_ image: UIImage, to side: CGFloat) -> UIImage {
    let largest = max(image.size.width, image.size.height)
    guard largest > side else { return image }
    let scale = side / largest
    let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    return UIGraphicsImageRenderer(size: size, format: format).image { _ in image.draw(in: CGRect(origin: .zero, size: size)) }
}

private func followersText(_ n: Int) -> String {
    n == 1 ? String(localized: "1 follower") : String(localized: "\(n) followers")
}

// ----- Views -----

private struct ShelfChip: View {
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
        .buttonStyle(.plain)
    }
}

private struct SectionHeading: View {
    let title: String
    var body: some View {
        Text(title).font(.title3.bold()).padding(.top, 8)
    }
}

/// An artist: their popular songs, then their albums, their singles and EPs,
/// and the releases they appear on, one group at a time.
struct ArtistView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    let artist: MusicList
    @State private var allPopular = false
    @State private var shelf = ReleaseShelf.albums
    @State private var pickingPhoto = false
    @State private var photo: PhotosPickerItem?
    @State private var discography = false

    var body: some View {
        let top = app.artistTopSongs(artist)
        let following = app.following[artist.uri]
        let followers = app.artistInfo[artist.uri]?.followers
        let releases = app.releases[artist.uri].map { all in
            all.filter { shelf.holds($0) }.sorted { ($0.releaseDate ?? "") > ($1.releaseDate ?? "") }
        }
        let playing = app.player.track?.uri
        List {
            Section {
                VStack(spacing: 10) {
                    Cover(url: app.artistPicture(artist), size: 180, round: true)
                    Text(artist.name).font(.title2.bold()).multilineTextAlignment(.center)
                    if let followers {
                        Text(followersText(followers)).font(.footnote).foregroundStyle(p.muted)
                    }
                    HStack(spacing: 12) {
                        if let following {
                            Button {
                                app.follow(artist, !following)
                            } label: {
                                Text(following ? String(localized: "Following") : String(localized: "Follow"))
                            }
                            .buttonStyle(.bordered)
                        }
                        Button { app.playList(top ?? [], from: nil) } label: {
                            Label(String(localized: "Play"), systemImage: "play.fill")
                        }
                        .buttonStyle(.borderedProminent)
                        .foregroundStyle(p.onAccent)
                        .disabled((top ?? []).isEmpty)
                        Button { app.playList(top ?? [], from: nil, shuffle: true) } label: {
                            Label(String(localized: "Shuffle"), systemImage: "shuffle")
                        }
                        .buttonStyle(.bordered)
                        .disabled((top ?? []).isEmpty)
                    }
                }
                .frame(maxWidth: .infinity)

                SectionHeading(title: String(localized: "Popular"))
                if let top {
                    let shown = allPopular ? top : Array(top.prefix(popularShown))
                    ForEach(Array(shown.enumerated()), id: \.offset) { index, song in
                        SongRow(song: song, current: song.uri == playing,
                                onTap: { app.playList(top, from: index) },
                                onQueue: { app.queue(song) })
                    }
                    if top.isEmpty {
                        Text(String(localized: "Nothing here.")).foregroundStyle(p.muted)
                    }
                    if top.count > popularShown {
                        Button(allPopular ? String(localized: "Show less") : String(localized: "Show all")) {
                            allPopular.toggle()
                        }
                        .font(.subheadline)
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(ReleaseShelf.allCases, id: \.self) { option in
                            ShelfChip(title: option.label, selected: shelf == option) { shelf = option }
                        }
                    }
                }
                .padding(.top, 8)
                if let releases {
                    if releases.isEmpty {
                        Text(String(localized: "Nothing here.")).foregroundStyle(p.muted)
                    }
                    ForEach(Array(releases.enumerated()), id: \.offset) { _, release in
                        ReleaseRow(release: release, appearsOn: shelf == .appearsOn)
                            .onTapGesture { app.open(release) }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(p.background)
        .navigationTitle(artist.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.background, for: .navigationBar)
        .toolbar {
            Menu {
                Button { app.startRadio(artist.uri) } label: {
                    Label(String(localized: "Start radio"), systemImage: "dot.radiowaves.left.and.right")
                }
                Button { discography = true } label: {
                    Label(String(localized: "Add the whole discography to a playlist"), systemImage: "text.badge.plus")
                }
                Button { pickingPhoto = true } label: {
                    Label(String(localized: "Change photo (this phone only)"), systemImage: "photo")
                }
                if app.artistImages[artist.uri] != nil {
                    Button { app.setArtistPhoto(artist, nil) } label: {
                        Label(String(localized: "Use Spotify's photo"), systemImage: "arrow.uturn.backward")
                    }
                }
            } label: { Image(systemName: "ellipsis.circle") }
        }
        .photosPicker(isPresented: $pickingPhoto, selection: $photo, matching: .images)
        .onChange(of: photo) { _, item in
            guard let item else { return }
            Task {
                let data = try? await item.loadTransferable(type: Data.self)
                if let data { app.setArtistPhoto(artist, data) }
                photo = nil
            }
        }
        .sheet(isPresented: $discography) {
            DiscographySheet(artist: artist).environmentObject(app).environment(\.palette, p)
        }
        .task(id: artist.uri) { app.checkArtist(artist) }
    }
}

/// A release on an artist's page: its year and its number of songs, or its
/// artists for one the artist appears on.
private struct ReleaseRow: View {
    @Environment(\.palette) private var p
    let release: MusicList
    let appearsOn: Bool

    var body: some View {
        let year = release.releaseDate.map { String($0.prefix(4)) }
        let count: String? = release.total > 0
            ? (release.total == 1 ? String(localized: "1 song") : String(localized: "\(release.total) songs"))
            : nil
        let detail = [year, appearsOn ? (release.subtitle.isEmpty ? nil : release.subtitle) : count]
            .compactMap { $0 }.joined(separator: " · ")
        HStack(spacing: 12) {
            Cover(url: release.imageUrl, size: 56)
            VStack(alignment: .leading, spacing: 2) {
                Text(release.name).lineLimit(1)
                Text(detail).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
            }
            Spacer()
        }
        .contentShape(Rectangle())
    }
}

/// Which releases to gather, and the playlist they go to.
private struct DiscographySheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let artist: MusicList
    @State private var shelves: Set<ReleaseShelf> = [.albums, .singles]

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(ReleaseShelf.allCases, id: \.self) { shelf in
                        Toggle(shelf.label, isOn: Binding(
                            get: { shelves.contains(shelf) },
                            set: { on in if on { shelves.insert(shelf) } else { shelves.remove(shelf) } }
                        ))
                    }
                }
                Section(String(localized: "Add to")) {
                    Button {
                        go(nil)
                    } label: {
                        Label(String(localized: "New playlist “\(artist.name)”"), systemImage: "plus")
                    }
                    ForEach(app.editablePlaylists, id: \.uri) { playlist in
                        Button { go(playlist) } label: {
                            CollectionRow(collection: playlist).foregroundStyle(p.text)
                        }
                    }
                }
                .disabled(shelves.isEmpty)
            }
            .navigationTitle(String(localized: "Add the whole discography to a playlist"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(String(localized: "Cancel")) { dismiss() }
                }
            }
        }
    }

    private func go(_ target: MusicList?) {
        app.addDiscography(artist, shelves: shelves, to: target)
        dismiss()
    }
}

/// The account's profile: its picture and name, the public playlists it
/// made, which are what others see, and the artists it follows.
struct ProfileView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p

    var body: some View {
        let profile = app.profile
        let playlists = app.profilePlaylists
        List {
            Section {
                VStack(spacing: 8) {
                    Cover(url: profile?.imageUrl ?? app.userImage, size: 140, round: true)
                    Text(profile?.name ?? "").font(.title2.bold())
                    let counts: [String] = [String?](arrayLiteral:
                        playlists.count == 1 ? String(localized: "1 public playlist") : String(localized: "\(playlists.count) public playlists"),
                        profile?.followers.map(followersText),
                        profile.map { String(localized: "\($0.following.count) following") }
                    ).compactMap { $0 }
                    Text(counts.joined(separator: " · ")).font(.footnote).foregroundStyle(p.muted)
                    Text(String(localized: "Spotify lets only its own apps change your name and picture."))
                        .font(.footnote).foregroundStyle(p.muted).multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)

                SectionHeading(title: String(localized: "Playlists"))
                if playlists.isEmpty {
                    Text(String(localized: "No public playlists yet.")).foregroundStyle(p.muted)
                }
                ForEach(Array(playlists.enumerated()), id: \.offset) { _, playlist in
                    CollectionRow(collection: playlist).onTapGesture { app.open(playlist) }
                }

                if let profile {
                    if !profile.following.isEmpty {
                        SectionHeading(title: String(localized: "Artists you follow"))
                        ForEach(Array(profile.following.enumerated()), id: \.offset) { _, artist in
                            HStack(spacing: 12) {
                                Cover(url: app.artistPicture(artist), size: 56, round: true)
                                Text(artist.name).lineLimit(1)
                                Spacer()
                            }
                            .contentShape(Rectangle())
                            .onTapGesture { app.open(artist) }
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(p.background)
        .navigationTitle(String(localized: "Your profile"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.background, for: .navigationBar)
    }
}
