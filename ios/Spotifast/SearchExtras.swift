import SwiftUI

// ----- Web API calls for artists, the profile and genres -----

/// An artist's followers and picture, read when their page opens.
struct ArtistInfo: Equatable {
    var followers: Int?
    var imageUrl: String?
}

/// The account's page: who it is, and the artists it follows.
struct Profile {
    var name: String
    var imageUrl: String?
    var followers: Int?
    var following: [MusicList]
}

private struct NoGenres: Error {}

/// A genre and how many songs have it.
struct GenreCount: Hashable {
    let genre: String
    let count: Int
}

extension Spotify {
    /// The artists the account follows, at most `max`, page by page.
    static func followedArtists(max: Int = 500) async throws -> [MusicList] {
        var artists: [MusicList] = []
        var next: String? = "/me/following?type=artist&limit=50"
        while let url = next, artists.count < max {
            guard let page = try await get(url).object("artists") else { break }
            artists += page.objects("items").map(parseArtist)
            next = page.string("next")
        }
        return artists
    }

    /// An artist's followers and picture.
    static func artistInfo(_ id: String) async throws -> ArtistInfo {
        let o = try await get("/artists/\(id)")
        let followers = (o.object("followers")?["total"] as? NSNumber)?.intValue
        return ArtistInfo(followers: followers, imageUrl: imageUrl(o.objects("images")))
    }

    /// An artist's genres; Spotify may leave them empty. An answer without
    /// them at all is not having none, so it throws and is asked again later.
    static func artistGenres(_ uri: String) async throws -> [String] {
        let id = uri.replacingOccurrences(of: "spotify:artist:", with: "")
        let o = try await get("/artists/\(id)")
        guard let list = o["genres"] as? [String] else { throw NoGenres() }
        return list
    }
}

// ----- Search filters -----

/// Words that mark another take of a song or album: live, remastered, deluxe, and the like.
private let versionPattern = #"\b(live|ao vivo|en vivo|remaster(ed)?|remasterizad[oa]|deluxe|edition|edição|version|versão|acoustic|ac[uú]stico|demo|karaoke|instrumental)\b"#

func isOtherVersion(_ name: String) -> Bool {
    name.range(of: versionPattern, options: [.regularExpression, .caseInsensitive]) != nil
}

extension AppModel {
    var searchFiltersActive: Bool {
        !searchYears.trimmingCharacters(in: .whitespaces).isEmpty
            || !searchGenre.trimmingCharacters(in: .whitespaces).isEmpty || searchHideVersions
    }

    /// The search text with Spotify's own filters for years and a genre.
    func searchQueryWithFilters(_ text: String) -> String {
        var q = text.trimmingCharacters(in: .whitespaces)
        let years = searchYears.replacingOccurrences(of: " ", with: "")
        if years.range(of: #"^\d{4}(-\d{4})?$"#, options: .regularExpression) != nil { q += " year:\(years)" }
        let genre = searchGenre.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "\"", with: "")
        if !genre.isEmpty { q += " genre:\"\(genre)\"" }
        return q
    }

    /// The search results as shown: one edition of songs Spotify has twice,
    /// explicit songs left out when they never play, and other takes left
    /// out when asked.
    var shownResults: SearchResults {
        var r = results
        let edition: Edition = onlyExplicitEdition ? .explicit : .both
        r.songs = keepEdition(r.songs.filter { !(skipExplicit && $0.explicit) }, edition)
        if edition != .both {
            // Search finds the explicit edition of a record first, so the first of two alike stays.
            var seen = Set<String>()
            r.albums = r.albums.filter {
                seen.insert("\($0.name.trimmingCharacters(in: .whitespaces).lowercased())|\($0.releaseDate ?? "")|\($0.total)").inserted
            }
        }
        if searchHideVersions {
            r.songs = r.songs.filter { !isOtherVersion($0.name) && !isOtherVersion($0.album) }
            r.albums = r.albums.filter { !isOtherVersion($0.name) && $0.group != "compilation" }
        }
        return r
    }

    /// The genres known so far, most common first, for the search's genre suggestions.
    var knownGenres: [String] {
        var count: [String: Int] = [:]
        for list in genres.values { for genre in list { count[genre, default: 0] += 1 } }
        return count.sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }.map(\.key)
    }
}

