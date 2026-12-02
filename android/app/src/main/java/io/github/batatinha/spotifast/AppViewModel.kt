package io.github.batatinha.spotifast

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class Tab { Library, Search, Stats }

/**
 * A message shown for a moment at the bottom of the screen; with [undo],
 * an Undo button that reverses what was just done.
 */
data class Notice(
    val text: String,
    val id: Long = System.nanoTime(),
    val undo: (suspend () -> Unit)? = null,
)

/** Player reads after a command, 100 ms apart. */
private const val FAST_POLLS = 20

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var status by mutableStateOf(Status())
        private set

    /** What a long operation is doing, shown with a spinner; null when idle. */
    var busy by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<Notice?>(null)

    var tab by mutableStateOf(Tab.Library)
    val stack = mutableStateListOf<Collection>()
    val songs = mutableStateMapOf<String, List<Song>>()
    var showNowPlaying by mutableStateOf(false)

    var playlists by mutableStateOf<List<Collection>>(emptyList())
        private set
    var albums by mutableStateOf<List<Collection>>(emptyList())
        private set
    var libraryLoading by mutableStateOf(false)
        private set

    // ----- Sorting and filtering, remembered between launches -----

    private val prefs = app.getSharedPreferences("view", android.content.Context.MODE_PRIVATE)

    var librarySort by mutableStateOf(
        enumPref("library_sort", LibrarySort.Recent),
    )
        private set
    var libraryShow by mutableStateOf(LibraryShow.All)
    var libraryText by mutableStateOf("")
    var songSort by mutableStateOf(enumPref("song_sort", SongSort.Default))
        private set
    var songFilter by mutableStateOf(SongFilter())

    /** Last play time by playlist or album URI, from the recent history. */
    private var played by mutableStateOf<Map<String, String>>(emptyMap())

    private inline fun <reified T : Enum<T>> enumPref(key: String, default: T): T =
        prefs.getString(key, null)?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default

    var appearance by mutableStateOf(enumPref("appearance", io.github.batatinha.spotifast.ui.Appearance.System))
        private set
    var accent by mutableStateOf(enumPref("accent", io.github.batatinha.spotifast.ui.Accent.Green))
        private set

    /** Colours from the cover playing, for the dynamic theme. */
    var cover by mutableStateOf<io.github.batatinha.spotifast.ui.CoverColors?>(null)
        private set
    private var coverUrl: String? = null

    private fun followCover() {
        if (appearance != io.github.batatinha.spotifast.ui.Appearance.Dynamic) return
        val url = player.track?.artUrl ?: return
        if (url == coverUrl) return
        coverUrl = url
        viewModelScope.launch {
            coverColors(getApplication(), url)?.let { if (coverUrl == url) cover = it }
        }
    }

    fun setTheme(appearance: io.github.batatinha.spotifast.ui.Appearance, accent: io.github.batatinha.spotifast.ui.Accent) {
        coverUrl = null
        this.appearance = appearance
        this.accent = accent
        prefs.edit().putString("appearance", appearance.name).putString("accent", accent.name).apply()
        followCover()
    }

    // ----- Themes people make (THEMES.md) -----

    var customThemes by mutableStateOf(io.github.batatinha.spotifast.ui.CustomTheme.listFrom(prefs.getString("custom_themes", null)))
        private set

    /** The imported theme in use, when [appearance] is Custom. */
    val customTheme: io.github.batatinha.spotifast.ui.CustomTheme?
        get() = if (appearance == io.github.batatinha.spotifast.ui.Appearance.Custom) {
            customThemes.firstOrNull { it.name == customName }
        } else {
            null
        }
    private var customName by mutableStateOf(prefs.getString("custom_theme", null))

    /**
     * Adds a theme from its JSON and switches to it. One with the same name
     * replaces the old one, so editing a theme and importing it again works.
     * Returns why it could not be read, or null.
     */
    fun importTheme(text: String): String? {
        val theme = try {
            io.github.batatinha.spotifast.ui.CustomTheme.parse(text)
        } catch (e: io.github.batatinha.spotifast.ui.ThemeException) {
            return text(e.text, *e.args)
        }
        customThemes = customThemes.filterNot { it.name == theme.name } + theme
        prefs.edit().putString("custom_themes", io.github.batatinha.spotifast.ui.CustomTheme.store(customThemes)).apply()
        useCustomTheme(theme)
        return null
    }

    fun useCustomTheme(theme: io.github.batatinha.spotifast.ui.CustomTheme) {
        customName = theme.name
        prefs.edit().putString("custom_theme", theme.name).apply()
        setTheme(io.github.batatinha.spotifast.ui.Appearance.Custom, accent)
    }

    fun removeTheme(theme: io.github.batatinha.spotifast.ui.CustomTheme) {
        customThemes = customThemes - theme
        prefs.edit().putString("custom_themes", io.github.batatinha.spotifast.ui.CustomTheme.store(customThemes)).apply()
        if (customTheme == null && appearance == io.github.batatinha.spotifast.ui.Appearance.Custom) {
            setTheme(io.github.batatinha.spotifast.ui.Appearance.System, accent)
        }
    }

    fun sortLibrary(sort: LibrarySort) {
        librarySort = sort
        prefs.edit().putString("library_sort", sort.name).apply()
        if (sort == LibrarySort.Played) loadPlayed()
    }

    fun sortSongs(sort: SongSort) {
        songSort = sort
        prefs.edit().putString("song_sort", sort.name).apply()
    }

    /** Sorted and filtered once per change, however often the screen is drawn. */
    private val arrangedLibrary = androidx.compose.runtime.derivedStateOf {
        arrangeLibrary(playlists + albums, librarySort, libraryShow, libraryText, userId, played)
    }
    val library: List<Collection> get() = arrangedLibrary.value

    fun shownSongs(collection: Collection): List<Song>? =
        songs[collection.uri]?.let { arrangeSongs(it, songSort, songFilter) }

    private fun loadPlayed() = viewModelScope.launch { readRecentlyPlayed() }

    /**
     * Reads Spotify's last 50 plays: the library's "recently played" order,
     * and plays from other devices kept for the Stats tab, since Spotify
     * forgets all but the latest 50. Null when Spotify could not be reached.
     */
    private suspend fun readRecentlyPlayed(): RecentlyPlayed? {
        val recent = runCatching { Spotify.recentlyPlayed() }.getOrNull() ?: return null
        played = recent.contexts
        withContext(Dispatchers.Default) { PlayLog.keepReported(recent.plays) }
        return recent
    }

    var query by mutableStateOf("")
    var results by mutableStateOf(SearchResults())
        private set
    var searching by mutableStateOf(false)
        private set
    private var searchJob: Job? = null

    var player by mutableStateOf(PlayerState())
        private set

    /** Whether the interface is on screen; the media session keeps its own watch. */
    var visible = true
    private var userId by mutableStateOf<String?>(null)
    private var userName by mutableStateOf<String?>(null)

    /** The signed-in account's ID, once the library has loaded. */
    val me: String? get() = userId

    private val _openUrl = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val openUrl = _openUrl.asSharedFlow()

    val liked: Collection
        get() = Collection(
            id = "liked",
            uri = "spotify:user:${userId ?: "me"}:collection",
            // The screen names it in the phone's language.
            name = "",
            subtitle = "",
            imageUrl = null,
            kind = Collection.Kind.Liked,
        )

    private val deviceName = "Spotifast (${Build.MODEL})"

    init {
        viewModelScope.launch {
            refreshStatus()
            if (status.webSignedIn) loadLibrary()
            if (status.playbackSignedIn) connectQuietly()
        }
        viewModelScope.launch {
            while (true) {
                if (visible) {
                    val json = runCatching { io { Native.playerState() } }.getOrNull()
                    if (json != null) report(PlayerState.parse(json))
                }
                delay(500)
            }
        }
    }

    private fun text(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private suspend fun refreshStatus() {
        status = Status.parse(io { Native.status() })
    }

    private fun failed(e: Throwable) {
        val message = e.message ?: e.toString()
        // Cancelling is the user's own choice, not an error to report.
        if (message != "sign-in cancelled") error = message
    }

    // ----- Sign-in -----

    fun signIn(clientId: String) = login(text(R.string.waiting_for_browser)) {
        io { Native.beginWebLogin(clientId.trim()) }
    }.also { it.invokeOnCompletion { viewModelScope.launch { if (status.webSignedIn) loadLibrary() } } }

    fun setUpPlayback() = login(
        text(R.string.waiting_for_playback),
        // Connecting runs while the browser may still be in front, so it
        // stays inside the sign-in's foreground service.
        after = {
            refreshStatus()
            if (status.playbackSignedIn) {
                busy = text(R.string.connecting_playback)
                try {
                    io { Native.connect(deviceName) }
                } catch (e: Exception) {
                    failed(e)
                }
            }
        },
    ) {
        io { Native.beginPlaybackLogin() }
    }

    private fun login(
        message: String,
        after: suspend () -> Unit = {},
        begin: suspend () -> String,
    ): Job = viewModelScope.launch {
        error = null
        try {
            val url = begin()
            busy = message
            // Started while the app is still in front, as Android requires.
            SignInService.start(getApplication())
            _openUrl.emit(url)
            io { Native.awaitLogin() }
            after()
        } catch (e: Exception) {
            failed(e)
        } finally {
            SignInService.stop(getApplication())
            busy = null
            refreshStatus()
        }
    }

    fun cancelLogin() {
        Native.cancelLogin()
    }

    fun signOut() = viewModelScope.launch {
        io { Native.signOut() }
        // What was listened to is the account's; it goes with it.
        PlayLog.clear()
        stats.clear()
        playlists = emptyList()
        albums = emptyList()
        songs.clear()
        stack.clear()
        refreshStatus()
    }

    // ----- Library -----

    fun loadLibrary() = viewModelScope.launch {
        libraryLoading = true
        try {
            val profile = Spotify.me()
            userId = profile.optString("id")
            userName = profile.optStringOrNull("display_name")
            // The rootlist holds playlists shared by invitation, which the
            // Web API's list leaves out; it needs the playback session.
            val web = Spotify.myPlaylists()
            playlists = web
            if (status.playbackSignedIn) {
                runCatching { io { Native.connect(deviceName) } }
                mergeLibrary(Spotify.rootlist(), web).let { if (it.isNotEmpty()) playlists = it }
            }
            albums = Spotify.savedAlbums()
            loadPlayed()
        } catch (e: Exception) {
            failed(e)
        }
        libraryLoading = false
    }

    /** Songs still arriving for a collection, by URI: how many of how many. */
    val songsLoading = mutableStateMapOf<String, Pair<Int, Int>>()

    // ----- Artists and the profile -----

    /** An artist's releases by group, read when their tab is first shown. */
    val releases = mutableStateMapOf<Pair<String, ReleaseGroup>, List<Collection>>()

    /** Whether the account follows each artist it has looked at, by URI. */
    val following = mutableStateMapOf<String, Boolean>()

    /** The groups being read, so a tab shows a spinner rather than "nothing here". */
    val releasesLoading = mutableStateListOf<Pair<String, ReleaseGroup>>()

    fun loadReleases(artist: Collection, group: ReleaseGroup) {
        val key = artist.uri to group
        if (key in releases || key in releasesLoading) return
        releasesLoading += key
        viewModelScope.launch {
            try {
                releases[key] = Spotify.artistReleases(artist.id, group)
            } catch (e: Exception) {
                failed(e)
            } finally {
                releasesLoading -= key
            }
        }
    }

    /** Fills in an artist opened by name alone, from a song, with Spotify's picture. */
    private fun completeArtist(artist: Collection) = viewModelScope.launch {
        if (artist.uri !in following) {
            runCatching { Spotify.inLibrary(listOf(artist.uri)).firstOrNull() }.getOrNull()?.let { following[artist.uri] = it }
        }
        if (artist.imageUrl != null) return@launch
        val full = runCatching { Spotify.artist(artist.id) }.getOrNull() ?: return@launch
        stack.indices.filter { stack[it].uri == artist.uri }.forEach { stack[it] = full }
    }

    fun follow(artist: Collection, on: Boolean) {
        val before = following[artist.uri]
        following[artist.uri] = on
        viewModelScope.launch {
            try {
                Spotify.saveToLibrary(listOf(artist.uri), save = on)
                profile = profile?.let { p ->
                    p.copy(following = if (on) listOf(artist) + p.following.filterNot { it.uri == artist.uri } else p.following.filterNot { it.uri == artist.uri })
                }
            } catch (e: Exception) {
                if (before == null) following.remove(artist.uri) else following[artist.uri] = before
                failed(e)
            }
        }
    }

    /** Opens the artist of a song by its URI and name. */
    fun openArtist(uri: String, name: String) {
        artistFromUri(uri, name)?.let {
            showNowPlaying = false
            open(it)
        }
    }

    var profile by mutableStateOf<Profile?>(null)
        private set

    /** The public playlists the account made: what its Spotify profile shows. */
    val profilePlaylists: List<Collection>
        get() = playlists.filter { it.ownedBy(userId) && it.public == true }

    fun openProfile() {
        open(Collection(id = userId ?: "", uri = "spotify:user:${userId ?: "me"}", name = userName ?: userId ?: "", subtitle = "", imageUrl = profile?.imageUrl, kind = Collection.Kind.Profile))
        viewModelScope.launch {
            try {
                val me = Spotify.me()
                val following = runCatching { Spotify.followedArtists() }.getOrDefault(emptyList())
                following.forEach { this@AppViewModel.following[it.uri] = true }
                profile = Profile(
                    name = me.optStringOrNull("display_name") ?: me.optString("id"),
                    imageUrl = me.optJSONArray("images").imageUrl(),
                    followers = me.optJSONObject("followers")?.let { if (it.has("total")) it.optInt("total") else null },
                    following = following,
                )
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    fun open(collection: Collection) {
        songFilter = SongFilter()
        stack.add(collection)
        if (collection.kind == Collection.Kind.Profile) return
        if (collection.kind == Collection.Kind.Artist) completeArtist(collection)
        if (collection.uri in songs) return
        viewModelScope.launch {
            try {
                Spotify.streamSongs(collection) { read, total ->
                    songs[collection.uri] = read
                    if (read.size < total) {
                        songsLoading[collection.uri] = read.size to total
                    } else {
                        songsLoading.remove(collection.uri)
                    }
                }
            } catch (e: Exception) {
                if (collection.uri !in songs) songs[collection.uri] = emptyList()
                failed(e)
            } finally {
                songsLoading.remove(collection.uri)
            }
        }
    }

    // ----- Editing playlists and the library -----

    private fun plural(@androidx.annotation.PluralsRes id: Int, count: Int, vararg args: Any): String =
        getApplication<Application>().resources.getQuantityString(id, count, *(args.ifEmpty { arrayOf(count) }))

    /** Puts [changed] wherever the collection with its URI is shown. */
    private fun replace(changed: Collection) {
        playlists = playlists.map { if (it.uri == changed.uri) changed else it }
        stack.indices.filter { stack[it].uri == changed.uri }.forEach { stack[it] = changed }
    }

    /** Songs on their way to a playlist, while the sheet to choose one is open. */
    var adding by mutableStateOf<List<String>?>(null)

    /** The playlists songs can be added to: the account's own and those shared with it. */
    val editablePlaylists: List<Collection>
        get() = playlists.filter { it.editableBy(userId) }

    /**
     * Creates a playlist, shown at the top of the library at once, then
     * adds [uris] to it and calls [then] with it.
     */
    fun createPlaylist(
        name: String,
        description: String,
        public: Boolean,
        uris: List<String> = emptyList(),
        then: (Collection) -> Unit = {},
    ) = viewModelScope.launch {
        try {
            val created = Spotify.createPlaylist(name.trim(), description.trim(), public).copy(
                ownerId = userId,
                subtitle = userName ?: userId ?: "",
                public = public,
                canEdit = true,
            )
            playlists = listOf(created) + playlists.map { it.copy(order = it.order + 1) }
            songs[created.uri] = emptyList()
            if (uris.isNotEmpty()) addTo(listOf(created), uris)
            then(created)
        } catch (e: Exception) {
            failed(e)
        }
    }

    /** Renames a playlist, changes its description or makes it public or private. */
    fun editPlaylist(playlist: Collection, name: String, description: String, public: Boolean) {
        val changed = playlist.copy(name = name.trim().ifEmpty { playlist.name }, description = description.trim(), public = public)
        if (changed == playlist) return
        replace(changed)
        viewModelScope.launch {
            try {
                Spotify.updatePlaylist(
                    playlist.id,
                    name = changed.name.takeIf { it != playlist.name },
                    description = changed.description.takeIf { it != playlist.description },
                    public = public.takeIf { it != playlist.public },
                )
            } catch (e: Exception) {
                replace(playlist)
                failed(e)
            }
        }
    }

    /**
     * Gives a playlist the picture at [picture]: cropped square, made a
     * JPEG small enough for Spotify, and shown at once from the phone.
     */
    fun setCover(playlist: Collection, picture: android.net.Uri) = viewModelScope.launch {
        val app = getApplication<Application>()
        val jpeg = withContext(Dispatchers.Default) { runCatching { coverJpeg(app, picture) }.getOrNull() }
        if (jpeg == null) {
            error = text(R.string.cover_unreadable)
            return@launch
        }
        val file = java.io.File(app.cacheDir, "covers/${playlist.id}-${System.currentTimeMillis()}.jpg")
        io {
            file.parentFile?.listFiles { f -> f.name.startsWith("${playlist.id}-") }?.forEach { it.delete() }
            file.parentFile?.mkdirs()
            file.writeBytes(jpeg)
        }
        val before = playlist
        replace(playlist.copy(imageUrl = android.net.Uri.fromFile(file).toString()))
        try {
            Spotify.uploadCover(playlist.id, android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP))
        } catch (e: Exception) {
            replace(before)
            failed(e)
        }
    }

    /**
     * Removes playlists and albums from the library: deleting a playlist
     * the account made is unfollowing it, which Undo reverses.
     */
    fun removeFromLibrary(items: List<Collection>) {
        if (items.isEmpty()) return
        val uris = items.map { it.uri }.toSet()
        val oldPlaylists = playlists
        val oldAlbums = albums
        playlists = playlists.filterNot { it.uri in uris }
        albums = albums.filterNot { it.uri in uris }
        while (stack.isNotEmpty() && stack.last().uri in uris) stack.removeAt(stack.lastIndex)
        viewModelScope.launch {
            try {
                Spotify.saveToLibrary(uris.toList(), save = false)
                notice = Notice(plural(R.plurals.removed_from_library, items.size)) {
                    Spotify.saveToLibrary(uris.toList(), save = true)
                    playlists = oldPlaylists
                    albums = oldAlbums
                }
            } catch (e: Exception) {
                playlists = oldPlaylists
                albums = oldAlbums
                failed(e)
            }
        }
    }

    /**
     * Adds [uris] to each of [targets], leaving out songs a target already
     * holds, as Spotify's own apps do. Reports where they went, with Undo.
     */
    fun addToPlaylists(targets: List<Collection>, uris: List<String>) = viewModelScope.launch {
        try {
            val added = addTo(targets, uris)
            val count = added.values.sumOf { it.size }
            notice = if (count == 0) {
                Notice(text(R.string.already_there))
            } else {
                Notice(plural(R.plurals.added_to_playlists, added.size)) {
                    added.forEach { (target, songs) -> removeRemotely(target, songs) }
                    added.keys.forEach { forget(it) }
                }
            }
        } catch (e: Exception) {
            failed(e)
        }
    }

    /** What [addToPlaylists] added to each target, by target. */
    private suspend fun addTo(targets: List<Collection>, uris: List<String>): Map<Collection, List<String>> {
        val wanted = uris.distinct()
        val added = mutableMapOf<Collection, List<String>>()
        for (target in targets) {
            val present = (songs[target.uri] ?: if (target.total > 0 || target.kind == Collection.Kind.Liked) {
                Spotify.songs(target)
            } else {
                emptyList()
            }).map { it.uri }.toSet()
            val fresh = wanted.filterNot { it in present }
            if (fresh.isEmpty()) continue
            when (target.kind) {
                Collection.Kind.Liked -> Spotify.saveToLibrary(fresh, save = true)
                else -> Spotify.addSongs(target.id, fresh)
            }
            added[target] = fresh
            forget(target)
            replace(target.copy(total = target.total + fresh.size))
        }
        return added
    }

    /** Drops a collection's songs, so they are read afresh when it is opened. */
    private fun forget(collection: Collection) {
        if (stack.none { it.uri == collection.uri }) songs.remove(collection.uri) else reload(collection)
    }

    private fun reload(collection: Collection) = viewModelScope.launch {
        runCatching { songs[collection.uri] = Spotify.songs(collection) }
    }

    private suspend fun removeRemotely(target: Collection, uris: List<String>) = when (target.kind) {
        Collection.Kind.Liked -> Spotify.saveToLibrary(uris, save = false)
        else -> Spotify.removeSongs(target.id, uris)
    }

    /**
     * Removes [chosen] from [collection], gone from the list at once. Undo
     * puts each back where it was.
     */
    fun removeSongs(collection: Collection, chosen: List<Song>) {
        if (chosen.isEmpty()) return
        val uris = chosen.map { it.uri }.toSet()
        val before = songs[collection.uri].orEmpty()
        // Spotify removes a song by URI, every copy of it at once.
        val gone = before.filter { it.uri in uris }
        songs[collection.uri] = before.filterNot { it.uri in uris }
        replace(collection.copy(total = (collection.total - gone.size).coerceAtLeast(0)))
        viewModelScope.launch {
            try {
                removeRemotely(collection, uris.toList())
                notice = Notice(plural(R.plurals.removed_songs, gone.size)) {
                    restore(collection, gone)
                    songs[collection.uri] = before
                    replace(collection)
                }
            } catch (e: Exception) {
                songs[collection.uri] = before
                replace(collection)
                failed(e)
            }
        }
    }

    /** Puts [gone] back at the positions they had, first to last. */
    private suspend fun restore(collection: Collection, gone: List<Song>) {
        if (collection.kind == Collection.Kind.Liked) {
            Spotify.saveToLibrary(gone.sortedByDescending { it.order }.map { it.uri }, save = true)
            return
        }
        val sorted = gone.sortedBy { it.order }
        var run = mutableListOf<Song>()
        suspend fun flush() {
            if (run.isNotEmpty()) Spotify.addSongs(collection.id, run.map { it.uri }, position = run.first().order)
            run = mutableListOf()
        }
        for (song in sorted) {
            if (run.isNotEmpty() && song.order != run.last().order + 1) flush()
            run += song
        }
        flush()
    }

    /** Runs the Undo of [notice], once. */
    fun undo(notice: Notice) {
        val undo = notice.undo ?: return
        if (this.notice?.id == notice.id) this.notice = null
        viewModelScope.launch {
            try {
                undo()
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    fun back(): Boolean {
        if (showNowPlaying) {
            showNowPlaying = false
            return true
        }
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun search(text: String) {
        query = text
        searchJob?.cancel()
        if (text.isBlank()) {
            results = SearchResults()
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            searching = true
            try {
                results = Spotify.search(text)
            } catch (e: Exception) {
                failed(e)
            }
            searching = false
        }
    }

    // ----- Stats -----

    var statsPeriod by mutableStateOf(StatsPeriod.Week)
        private set
    var statsKind by mutableStateOf(StatsKind.Artists)
    val stats = mutableStateMapOf<StatsPeriod, ListeningStats>()
    var statsLoading by mutableStateOf(false)
        private set
    private var statsJob: Job? = null

    fun showStats(period: StatsPeriod) {
        statsPeriod = period
        loadStats()
    }

    /**
     * Loads the period on screen. Spotify's rankings are read once a
     * session unless [force]; the week is counted again every time, since
     * new plays may have come in.
     */
    fun loadStats(force: Boolean = false) {
        val period = statsPeriod
        if (period.range != null && period in stats && !force) return
        statsJob?.cancel()
        statsJob = viewModelScope.launch {
            statsLoading = true
            try {
                stats[period] = when (val range = period.range) {
                    null -> {
                        val weekAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
                        if (readRecentlyPlayed() == null) error = text(R.string.spotify_unreachable)
                        // Spotify's four-week ranking lends the artists their pictures.
                        val known = stats[StatsPeriod.Month]?.artists?.map { it.collection }
                            ?: runCatching { Spotify.topArtists("short_term") }.getOrDefault(emptyList())
                        withContext(Dispatchers.Default) {
                            statsFromPlays(PlayLog.plays(), weekAgo, known)
                        }
                    }
                    else -> statsFromTop(Spotify.topArtists(range), Spotify.topSongs(range))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            } finally {
                // A period chosen meanwhile has its own load running.
                if (isActive) statsLoading = false
            }
        }
    }

    /** Plays a ranked list of songs from [index], in the order shown. */
    fun playRanked(songs: List<Song>, index: Int) = playList(songs, index)

    // ----- Playback -----

    private suspend fun connectQuietly() {
        try {
            io { Native.connect(deviceName) }
        } catch (e: Exception) {
            failed(e)
        }
        refreshStatus()
    }

    private suspend fun ensureConnected() {
        if (!player.connected) {
            busy = text(R.string.connecting_playback)
            try {
                io { Native.connect(deviceName) }
            } finally {
                busy = null
            }
            refreshStatus()
        }
    }

    /** Waiting for the player to catch up with what the screen shows. */
    private var expectation: Expectation? = null

    private fun report(reported: PlayerState) {
        val (shown, waiting) = reconcile(player, reported, expectation, System.currentTimeMillis())
        player = shown
        expectation = waiting
        followCover()
    }

    /**
     * Sends a command. [shows] is what the screen displays at once, before
     * the player has acted; [expect] holds it until the player agrees.
     */
    private fun send(
        json: JSONObject,
        shows: PlayerState? = null,
        expect: Expectation? = null,
    ) = viewModelScope.launch {
        if (shows != null) {
            player = shows
            expectation = expect
        }
        try {
            ensureConnected()
            io { Native.command(json.toString()) }
            // Ask often for a moment, so the result appears as soon as the
            // player has it rather than at the next half-second poll.
            repeat(FAST_POLLS) {
                report(PlayerState.parse(io { Native.playerState() }))
                if (expectation == null && it >= 2) return@launch
                delay(100)
            }
        } catch (e: Exception) {
            expectation = null
            failed(e)
            // A refused playback grant is dropped; show the setup card again.
            refreshStatus()
        }
    }

    /** The song about to play, shown at once with the player's spinner. */
    private fun starting(song: Song): Pair<PlayerState, Expectation> {
        val now = System.currentTimeMillis()
        return player.copy(
            track = song.nowPlaying(),
            playing = true,
            loading = true,
            positionMs = 0,
            positionAt = now,
        ) to Expectation.Track(song.uri, now + 10_000)
    }

    /**
     * Plays [shown] from [index]. In Spotify's own order the collection
     * itself is played, so Spotify keeps its context; sorted or filtered,
     * the songs go as a list in the order on screen.
     */
    fun playShown(collection: Collection, shown: List<Song>, index: Int?, shuffle: Boolean = false) {
        // An artist's context ignores the song chosen, so its top songs go as a list.
        if (songSort == SongSort.Default && !songFilter.active && collection.kind != Collection.Kind.Artist) {
            play(collection, index?.let { shown.getOrNull(it) }, shuffle)
            return
        }
        playList(shown, index, shuffle)
    }

    /** Plays [shown] as a list of songs, in the order on screen, from [index]. */
    private fun playList(shown: List<Song>, index: Int?, shuffle: Boolean = false) {
        if (!status.playbackSignedIn) {
            error = text(R.string.set_up_playback_first)
            return
        }
        val playable = shown.filter { it.playable }
        if (playable.isEmpty()) return
        val start = index?.let { playable.indexOf(shown[it]) }?.coerceAtLeast(0) ?: 0
        val uris = JSONArray()
        playable.forEach { uris.put(it.uri) }
        val command = JSONObject().put("cmd", "load").put("uris", uris).put("shuffle", shuffle)
        if (!shuffle) command.put("index", start)
        if (shuffle) {
            send(command)
        } else {
            val (shows, expect) = starting(playable[start])
            send(command, shows, expect)
        }
    }

    /** Plays [song] within [collection], or on its own when there is none. */
    fun play(collection: Collection?, song: Song?, shuffle: Boolean = false) {
        if (!status.playbackSignedIn) {
            error = text(R.string.set_up_playback_first)
            return
        }
        val command = JSONObject().put("cmd", "load").put("shuffle", shuffle)
        if (collection != null) {
            command.put("context", collection.uri)
            song?.let { command.put("offset", it.uri) }
        } else if (song != null) {
            command.put("uris", JSONArray().put(song.uri))
        }
        if (song != null && !shuffle) {
            val (shows, expect) = starting(song)
            send(command, shows, expect)
        } else {
            send(command)
        }
    }

    fun toggle(): Job {
        val now = System.currentTimeMillis()
        val playing = !player.playing
        return send(
            JSONObject().put("cmd", "toggle"),
            shows = player.copy(playing = playing, positionMs = player.positionNow(), positionAt = now),
            expect = Expectation.Playing(playing, now + 3_000),
        )
    }
    /** Shows the spinner at once; the next song's name comes from the player. */
    fun next() = send(
        JSONObject().put("cmd", "next"),
        shows = player.copy(loading = true),
        expect = Expectation.Leaves(player.track?.uri, System.currentTimeMillis() + 4_000),
    )
    fun previous() = send(JSONObject().put("cmd", "prev"))
    fun seek(ms: Long) = send(JSONObject().put("cmd", "seek").put("ms", ms))
    fun setShuffle(on: Boolean) = send(JSONObject().put("cmd", "shuffle").put("on", on))
    fun cycleRepeat() = send(
        JSONObject().put("cmd", "repeat").put(
            "mode",
            when (player.repeat) {
                "off" -> "context"
                "context" -> "track"
                else -> "off"
            },
        ),
    )
    fun queue(song: Song) = send(JSONObject().put("cmd", "queue").put("uri", song.uri))
    fun transfer() = send(JSONObject().put("cmd", "transfer"))
}
