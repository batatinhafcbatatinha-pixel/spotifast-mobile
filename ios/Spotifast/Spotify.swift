import Foundation

/// The Web API calls the interface makes, through the Rust core.
enum Spotify {
    static func get(_ path: String) async throws -> JSON {
        let text = try await background { try Core.api("GET", path) }
        return parseJSON(text)
    }

    /// Follows `next` links until `max` items have been read.
    static func pages(_ first: String, max: Int = 10_000) async throws -> [JSON] {
        var items: [JSON] = []
        var next: String? = first
        while let url = next, items.count < max {
            let page = try await get(url)
            items += page.objects("items")
            next = page.string("next")
        }
        return items
    }

    static func me() async throws -> JSON { try await get("/me") }

    static func myPlaylists() async throws -> [MusicList] {
        var seen = Set<String>()
        // Spotify can list one playlist twice across pages; show it once.
        let unique = try await pages("/me/playlists?limit=50").map(parsePlaylist).filter { seen.insert($0.uri).inserted }
        return unique.enumerated().map { i, playlist in
            var p = playlist
            p.order = i
            return p
        }
    }

    static func savedAlbums() async throws -> [MusicList] {
        var seen = Set<String>()
        return try await pages("/me/albums?limit=50", max: 500).enumerated().compactMap { i, saved in
            guard let o = saved.object("album") else { return nil }
            var album = parseAlbum(o)
            album.order = i
            album.addedAt = saved.string("added_at")
            return seen.insert(album.uri).inserted ? album : nil
        }
    }

    /// Entries that carry the song with the time it was added, numbered from `start`.
    static func saved(_ entries: [JSON], start: Int = 0) -> [Song] {
        let songs: [Song] = entries.compactMap { entry in
            // The current API names the song `item`; older answers say `track`.
            guard let o = entry.object("item") ?? entry.object("track"), var song = parseSong(o) else { return nil }
            song.addedAt = entry.string("added_at")
            return song
        }
        return songs.enumerated().map { i, song in
            var s = song
            s.order = start + i
            return s
        }
    }

    /// The last 50 plays, all the history Spotify keeps for apps: each one,
    /// and when each playlist or album was last played from, by URI.
    static func recentlyPlayed() async throws -> (plays: [Play], contexts: [String: String]) {
        let items = try await get("/me/player/recently-played?limit=50").objects("items")
        var played: [String: String] = [:]
        for play in items {
            guard let uri = play.object("context")?.string("uri") else { continue }
            let at = play.text("played_at")
            if at > (played[uri] ?? "") { played[uri] = at }
        }
        return (items.compactMap(Play.fromRecent), played)
    }

    /// Spotify's ranking of the account's artists over `range` (`short_term` and so on).
    static func topArtists(_ range: String) async throws -> [MusicList] {
        try await get("/me/top/artists?time_range=\(range)&limit=50").objects("items").map(parseArtist)
    }

    /// Spotify's ranking of the account's songs over `range`, each with its album.
    static func topSongs(_ range: String) async throws -> [(Song, MusicList?)] {
        try await get("/me/top/tracks?time_range=\(range)&limit=50").objects("items").compactMap { track in
            parseSong(track).map { ($0, track.object("album").map(parseAlbum)) }
        }
    }

    static func albumSongs(_ id: String) async throws -> [Song] {
        let album = try await get("/albums/\(id)")
        let cover = imageUrl(album.objects("images"))
        var items = album.object("tracks")?.objects("items") ?? []
        if let next = album.object("tracks")?.string("next") { items += try await pages(next) }
        return items.compactMap { o -> Song? in
            guard var song = parseSong(o, albumImage: cover) else { return nil }
            song.album = album.text("name")
            song.releaseDate = album.string("release_date")
            return song
        }.enumerated().map { i, song in
            var s = song
            s.order = i
            return s
        }
    }

    static func artistTopSongs(_ id: String) async throws -> [Song] {
        try await get("/artists/\(id)/top-tracks").objects("tracks").compactMap { parseSong($0) }
            .enumerated().map { i, song in
                var s = song
                s.order = i
                return s
            }
    }

