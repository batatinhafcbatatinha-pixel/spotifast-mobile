import SwiftUI

extension AppModel {
    /// Playlists, albums and podcasts in the library, latest played first.
    var homeRecent: [MusicList] {
        let all = (playlists + albums + shows).filter { played[$0.uri] != nil }
        return Array(all.sorted { (played[$0.uri] ?? "") > (played[$1.uri] ?? "") }.prefix(12))
    }

    /// Spotify's own playlists the account saved: its mixes, Discover Weekly and the like.
    var homeMadeForYou: [MusicList] { playlists.filter { $0.ownerId == "spotify" } }

    /// The playlists the account made.
    var homePlaylists: [MusicList] { Array(playlists.filter { $0.ownedBy(userId) }.prefix(20)) }

    /// Reads the account's favourite artists lately, once a session unless `force`.
    func loadHome(force: Bool = false) {
        guard homeArtists.isEmpty || force else { return }
        Task {
            if let top = try? await Spotify.topArtists("short_term") { homeArtists = Array(top.prefix(20)) }
        }
    }
}

/// The first page: what was played lately, Spotify's mixes the account
/// saved, its favourite artists lately and its playlists, each a row of covers.
struct HomeView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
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
                    .padding(.horizontal, 16)
                }
                shelf(String(localized: "Recently played"), app.homeRecent)
                shelf(String(localized: "Made for you"), app.homeMadeForYou)
                shelf(String(localized: "Your top artists"), app.homeArtists)
                shelf(String(localized: "Your playlists"), app.homePlaylists)
                if app.libraryLoading && app.playlists.isEmpty {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .padding(.vertical, 8)
        }
        .background(p.background)
        .navigationTitle(greeting)
        .toolbarBackground(p.background, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { app.openProfile() } label: {
                    if app.userImage != nil {
                        Cover(url: app.userImage, size: 32, round: true)
                    } else {
                        Image(systemName: "person.crop.circle").font(.title3)
                    }
                }
                .accessibilityLabel(String(localized: "Your profile"))
            }
        }
        .refreshable {
            app.loadLibrary()
            app.loadHome(force: true)
        }
        .task { app.loadHome() }
    }

    private var greeting: String {
        switch Calendar.current.component(.hour, from: Date()) {
        case 5...11: String(localized: "Good morning")
        case 12...17: String(localized: "Good afternoon")
        default: String(localized: "Good evening")
        }
    }

    @ViewBuilder
    private func shelf(_ title: String, _ items: [MusicList]) -> some View {
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text(title).font(.title3.bold()).padding(.horizontal, 16)
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(alignment: .top, spacing: 12) {
                        ForEach(Array(items.enumerated()), id: \.offset) { _, c in
                            HomeCard(collection: c, imageUrl: c.kind == .artist ? app.artistPicture(c) : c.imageUrl)
                                .onTapGesture { app.open(c) }
                        }
                    }
                    .padding(.horizontal, 16)
                }
            }
        }
    }
}

private struct HomeCard: View {
    @Environment(\.palette) private var p
    let collection: MusicList
    let imageUrl: String?

    var body: some View {
        let round = collection.kind == .artist
        VStack(alignment: round ? .center : .leading, spacing: 6) {
            Cover(url: imageUrl, size: 140, round: round, liked: collection.kind == .liked)
            Text(collection.name)
                .font(.subheadline)
                .lineLimit(2)
                .multilineTextAlignment(round ? .center : .leading)
                .frame(width: 140, alignment: round ? .center : .leading)
        }
        .frame(width: 140)
        .contentShape(Rectangle())
    }
}
