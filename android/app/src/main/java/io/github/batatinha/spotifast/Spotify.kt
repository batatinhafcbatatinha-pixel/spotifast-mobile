package io.github.batatinha.spotifast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Where each page after the first starts, for [total] entries read [limit] at a time. */
fun remainingOffsets(entriesRead: Int, total: Int, limit: Int): List<Int> =
    if (entriesRead <= 0) emptyList() else (entriesRead until total step limit).toList()

data class RecentlyPlayed(val plays: List<Play>, val contexts: Map<String, String>)

/** The Web API calls the interface makes, through the Rust core. */
object Spotify {
    private suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) {
        JSONObject(Native.api("GET", path, null))
    }

    /** Follows `next` links until [max] items have been read. */
    private suspend fun pages(first: String, max: Int = 10_000): List<JSONObject> {
        val items = mutableListOf<JSONObject>()
        var next: String? = first
        while (next != null && items.size < max) {
            val page = get(next)
            items += page.optJSONArray("items").objects()
            next = page.optStringOrNull("next")
        }
        return items
    }

    private suspend fun send(method: String, path: String, body: String? = null): JSONObject =
        withContext(Dispatchers.IO) { JSONObject(Native.api(method, path, body)) }.also {
            // The app changed these songs itself: the kept copy is out of date.
            Regex("^/playlists/([A-Za-z0-9]+)/items").find(path)?.let { m -> SongStore.drop(m.groupValues[1]) }
            if (path.startsWith("/me/library") || path.startsWith("/me/tracks")) SongStore.drop(LIKED_KEY)
        }

    suspend fun me(): JSONObject = get("/me")

    /** The artists the account follows, at most [max]. */
    suspend fun followedArtists(max: Int = 200): List<Collection> {
        val artists = mutableListOf<Collection>()
        var next: String? = "/me/following?type=artist&limit=50"
        while (next != null && artists.size < max) {
            val page = get(next).optJSONObject("artists") ?: break
            artists += page.optJSONArray("items").objects().map(::parseArtist)
            next = page.optStringOrNull("next")
        }
        return artists
    }

    suspend fun artist(id: String): Collection = parseArtist(get("/artists/$id"))

    /** Whether each of [uris] is in the library: saved, liked or followed. */
    suspend fun inLibrary(uris: List<String>): List<Boolean> {
        val list = URLEncoder.encode(uris.joinToString(","), "UTF-8")
        val answer = withContext(Dispatchers.IO) { JSONArray(Native.api("GET", "/me/library/contains?uris=$list", null)) }
        return (0 until answer.length()).map { answer.optBoolean(it) }
    }

    /**
     * An artist's releases in [group], newest first. The playback session
     * gives them all in one answer and spends none of the Client ID's Web
     * API limit, which a big artist's tabs used to drain (10 a page, up to
     * 30 pages each). The Web API is the fallback when playback is not
     * connected: after its first page the rest are asked for a few at a time.
     */
    suspend fun artistReleases(id: String, group: ReleaseGroup): List<Collection> {
        val first = "/artists/$id/albums?include_groups=${group.groups}&limit=$RELEASES_PAGE"
        val fromSession = withContext(Dispatchers.IO) { runCatching { JSONObject(Native.session("releases", first)) }.getOrNull() }
        val page = fromSession ?: get(first)
        val items = page.optJSONArray("items").objects().toMutableList()
        val total = page.optInt("total", items.size).coerceAtMost(MAX_RELEASES)
        val offsets = remainingOffsets(items.size, total, RELEASES_PAGE)
        for (batch in offsets.chunked(PARALLEL_PAGES)) {
            val pages = coroutineScope { batch.map { offset -> async { get("$first&offset=$offset") } }.awaitAll() }
            pages.forEach { items += it.optJSONArray("items").objects() }
        }
        return Editions.releases(items.map(::parseAlbum), edition) { album -> runCatching { albumIsExplicit(album.id) }.getOrNull() }
            .sortedByDescending { it.releaseDate ?: "" }
            .mapIndexed { i, album -> album.copy(order = i) }
    }

    /**
     * Which edition to show of a record or song Spotify has both explicit
     * and clean: the app's choice, set by the view model.
     */
    @Volatile
    var edition: Edition = Edition.Both

    /** Whether any song of album [id] is explicit; the album answer is kept for a day. */
    private suspend fun albumIsExplicit(id: String): Boolean =
        get("/albums/$id").optJSONObject("tracks")?.optJSONArray("items").objects().any { it.optBoolean("explicit") }

    /** An artist's latest albums and singles, the first page Spotify gives. */
    suspend fun newestReleases(id: String): List<Collection> =
        get("/artists/$id/albums?include_groups=album,single&limit=$RELEASES_PAGE").optJSONArray("items").objects().map(::parseAlbum)

    private const val RELEASES_PAGE = 10
    private const val MAX_RELEASES = 300

    /** The whole library over the playback session, or null when it cannot be read. */
    suspend fun rootlist(): List<Collection>? = withContext(Dispatchers.IO) {
        runCatching {
            JSONObject(Native.library()).optJSONArray("items").objects().map(::parsePlaylist)
        }.getOrNull()
    }

    // ----- Playlist editing -----

    suspend fun createPlaylist(name: String, description: String, public: Boolean): Collection {
        val body = JSONObject().put("name", name).put("description", description).put("public", public)
        return parsePlaylist(send("POST", "/me/playlists", body.toString()))
    }

    suspend fun updatePlaylist(id: String, name: String?, description: String?, public: Boolean?) {
        val body = JSONObject()
        name?.let { body.put("name", it) }
        description?.let { body.put("description", it) }
        public?.let { body.put("public", it) }
        send("PUT", "/playlists/$id", body.toString())
    }

    /** [jpegBase64] is a JPEG of at most 256 KB, base64-encoded, as Spotify asks. */
    suspend fun uploadCover(id: String, jpegBase64: String) {
        send("PUT", "/playlists/$id/images", jpegBase64)
    }

    /** Saves to or removes from the library: songs, albums, playlists, artists. */
    suspend fun saveToLibrary(uris: List<String>, save: Boolean) {
        for (chunk in uris.chunked(LIBRARY_BATCH)) {
            val list = URLEncoder.encode(chunk.joinToString(","), "UTF-8")
            send(if (save) "PUT" else "DELETE", "/me/library?uris=$list")
        }
    }

    /** Adds [uris] to the playlist, at [position] or at the end. */
    suspend fun addSongs(id: String, uris: List<String>, position: Int? = null) {
        uris.chunked(ITEMS_BATCH).forEachIndexed { i, chunk ->
            val body = JSONObject().put("uris", JSONArray(chunk))
            position?.let { body.put("position", it + i * ITEMS_BATCH) }
            send("POST", "/playlists/$id/items", body.toString())
        }
    }

    /** Removes every copy of each of [uris] from the playlist. */
    suspend fun removeSongs(id: String, uris: List<String>) {
        for (chunk in uris.distinct().chunked(ITEMS_BATCH)) {
            val items = JSONArray()
            chunk.forEach { items.put(JSONObject().put("uri", it)) }
            send("DELETE", "/playlists/$id/items", JSONObject().put("items", items).toString())
        }
    }

    /** Spotify takes 100 songs per playlist write and 40 per library write. */
    private const val ITEMS_BATCH = 100
    private const val LIBRARY_BATCH = 40

    suspend fun myPlaylists(): List<Collection> =
        // Spotify can list one playlist twice across pages; show it once.
        pages("/me/playlists?limit=50").map(::parsePlaylist).distinctBy { it.uri }
            .mapIndexed { i, playlist -> playlist.copy(order = i) }

    suspend fun savedAlbums(): List<Collection> =
        pages("/me/albums?limit=50", max = 500).mapIndexedNotNull { i, saved ->
            saved.optJSONObject("album")?.let(::parseAlbum)
                ?.copy(order = i, addedAt = saved.optStringOrNull("added_at"))
        }.distinctBy { it.uri }

    suspend fun likedSongs(): List<Song> = allSongs(
        Collection(id = "", uri = "spotify:collection:tracks", name = "", subtitle = "", imageUrl = null, kind = Collection.Kind.Liked),
    )

    /** Every song of a playlist or of Liked Songs, kept ones when still current. */
    private suspend fun allSongs(collection: Collection): List<Song> {
        var all = emptyList<Song>()
        streamSongs(collection) { read, _ -> all = read }
        return all
    }

    /** Entries that carry the song with the time it was added, numbered from [start]. */
    private fun saved(entries: List<JSONObject>, start: Int = 0): List<Song> = entries.mapNotNull { entry ->
        // The current API names the song `item`; older answers say `track`.
        (entry.optJSONObject("item") ?: entry.optJSONObject("track"))
            ?.let { parseSong(it) }
            ?.copy(addedAt = entry.optStringOrNull("added_at"))
    }.mapIndexed { i, song -> song.copy(order = start + i) }

    /**
     * The songs of [collection], page by page: [onPage] gets every song read
     * so far and the total Spotify reports, so a long playlist shows its
     * first songs at once and fills in while it is browsed.
     */
    suspend fun streamSongs(collection: Collection, onPage: (songs: List<Song>, total: Int) -> Unit) {
        val first = when (collection.kind) {
            Collection.Kind.Playlist -> "/playlists/${collection.id}/items?limit=100&additional_types=track,episode"
            Collection.Kind.Liked -> "/me/tracks?limit=50"
            else -> {
                val all = songs(collection)
                onPage(all, all.size)
                return
            }
        }
        val key = if (collection.kind == Collection.Kind.Liked) LIKED_KEY else collection.id
        val kept = withContext(Dispatchers.IO) { SongStore.get(key) }
        // A playlist whose version is the kept one's has the kept songs; one
        // listed without a version uses them for as long as the API cache would.
        if (kept != null && collection.kind == Collection.Kind.Playlist &&
            (kept.version == collection.snapshot || (collection.snapshot == null && System.currentTimeMillis() - kept.savedAt < UNVERSIONED_MS))
        ) {
            onPage(kept.songs, kept.songs.size)
            return
        }
        val page = try {
            get(first)
        } catch (e: Exception) {
            // Refused or offline: the songs as last read beat none.
            if (kept == null) throw e
            onPage(kept.songs, kept.songs.size)
            return
        }
        val items = page.optJSONArray("items").objects()
        val total = page.optInt("total", items.size)
        // Liked Songs has no version: the newest save and the count stand in,
        // read from the first page (one call instead of all of them).
        val version = if (collection.kind == Collection.Kind.Liked) {
            val newest = items.firstOrNull()
            "$total|${newest?.optStringOrNull("added_at")}|${(newest?.optJSONObject("track") ?: newest?.optJSONObject("item"))?.optStringOrNull("uri")}"
        } else {
            collection.snapshot
        }
        if (kept != null && version != null && kept.version == version) {
            onPage(kept.songs, kept.songs.size)
            return
        }
        val read = mutableListOf<Song>()
        read += saved(items)
        onPage(read.toList(), total)
        if (page.optStringOrNull("next") == null) {
            keep(key, version, read)
            return
        }
        // The first page says how many there are, so the rest is asked for
        // a few pages at a time instead of one after another: 601 liked
        // songs took 13 round trips in a row (5.1 s on the emulator).
        val limit = page.optInt("limit", 50).coerceAtLeast(1)
        val offsets = remainingOffsets(entriesRead = page.optJSONArray("items")?.length() ?: 0, total = total, limit = limit)
        for (batch in offsets.chunked(PARALLEL_PAGES)) {
            val pages = coroutineScope {
                batch.map { offset -> async { get("$first&offset=$offset") } }.awaitAll()
            }
            pages.forEach { read += saved(it.optJSONArray("items").objects(), start = read.size) }
            onPage(read.toList(), total)
        }
        keep(key, version, read)
    }

    private suspend fun keep(key: String, version: String?, songs: List<Song>) {
        // Unversioned playlists are kept too, stamped with when they were read.
        withContext(Dispatchers.IO) { SongStore.put(key, version ?: "", songs) }
    }

    private const val LIKED_KEY = "liked"

    /** How long the songs of a playlist listed without a version are trusted, like the API cache. */
    private const val UNVERSIONED_MS = 15 * 60 * 1000L

    /** Pages fetched at once; few enough to stay well inside Spotify's rate limit. */
    private const val PARALLEL_PAGES = 4

    /**
     * The last 50 plays, all the history Spotify keeps for apps: each one,
     * and when each playlist, album or artist was last played from, by URI.
     */
    suspend fun recentlyPlayed(): RecentlyPlayed {
        val items = get("/me/player/recently-played?limit=50").optJSONArray("items").objects()
        val played = playedByContext(items)
        return RecentlyPlayed(items.mapNotNull(Play::fromRecent), played)
    }

    /** When each playlist, album or artist was last played from, by URI, among [plays]. */
    fun playedByContext(plays: List<JSONObject>): Map<String, String> {
        val played = mutableMapOf<String, String>()
        plays.forEach { play ->
            // A context played in Spotify's enhanced mode comes as
            // spotify:playlist:…?sessionId=…&mode=enhanced: the playlist is the part before "?".
            val uri = play.optJSONObject("context")?.optStringOrNull("uri")?.substringBefore('?') ?: return@forEach
            val at = play.optString("played_at")
            if (at > (played[uri] ?: "")) played[uri] = at
        }
        return played
    }

    /** Spotify's ranking of the account's artists over [range] (`short_term` and so on). */
    suspend fun topArtists(range: String): List<Collection> =
        get("/me/top/artists?time_range=$range&limit=50").optJSONArray("items").objects().map(::parseArtist)

    /** Spotify's ranking of the account's songs over [range], each with its album. */
    suspend fun topSongs(range: String): List<Pair<Song, Collection?>> =
        get("/me/top/tracks?time_range=$range&limit=50").optJSONArray("items").objects().mapNotNull { track ->
            parseSong(track)?.let { song -> song to track.optJSONObject("album")?.let(::parseAlbum) }
        }

    suspend fun albumSongs(id: String): List<Song> {
        val album = get("/albums/$id")
        val cover = album.optJSONArray("images").imageUrl()
        val first = album.optJSONObject("tracks")
        val songs = first?.optJSONArray("items").objects().toMutableList()
        first?.optStringOrNull("next")?.let { songs += pages(it) }
        return songs.mapNotNull {
            parseSong(it, cover)?.copy(album = album.optString("name"), releaseDate = album.optStringOrNull("release_date"))
        }.mapIndexed { i, song -> song.copy(order = i) }
    }

    suspend fun artistTopSongs(id: String): List<Song> =
        Editions.songs(get("/artists/$id/top-tracks").optJSONArray("tracks").objects().mapNotNull { parseSong(it) }, edition)
            .mapIndexed { i, song -> song.copy(order = i) }

    suspend fun search(query: String): SearchResults {
        val q = URLEncoder.encode(query, "UTF-8")
        val o = get("/search?q=$q&type=track,album,artist,playlist&limit=10")
        return SearchResults(
            songs = Editions.songs(o.optJSONObject("tracks")?.optJSONArray("items").objects().mapNotNull { parseSong(it) }, edition),
            // Search finds the explicit edition of a record first, so the first
            // of two alike stays: asking each album would cost ten more calls.
            albums = o.optJSONObject("albums")?.optJSONArray("items").objects().map(::parseAlbum).let { albums ->
                if (edition == Edition.Both) albums else albums.distinctBy { Triple(it.name.trim().lowercase(), it.releaseDate, it.total) }
            },
            artists = o.optJSONObject("artists")?.optJSONArray("items").objects().map(::parseArtist),
            playlists = o.optJSONObject("playlists")?.optJSONArray("items").objects().map(::parsePlaylist),
        )
    }

    suspend fun songs(collection: Collection): List<Song> = when (collection.kind) {
        Collection.Kind.Playlist, Collection.Kind.Liked -> allSongs(collection)
        Collection.Kind.Album -> albumSongs(collection.id)
        Collection.Kind.Artist -> artistTopSongs(collection.id)
        Collection.Kind.Profile -> emptyList()
        Collection.Kind.Show -> showEpisodes(collection)
        Collection.Kind.Local, Collection.Kind.Virtual, Collection.Kind.Folder -> emptyList()
    }

    suspend fun savedShows(): List<Collection> =
        pages("/me/shows?limit=50", max = 500).mapIndexedNotNull { i, saved ->
            saved.optJSONObject("show")?.let(::parseShow)?.copy(order = i, addedAt = saved.optStringOrNull("added_at"))
        }.distinctBy { it.uri }

    /** A podcast's episodes, newest first, each with the show's name as its artist. */
    suspend fun showEpisodes(show: Collection): List<Song> =
        pages("/shows/${show.id}/episodes?limit=50", max = 1_000).mapNotNull { parseSong(it, show.imageUrl) }
            .map { it.copy(artists = it.artists.ifEmpty { show.name }, album = show.name) }
            .mapIndexed { i, episode -> episode.copy(order = i) }

    /** The account's devices Spotify Connect knows: `{id, name, type, is_active}`. */
    suspend fun devices(): List<JSONObject> = get("/me/player/devices").optJSONArray("devices").objects()

    suspend fun transferTo(deviceId: String) {
        send("PUT", "/me/player", JSONObject().put("device_ids", JSONArray().put(deviceId)).put("play", true).toString())
    }

    /** What plays now and what is queued after it, as Spotify sees it. */
    suspend fun queue(): List<Song> {
        val o = get("/me/player/queue")
        return listOfNotNull(o.optJSONObject("currently_playing")?.let { parseSong(it) }) +
            o.optJSONArray("queue").objects().mapNotNull { parseSong(it) }
    }

    /** Moves the song at [from] to before the song now at [before]. */
    suspend fun moveSong(id: String, from: Int, before: Int) {
        val body = JSONObject().put("range_start", from).put("insert_before", before).put("range_length", 1)
        send("PUT", "/playlists/$id/items", body.toString())
    }

    /** Puts [uris] in the playlist in this order, in place of what it held. */
    suspend fun replaceSongs(id: String, uris: List<String>) {
        val chunks = uris.chunked(ITEMS_BATCH)
        send("PUT", "/playlists/$id/items", JSONObject().put("uris", JSONArray(chunks.firstOrNull().orEmpty())).toString())
        chunks.drop(1).forEach { chunk ->
            send("POST", "/playlists/$id/items", JSONObject().put("uris", JSONArray(chunk)).toString())
        }
    }

    /** Each artist's genres, by URI; Spotify may leave them empty. */
    suspend fun artistGenres(uri: String): List<String> {
        val id = uri.removePrefix("spotify:artist:")
        val artist = get("/artists/$id")
        // Read through the playback session (the Web API refused), it has no
        // genres: not knowing them is not having none, so ask again later.
        if (!artist.has("genres")) error("No genres in this answer")
        return artist.optJSONArray("genres").strings()
    }

    /** A playlist's version (it changes with every edit), name and number of songs. */
    suspend fun playlistSnapshot(id: String): Triple<String, String, Int> {
        val o = get("/playlists/$id?fields=snapshot_id,name,items(total),tracks(total)")
        val total = (o.optJSONObject("items") ?: o.optJSONObject("tracks"))?.optInt("total") ?: 0
        return Triple(o.optString("snapshot_id"), o.optString("name"), total)
    }

    /** One song with its popularity, release date and artists. */
    suspend fun track(id: String): Song? = parseSong(get("/tracks/$id"))

    /**
     * Audio features (Song Stats, Feature Shuffle), in the order of [ids], null
     * where Spotify has none. Spotify refuses these to apps created since
     * November 2024; the refusal is thrown like any other.
     */
    suspend fun audioFeatures(ids: List<String>): List<JSONObject?> = ids.chunked(100).flatMap { batch ->
        val a = get("/audio-features?ids=${batch.joinToString(",")}").optJSONArray("audio_features")
        batch.indices.map { i -> a?.optJSONObject(i) }
    }

    /** One page of songs for a search, starting at [offset]. */
    suspend fun searchSongs(query: String, limit: Int, offset: Int = 0): List<Song> {
        val q = URLEncoder.encode(query, "UTF-8")
        return get("/search?q=$q&type=track&limit=$limit&offset=$offset").optJSONObject("tracks")
            ?.optJSONArray("items").objects().mapNotNull { parseSong(it) }
    }

    /** The best match in Spotify for a title and artist, or null. */
    suspend fun findTrack(title: String, artist: String): String? {
        val query = buildString {
            append("track:").append(title)
            if (artist.isNotBlank()) append(" artist:").append(artist)
        }
        val q = URLEncoder.encode(query, "UTF-8")
        val found = get("/search?q=$q&type=track&limit=1").optJSONObject("tracks")?.optJSONArray("items").objects()
        return found.firstOrNull()?.optStringOrNull("uri")
    }

    /** A read over the playback session: lyrics or a radio station. */
    suspend fun session(what: String, uri: String): JSONObject =
        withContext(Dispatchers.IO) { JSONObject(Native.session(what, uri)) }
}