    static func search(_ query: String) async throws -> SearchResults {
        let q = query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed.subtracting(CharacterSet(charactersIn: "&+=?"))) ?? query
        let o = try await get("/search?q=\(q)&type=track,album,artist,playlist&limit=10")
        return SearchResults(
            songs: o.object("tracks")?.objects("items").compactMap { parseSong($0) } ?? [],
            albums: o.object("albums")?.objects("items").map(parseAlbum) ?? [],
            artists: o.object("artists")?.objects("items").map(parseArtist) ?? [],
            playlists: o.object("playlists")?.objects("items").map(parsePlaylist) ?? []
        )
    }

    /// The songs of `collection`, page by page: `onPage` gets every song read
    /// so far and the total, so a long playlist shows its first songs at once.
    /// A playlist whose version has not changed comes from the phone without
    /// asking Spotify; Liked Songs is checked with its first page alone.
    static func streamSongs(_ collection: MusicList, onPage: @MainActor ([Song], Int) -> Void) async throws {
        let first: String
        switch collection.kind {
        case .playlist: first = "/playlists/\(collection.spotifyId)/items?limit=100&additional_types=track,episode"
        case .liked: first = "/me/tracks?limit=50"
        case .album:
            let all = try await albumSongs(collection.spotifyId)
            await onPage(all, all.count)
            return
        case .artist:
            let all = try await artistTopSongs(collection.spotifyId)
            await onPage(all, all.count)
            return
        case .show:
            let all = try await showEpisodes(collection)
            await onPage(all, all.count)
            return
        case .history, .folder, .special:
            await onPage([], 0)
            return
        }
        let key = collection.kind == .liked ? likedKey : collection.spotifyId
        let kept = await Task.detached { SongStore.get(key) }.value
        // A playlist whose version is the kept one's has the kept songs; one
        // listed without a version uses them for as long as the API cache would.
        if let kept, collection.kind == .playlist,
           kept.version == collection.snapshot
            || (collection.snapshot == nil && Date().timeIntervalSince1970 - kept.saved < unversionedSeconds) {
            await onPage(kept.songs, kept.songs.count)
            return
        }
        let page: JSON
        do {
            page = try await get(first)
        } catch {
            // Refused or offline: the songs as last read beat none.
            guard let kept else { throw error }
            await onPage(kept.songs, kept.songs.count)
            return
        }
        let items = page.objects("items")
        let total = page.int("total") > 0 ? page.int("total") : items.count
        // Liked Songs has no version: the newest save and the count stand in.
        let version: String?
        if collection.kind == .liked {
            let newest = items.first
            let uri = (newest?.object("track") ?? newest?.object("item"))?.text("uri") ?? ""
            version = "\(total)|\(newest?.text("added_at") ?? "")|\(uri)"
        } else {
            version = collection.snapshot
        }
        if let kept, let version, kept.version == version {
            await onPage(kept.songs, kept.songs.count)
            return
        }
        var read = saved(items)
        await onPage(read, total)
        var next = page.string("next")
        while let url = next {
            let more = try await get(url)
            read += saved(more.objects("items"), start: read.count)
            await onPage(read, total)
            next = more.string("next")
        }
        let songs = read
        await Task.detached { SongStore.put(key, version: version ?? "", songs: songs) }.value
    }

    /// Every song of a playlist or of Liked Songs, kept ones when still current.
    static func allSongs(_ collection: MusicList) async throws -> [Song] {
        let box = Collected()
        try await streamSongs(collection) { read, _ in box.songs = read }
        return box.songs
    }

    private final class Collected: @unchecked Sendable { var songs: [Song] = [] }

    static let likedKey = "liked"
    /// How long the songs of a playlist listed without a version are trusted.
    private static let unversionedSeconds: Double = 15 * 60

    // ----- Changes -----

    /// A change the app makes; the kept songs it touches are dropped.
    @discardableResult
    static func send(_ method: String, _ path: String, body: String? = nil) async throws -> JSON {
        let text = try await background { try Core.api(method, path, body: body) }
        if let range = path.range(of: #"^/playlists/[A-Za-z0-9]+/items"#, options: .regularExpression) {
            let id = path[range].dropFirst("/playlists/".count).prefix { $0 != "/" }
            SongStore.drop(String(id))
        }
        if path.hasPrefix("/me/library") || path.hasPrefix("/me/tracks") { SongStore.drop(likedKey) }
        return parseJSON(text)
    }

    private static func json(_ object: Any) -> String {
        (try? JSONSerialization.data(withJSONObject: object)).map { String(decoding: $0, as: UTF8.self) } ?? "{}"
    }

    static func createPlaylist(name: String, description: String, isPublic: Bool) async throws -> MusicList {
        var created = parsePlaylist(try await send("POST", "/me/playlists",
                                                    body: json(["name": name, "description": description, "public": isPublic])))
        created.canEdit = true
        return created
    }

    static func updatePlaylist(_ id: String, name: String?, description: String?, isPublic: Bool?) async throws {
        var body: [String: Any] = [:]
        if let name { body["name"] = name }
        if let description { body["description"] = description }
        if let isPublic { body["public"] = isPublic }
        try await send("PUT", "/playlists/\(id)", body: json(body))
    }

    /// Saves to or removes from the library: songs, albums, playlists, shows, artists.
    static func saveToLibrary(_ uris: [String], save: Bool) async throws {
        for start in stride(from: 0, to: uris.count, by: 40) {
            let chunk = uris[start..<min(start + 40, uris.count)].joined(separator: ",")
            let list = chunk.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? chunk
            try await send(save ? "PUT" : "DELETE", "/me/library?uris=\(list)")
        }
    }

    /// Which of `uris` are saved in the library.
    static func inLibrary(_ uris: [String]) async throws -> [Bool] {
        guard !uris.isEmpty else { return [] }
        let list = uris.joined(separator: ",").addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        let text = try await background { try Core.api("GET", "/me/library/contains?uris=\(list)") }
        return ((try? JSONSerialization.jsonObject(with: Data(text.utf8))) as? [Bool]) ?? []
    }

    /// Adds `uris` to the playlist's end.
    static func addSongs(_ id: String, _ uris: [String]) async throws {
        for start in stride(from: 0, to: uris.count, by: 100) {
            try await send("POST", "/playlists/\(id)/items", body: json(["uris": Array(uris[start..<min(start + 100, uris.count)])]))
        }
    }

    /// Removes every copy of each of `uris` from the playlist.
    static func removeSongs(_ id: String, _ uris: [String]) async throws {
        var seen = Set<String>()
        let distinct = uris.filter { seen.insert($0).inserted }
        for start in stride(from: 0, to: distinct.count, by: 100) {
            let items = distinct[start..<min(start + 100, distinct.count)].map { ["uri": $0] }
            try await send("DELETE", "/playlists/\(id)/items", body: json(["items": items]))
        }
    }

    // ----- More to browse -----

    /// The whole library over the playback session, or nil when it cannot be read.
    static func rootlist() async -> [MusicList]? {
        guard let text = try? await background({ try Core.library() }) else { return nil }
        return parseJSON(text).objects("items").map(parsePlaylist)
    }

    static func savedShows() async throws -> [MusicList] {
        var seen = Set<String>()
        return try await pages("/me/shows?limit=50", max: 500).enumerated().compactMap { i, saved in
            guard let o = saved.object("show") else { return nil }
            var show = parseShow(o)
            show.order = i
            show.addedAt = saved.string("added_at")
            return seen.insert(show.uri).inserted ? show : nil
        }
    }

    /// A podcast's episodes, newest first, each with the show's name as its artist.
    static func showEpisodes(_ show: MusicList) async throws -> [Song] {
        try await pages("/shows/\(show.spotifyId)/episodes?limit=50", max: 1_000).compactMap { o -> Song? in
            guard var episode = parseSong(o, albumImage: show.imageUrl) else { return nil }
            episode.album = show.name
            return episode
        }.enumerated().map { i, episode in
            var e = episode
            e.order = i
            return e
        }
    }

    /// Every release of an artist: albums, singles, compilations and
    /// appearances. The playback session gives them all in one answer and
    /// spends none of the Client ID's Web API limit; the Web API's pages
    /// are the fallback while playback is not connected.
    static func artistReleases(_ id: String) async throws -> [MusicList] {
        var seen = Set<String>()
        let first = "/artists/\(id)/albums?include_groups=album,single,compilation,appears_on&limit=50"
        let fromSession = try? await background { try Core.session("releases", first) }
        let items: [JSON]
        if let fromSession {
            items = parseJSON(fromSession).objects("items")
        } else {
            items = try await pages(first, max: 300)
        }
        return items.map(parseAlbum).filter { seen.insert($0.uri).inserted }
    }

    static func artist(_ id: String) async throws -> MusicList { parseArtist(try await get("/artists/\(id)")) }

    static func album(_ id: String) async throws -> MusicList { parseAlbum(try await get("/albums/\(id)")) }

    /// The phones, speakers and computers Spotify Connect sees.
    static func devices() async throws -> [JSON] { try await get("/me/player/devices").objects("devices") }

    static func transfer(to deviceId: String) async throws {
        try await send("PUT", "/me/player", body: json(["device_ids": [deviceId], "play": true]))
    }

    /// What plays next, as Spotify has it.
    static func queue() async throws -> [Song] {
        try await get("/me/player/queue").objects("queue").compactMap { parseSong($0) }
    }

    /// Looks a song up by title and artist, for an imported playlist.
    static func find(_ track: ImportedTrack) async throws -> Song? {
        let text = track.artist.isEmpty ? track.title : "track:\(track.title) artist:\(track.artist)"
        let q = text.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? text
        return try await get("/search?q=\(q)&type=track&limit=1").object("tracks")?.objects("items").compactMap { parseSong($0) }.first
    }
}