/// Years, a genre, and leaving out live, remastered and deluxe takes.
struct SearchFiltersView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @State private var open = false

    private let decades = [2020, 2010, 2000, 1990, 1980, 1970, 1960, 1950]

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Button { open.toggle() } label: {
                Label(String(localized: "Filters"), systemImage: "slider.horizontal.3").font(.subheadline)
                    .padding(.horizontal, 14).padding(.vertical, 7)
                    .background(app.searchFiltersActive ? p.raised : Color.clear, in: Capsule())
                    .overlay(Capsule().stroke(p.track, lineWidth: app.searchFiltersActive ? 0 : 1))
                    .foregroundStyle(p.text)
            }
            .buttonStyle(.plain)
            if open {
                HStack(spacing: 8) {
                    TextField(String(localized: "Years"), text: Binding(get: { app.searchYears }, set: { value in
                        app.searchYears = String(value.filter { $0.isNumber || $0 == "-" }.prefix(9))
                        app.search(app.query)
                    }), prompt: Text(verbatim: "1990-1999"))
                    .keyboardType(.numbersAndPunctuation)
                    .autocorrectionDisabled()
                    .padding(10)
                    .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                    Menu {
                        Button(String(localized: "Any year")) { setYears("") }
                        ForEach(decades, id: \.self) { decade in
                            Button(String(localized: "\(String(decade))s")) { setYears("\(decade)-\(decade + 9)") }
                        }
                    } label: {
                        Image(systemName: "calendar").padding(10)
                    }
                }
                HStack(spacing: 8) {
                    TextField(String(localized: "Genre"), text: Binding(get: { app.searchGenre }, set: { value in
                        app.searchGenre = String(value.prefix(40))
                        app.search(app.query)
                    }))
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(10)
                    .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                    let known = app.knownGenres
                    if !known.isEmpty {
                        Menu {
                            Button(String(localized: "Any genre")) { setGenre("") }
                            ForEach(Array(known.prefix(40)), id: \.self) { genre in
                                Button(genre) { setGenre(genre) }
                            }
                        } label: {
                            Image(systemName: "guitars").padding(10)
                        }
                    }
                }
                Toggle(String(localized: "Leave out live, remastered and deluxe"), isOn: $app.searchHideVersions)
            }
        }
    }

    private func setYears(_ years: String) {
        app.searchYears = years
        app.search(app.query)
    }

    private func setGenre(_ genre: String) {
        app.searchGenre = genre
        app.search(app.query)
    }
}

// ----- Genres -----

extension AppModel {
    /// Asks Spotify for the genres of the artists in `uris` not known yet, a
    /// few at a time, keeping each answer as it comes. Stops at the first
    /// refusal (Spotify's rate limit), to learn the rest another time.
    func learnGenres(_ uris: [String], onProgress: @MainActor (Int, Int) -> Void = { _, _ in }) async throws {
        var seen = Set<String>()
        let missing = uris.filter { $0.hasPrefix("spotify:artist:") && genres[$0] == nil && seen.insert($0).inserted }
        var start = 0
        while start < missing.count {
            try Task.checkCancellation()
            onProgress(start, missing.count)
            let batch = Array(missing[start..<min(start + 5, missing.count)])
            let answers = await withTaskGroup(of: (String, [String]?).self, returning: [(String, [String]?)].self) { group in
                for uri in batch {
                    group.addTask {
                        let list = try? await Spotify.artistGenres(uri)
                        return (uri, list)
                    }
                }
                var out: [(String, [String]?)] = []
                for await answer in group { out.append(answer) }
                return out
            }
            var found = genres
            for (uri, list) in answers { if let list { found[uri] = list } }
            genres = found
            if answers.contains(where: { $0.1 == nil }) { break }
            start += 5
        }
    }

    /// A song's genre: its first artist's first one that is known.
    func genre(of song: Song) -> String? {
        for uri in song.artistUris { if let first = genres[uri]?.first { return first } }
        return nil
    }

    /// Plays `shown` with the songs of one genre kept together: the genres in
    /// a random order, each with its songs in Spotifast's own shuffle; songs
    /// without a genre go last.
    func playByGenre(_ shown: [Song]) {
        runBusy(String(localized: "Reading genres…")) { [weak self] in
            guard let self else { return }
            try await self.learnGenres(shown.compactMap { $0.artistUris.first }) { done, total in
                self.busy = String(localized: "Reading genres \(done) of \(total)…")
            }
            let last = lastPlays(self.playLog.plays)
            let playable = shown.filter { $0.playable && !self.isBlocked($0) }
            var byGenre: [String: [Song]] = [:]
            var none: [Song] = []
            for song in playable {
                if let g = self.genre(of: song) { byGenre[g, default: []].append(song) } else { none.append(song) }
            }
            var order: [Song] = []
            for key in byGenre.keys.shuffled() { order += smartShuffle(byGenre[key] ?? [], lastPlayed: last) }
            order += smartShuffle(none, lastPlayed: last)
            self.playList(order, from: 0)
        }
    }

    /// Gathers the library's songs and their genres, then offers the genres
    /// to pick one from (`genrePool` set).
    func prepareGenreShuffle() {
        let chosen = ([liked] + playlists + albums).filter { $0.kind != .show && $0.kind != .history }
        runBusy(String(localized: "Gathering songs…")) { [weak self] in
            guard let self else { return }
            var all: [Song] = []
            for (i, c) in chosen.enumerated() {
                try Task.checkCancellation()
                self.busy = String(localized: "Gathering songs \(i + 1) of \(chosen.count)…")
                if let read = self.songs[c.uri] {
                    all += read
                } else if let read = try? await Spotify.allSongs(c) {
                    all += read
                }
            }
            var seen = Set<String>()
            all = all.filter { !$0.isEpisode && seen.insert($0.uri).inserted }
            self.busy = String(localized: "Reading genres…")
            try await self.learnGenres(all.compactMap { $0.artistUris.first }) { done, total in
                self.busy = String(localized: "Reading genres \(done) of \(total)…")
            }
            self.genrePool = all
        }
    }

    /// The genres of `songs` with how many songs each has, most first.
    func genreCounts(_ songs: [Song]) -> [GenreCount] {
        var count: [String: Int] = [:]
        for song in songs { if let g = genre(of: song) { count[g, default: 0] += 1 } }
        return count.sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }
            .map { GenreCount(genre: $0.key, count: $0.value) }
    }

    /// Shuffles the gathered songs of one genre.
    func shuffleGenre(_ genre: String) {
        let picked = (genrePool ?? []).filter { self.genre(of: $0) == genre }
        genrePool = nil
        playList(picked, from: nil, shuffle: true)
    }

    // ----- Stats extras -----

    /// Makes a playlist of the top songs of the period on screen.
    func saveTopAsPlaylist() {
        let period = statsPeriod
        let top = (stats[period]?.songs ?? []).map(\.song.uri).filter { $0.hasPrefix("spotify:track:") }
        guard !top.isEmpty else { return }
        let date = Date().formatted(date: .abbreviated, time: .omitted)
        let name = String(localized: "My top · \(period.label) · \(date)")
        createPlaylist(name: name, description: String(localized: "Your most played songs, made by Spotifast"), isPublic: false, uris: top) { [weak self] created in
            self?.showNotice(String(localized: "Made \(created.name)"))
        }
    }

    /// How many times each song was played, by URI, from the play log.
    func playCounts() -> [String: Int] {
        var count: [String: Int] = [:]
        for play in playLog.plays { count[play.uri, default: 0] += 1 }
        return count
    }
}

/// Picks one genre of the gathered library songs to shuffle.
struct GenrePickerSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let counts = app.genreCounts(app.genrePool ?? [])
        NavigationStack {
            List {
                if counts.isEmpty {
                    Text(String(localized: "Spotify gave no genres for these artists.")).foregroundStyle(p.muted)
                }
                ForEach(counts, id: \.genre) { item in
                    Button {
                        app.shuffleGenre(item.genre)
                        dismiss()
                    } label: {
                        HStack {
                            Text(item.genre).foregroundStyle(p.text)
                            Spacer()
                            Text(item.count == 1 ? String(localized: "1 song") : String(localized: "\(item.count) songs"))
                                .font(.footnote).foregroundStyle(p.muted)
                        }
                    }
                }
            }
            .navigationTitle(String(localized: "Shuffle by genre"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(String(localized: "Cancel")) {
                        app.genrePool = nil
                        dismiss()
                    }
                }
            }
        }
    }
}
