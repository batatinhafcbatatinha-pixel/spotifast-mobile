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
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class Tab { Home, Search, Library, Stats }

/** One line of a song's lyrics; [startMs] is null when Spotify does not time them. */
data class LyricLine(val startMs: Long?, val words: String)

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

/** Feature Shuffle: songs averaged, search rounds and songs in the new playlist. */
private const val FEATURE_SOURCE_MAX = 500
private const val FEATURE_ROUNDS = 10
private const val FEATURE_SONGS = 20

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var status by mutableStateOf(Status())
        private set

    /** What a long operation is doing, shown with a spinner; null when idle. */
    var busy by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<Notice?>(null)

    var tab by mutableStateOf(Tab.Home)
    val stack = mutableStateListOf<Collection>()
    val songs = mutableStateMapOf<String, List<Song>>()
    var showNowPlaying by mutableStateOf(false)

    var playlists by mutableStateOf<List<Collection>>(emptyList())
        private set
    var albums by mutableStateOf<List<Collection>>(emptyList())
        private set
    var shows by mutableStateOf<List<Collection>>(emptyList())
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

    var marketPackages by mutableStateOf(MarketPackage.restore(prefs.getString("market_packages", null)))
        private set
    var activeSnippets by mutableStateOf(prefs.getStringSet("market_snippets", emptySet())!!.toSet())
        private set

    fun installPackage(p: MarketPackage) {
        require(marketPackages.size < 100 || marketPackages.any { it.id == p.id }) { "Remove a package before installing more." }
        // An imported update must not silently change an enabled snippet or extension.
        if (p.id in activeSnippets) toggleSnippet(p.id)
        if (p.id in enabledExtensions) storeExtensions(enabledExtensions - p.id)
        marketPackages = marketPackages.filterNot { it.id == p.id } + p
        prefs.edit().putString("market_packages", JSONArray().apply {
            marketPackages.forEach { put(it.json()) }
        }.toString()).apply()
    }

    fun toggleSnippet(id: String) {
        activeSnippets = if (id in activeSnippets) activeSnippets - id else activeSnippets + id
        prefs.edit().putStringSet("market_snippets", activeSnippets).apply()
    }

    // ----- Marketplace extensions (MarketExtensions.kt): off until switched on -----

    var enabledExtensions by mutableStateOf(prefs.getStringSet("market_extensions", emptySet())!!.toSet())
        private set

    /** Installed extensions that are switched on. The menus read this, so a switch applies at once. */
    val activeExtensions: List<MarketPackage>
        get() = marketPackages.filter { it.kind == "extension" && it.id in enabledExtensions }

    private fun storeExtensions(ids: Set<String>) {
        enabledExtensions = ids
        prefs.edit().putStringSet("market_extensions", ids).apply()
    }

    /** Switches an extension on or off, installing a bundled one first, and says where it now is. */
    fun setExtensionEnabled(p: MarketPackage, on: Boolean) {
        if (on && marketPackages.none { it.id == p.id }) installPackage(p)
        storeExtensions(if (on) enabledExtensions + p.id else enabledExtensions - p.id)
        notice = Notice(when {
            !on -> text(R.string.market_switched_off, p.name)
            !MarketExtensions.appliesLive(p.action) -> text(R.string.market_restart, p.name)
            else -> when (MarketExtensions.place(p.action)) {
                MarketExtensions.Place.SongMenu -> text(R.string.market_on_song_menu, p.name)
                MarketExtensions.Place.PlaylistMenu -> text(R.string.market_on_playlist_menu, p.name)
                MarketExtensions.Place.LibraryMenu -> text(R.string.market_on_library_menu, p.name)
                MarketExtensions.Place.Nowhere -> text(R.string.market_switched_on, p.name)
            }
        })
    }

    /** The song whose note (Writeify) is open, or null. */
    var noting by mutableStateOf<NoteTarget?>(null)

    /** Song Stats being shown, or null. */
    var songStats by mutableStateOf<SongStatsView?>(null)

    /** Whether Phrase to Playlist's phrase is being asked for. */
    var phrasing by mutableStateOf(false)

    fun showSongStats(uri: String, title: String) = viewModelScope.launch {
        if (!uri.startsWith("spotify:track:")) return@launch
        val id = uri.removePrefix("spotify:track:")
        val shown = SongStatsView(uri, title)
        songStats = shown
        val song = try { Spotify.track(id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        var problem: String? = null
        val features = try {
            AudioFeatures.parse(Spotify.audioFeatures(listOf(id)).firstOrNull())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = if (e.message?.contains("Too many requests") == true) readable(e.message!!) else text(R.string.market_no_audio_features)
            null
        }
        if (features == null && problem == null) problem = text(R.string.market_no_audio_features)
        if (songStats === shown) songStats = shown.copy(song = song, features = features, problem = problem, loading = false)
    }

    /**
     * Feature Shuffle: averages the audio features of [list], then searches
     * Spotify for other songs close to that average and makes a private
     * playlist of them, as the original does.
     */
    fun featureShuffle(source: Collection, list: List<Song>) = viewModelScope.launch {
        busyJob = coroutineContext[Job]
        try {
            busy = text(R.string.market_reading_features)
            val ids = list.map { it.uri }.filter { it.startsWith("spotify:track:") }
                .map { it.removePrefix("spotify:track:") }.distinct().take(FEATURE_SOURCE_MAX)
            val target = try {
                FeatureTarget.average(Spotify.audioFeatures(ids))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.message?.contains("Too many requests") == true) throw e
                null
            }
            if (target == null) {
                error = text(R.string.market_no_audio_features)
                return@launch
            }
            val seen = list.map { it.uri }.toMutableSet()
            val found = mutableListOf<String>()
            val random = java.util.Random()
            for (round in 0 until FEATURE_ROUNDS) {
                if (found.size >= FEATURE_SONGS) break
                busy = text(R.string.market_finding_songs, found.size, FEATURE_SONGS)
                ensureActive()
                val letters = (0..random.nextInt(2)).map { 'a' + random.nextInt(26) }.joinToString("")
                val candidates = Spotify.searchSongs(letters, 50, random.nextInt(500))
                    .filter { it.playable && it.uri.startsWith("spotify:track:") && seen.add(it.uri) }
                if (candidates.isEmpty()) continue
                val features = Spotify.audioFeatures(candidates.map { it.uri.removePrefix("spotify:track:") })
                candidates.zip(features).filter { target.matches(it.second) }.forEach {
                    if (found.size < FEATURE_SONGS) found += it.first.uri
                }
            }
            busy = null
            if (found.isEmpty()) {
                notice = Notice(text(R.string.nothing_found))
                return@launch
            }
            val created = makePlaylist("Feature Shuffle: ${source.name}".take(100),
                text(R.string.market_feature_shuffle_description, source.name).take(300), false, found)
            notice = Notice(text(R.string.market_playlist_made, created.name, found.size))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        } finally {
            busy = null
        }
    }

    /**
     * Phrase to Playlist: for each word, the first song Spotify finds whose
     * title is that word; a private playlist of them in the phrase's order.
     */
    fun phraseToPlaylist(phrase: String) = viewModelScope.launch {
        val words = PhrasePlaylist.words(phrase)
        if (words.isEmpty()) return@launch
        busyJob = coroutineContext[Job]
        try {
            val cache = mutableMapOf<String, String?>()
            val uris = mutableListOf<String>()
            var missing = 0
            words.forEachIndexed { i, word ->
                busy = text(R.string.market_spelling, i + 1, words.size)
                ensureActive()
                val uri = if (word in cache) cache[word] else {
                    val match = try {
                        Spotify.searchSongs(word, 15).firstOrNull { it.playable && PhrasePlaylist.same(word, it.name) }?.uri
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e.message?.contains("Too many requests") == true) throw e
                        null
                    }
                    cache[word] = match
                    match
                }
                if (uri == null) missing++ else uris += uri
            }
            busy = null
            if (uris.isEmpty()) {
                notice = Notice(text(R.string.nothing_found))
                return@launch
            }
            val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date())
            val created = makePlaylist("Phrase to Playlist - $date", phrase.trim().take(300), false, uris)
            notice = Notice(text(R.string.market_phrase_made, created.name, missing))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        } finally {
            busy = null
        }
    }

    /** Private notes on songs (Writeify), keyed by song URI. */
    var songNotes by mutableStateOf(SongNotes.restore(prefs.getString("market_notes", null)))
        private set

    fun setSongNote(uri: String, text: String) {
        songNotes = SongNotes.put(songNotes, uri, text)
        prefs.edit().putString("market_notes", SongNotes.store(songNotes)).apply()
    }

    fun uninstallPackage(id: String) {
        if (id in activeSnippets) toggleSnippet(id)
        if (id in enabledExtensions) storeExtensions(enabledExtensions - id)
        marketPackages = marketPackages.filterNot { it.id == id }
        prefs.edit().putString("market_packages", JSONArray().apply {
            marketPackages.forEach { put(it.json()) }
        }.toString()).apply()
    }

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
        val inFolders = if (libraryText.isBlank()) folders.flatMapTo(HashSet()) { it.playlists } else emptySet()
        val folderRows = if (libraryShow == LibraryShow.All || libraryShow == LibraryShow.Playlists) {
            folders.map { it.asCollection() }.filter { libraryText.isBlank() || it.name.contains(libraryText.trim(), ignoreCase = true) }
        } else {
            emptyList()
        }
        val items = playlists.filterNot { it.uri in inFolders } +
            albums.filter { album ->
                (albumDecade == null || decadeOf(album.releaseDate) == albumDecade) &&
                    (albumGenre == null || genreOf(album) == albumGenre)
            } +
            (if (hideTalk) emptyList() else shows)
        folderRows + arrangeLibrary(items, librarySort, libraryShow, libraryText, userId, played)
    }
    val library: List<Collection> get() = arrangedLibrary.value

    fun shownSongs(collection: Collection): List<Song>? =
        songs[collection.uri]?.let { arrangeSongs(it, songSort, songFilter, heard, playCounts, ratings) }

    /** Each song's number of plays in the play log. */
    var playCounts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    /** Every song with a play in the play log, for the "never heard" filter. */
    var heard by mutableStateOf<Set<String>>(emptySet())
        private set

    fun refreshHeard() = viewModelScope.launch {
        val plays = withContext(Dispatchers.Default) { PlayLog.plays() }
        heard = plays.mapTo(HashSet()) { it.uri }
        playCounts = withContext(Dispatchers.Default) { playCounts(plays) }
    }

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

    /** The account's picture, for the profile button; null when it has none. */
    var userImage by mutableStateOf<String?>(null)
        private set

    /**
     * Covers worked out for playlists Spotify listed without one, by URI:
     * the session's library list carries no pictures, and the Web API's
     * (which does) can be refused for hours. Kept on the phone.
     */
    private val drawnCovers: MutableMap<String, String> =
        runCatching { JSONObject(prefs.getString("drawn_covers", null) ?: "{}") }.getOrNull()
            ?.let { saved -> saved.keys().asSequence().associateWith { saved.getString(it) }.toMutableMap() }
            ?: mutableMapOf()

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
        SongStore.dir = java.io.File(getApplication<Application>().cacheDir, "songs")
        viewModelScope.launch {
            refreshStatus()
            if (status.webSignedIn) {
                restoreLibrary()
                loadLibrary()
            }
            if (status.webSignedIn) readAccount()
            if (spotifyAppMode && status.webSignedIn) {
                runCatching { connectSpotifyApp() }
            } else if (status.playbackSignedIn) {
                connectQuietly()
            }
        }
        viewModelScope.launch {
            while (true) {
                if (visible) {
                    val json = runCatching { io { Playback.state() } }.getOrNull()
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
        if (message != "sign-in cancelled") error = readable(message)
    }

    /** Spotify's refusals in the phone's language, with the time they end when known. */
    private fun readable(message: String): String {
        if (!message.contains("Too many requests")) return message
        val until = limitedUntil(message) ?: return text(R.string.rate_limited)
        return text(R.string.rate_limited_until, clock(until))
    }

    private fun clock(unixSeconds: Long): String =
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(unixSeconds * 1000))

    // ----- Updates from the app's GitHub releases -----

    /** A newer release on GitHub, once a check found one. */
    var update by mutableStateOf<Updates.Release?>(null)
        private set

    /** How far the update's download has got (0 to 1); null when not downloading. */
    var updateProgress by mutableStateOf<Float?>(null)
        private set

    init {
        checkForUpdate()
    }

    /**
     * Asks GitHub for a newer release. The automatic check at launch stays
     * quiet on failure and announces each new version once; [manual] says
     * every outcome.
     */
    fun checkForUpdate(manual: Boolean = false) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val found = try {
                io { Updates.latest(app) }
            } catch (e: Exception) {
                if (manual) failed(e)
                return@launch
            }
            update = found
            if (found == null) {
                if (manual) notice = Notice(text(R.string.up_to_date, Updates.installedVersion(app)))
            } else if (manual || prefs.getString("update_announced", null) != found.version) {
                prefs.edit().putString("update_announced", found.version).apply()
                notice = Notice(text(R.string.update_available, found.version))
            }
        }
    }

    /** Downloads the newer release and opens Android's install confirmation. */
    fun installUpdate() {
        val release = update ?: return
        if (updateProgress != null) return
        val app = getApplication<Application>()
        if (!Updates.canInstall(app)) {
            // Android asks once per app; the user comes back and taps Update again.
            notice = Notice(text(R.string.allow_installing))
            app.startActivity(Updates.installPermissionIntent(app))
            return
        }
        updateProgress = 0f
        viewModelScope.launch {
            try {
                val apk = io {
                    Updates.download(app, release) { p ->
                        val step = (p * 100).toInt() / 100f
                        if (step != updateProgress) updateProgress = step
                    }
                }
                io { Updates.install(app, apk) }
            } catch (e: Exception) {
                failed(e)
            } finally {
                updateProgress = null
            }
        }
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

    /** The work the busy screen is waiting on, for its Cancel. */
    private var busyJob: Job? = null

    /** The busy screen's Cancel: stops a sign-in, or the work it shows, at its next step. */
    fun cancelBusy() {
        cancelLogin()
        busyJob?.cancel()
        busyJob = null
        busy = null
    }

    fun signOut() = viewModelScope.launch {
        io { Native.signOut() }
        // What was listened to is the account's; it goes with it.
        PlayLog.clear()
        stats.clear()
        SongStore.clear()
        playlists = emptyList()
        albums = emptyList()
        shows = emptyList()
        prefs.edit().remove("library").apply()
        songs.clear()
        stack.clear()
        refreshStatus()
    }

    // ----- Library -----

    fun loadLibrary() = viewModelScope.launch {
        libraryLoading = true
        // Each part loads on its own: one Spotify refuses (a 429, say) keeps
        // what was shown, from this launch or the copy saved on the phone,
        // instead of leaving the library and the home page empty.
        var problem: Exception? = null
        suspend fun <T> part(block: suspend () -> T): T? = try {
            block()
        } catch (e: Exception) {
            if (problem == null) problem = e
            null
        }
        part { Spotify.me() }?.let { profile ->
            userId = profile.optString("id")
            userName = profile.optStringOrNull("display_name")
            userImage = profile.optJSONArray("images").imageUrl()
            prefs.edit().putString("me_image", userImage).apply()
        }
        // The rootlist holds playlists shared by invitation, which the
        // Web API's list leaves out; it needs the playback session.
        var webProblem: Exception? = null
        val web = try {
            Spotify.myPlaylists()
        } catch (e: Exception) {
            webProblem = e
            null
        }
        if (web != null) playlists = web
        var rootlist: List<Collection>? = null
        if (status.playbackSignedIn) {
            runCatching { io { Native.connect(deviceName) } }
            rootlist = Spotify.rootlist()
            mergeLibrary(rootlist, web ?: playlists).let { if (it.isNotEmpty()) playlists = it }
        }
        // The rootlist lists the playlists too, so the Web API's refusal
        // (often a long 429 on /me/playlists alone) is only news without it.
        if (webProblem != null && rootlist.isNullOrEmpty() && problem == null) problem = webProblem
        playlists = withDrawnCovers(playlists)
        part { Spotify.savedAlbums() }?.let { albums = it }
        runCatching { Spotify.savedShows() }.getOrNull()?.let { shows = it }
        saveLibrary()
        drawMissingCovers()
        makePendingImports()
        loadPlayed()
        loadHome()
        if (problem == null) refreshSmartPlaylists(onlyStale = true)
        problem?.let(::failed)
        libraryLoading = false
    }

    /** Loads the library again from Spotify, not from the answers kept on disk. */
    fun refreshLibrary() = viewModelScope.launch {
        io { Native.forget("/me/playlists,/me/albums,/me/shows,/me/tracks,/me/following,/me/library") }
        loadLibrary()
    }

    // ----- Covers for playlists listed without one -----

    private fun withDrawnCovers(list: List<Collection>): List<Collection> =
        list.map { if (it.imageUrl == null) drawnCovers[it.uri]?.takeIf(String::isNotEmpty)?.let { url -> it.copy(imageUrl = url) } ?: it else it }

    private var drawingCovers = false

    /**
     * Asks the playback session, one playlist at a time, for the covers of
     * the playlists still without one, and keeps them; each is asked once.
     */
    private fun drawMissingCovers() {
        if (drawingCovers || !status.playbackSignedIn) return
        val missing = playlists.filter { it.kind == Collection.Kind.Playlist && it.imageUrl == null && it.uri !in drawnCovers }
        if (missing.isEmpty()) return
        drawingCovers = true
        viewModelScope.launch {
            try {
                missing.forEachIndexed { i, playlist ->
                    val url = runCatching { Spotify.session("cover", playlist.uri).optStringOrNull("url") }.getOrNull()
                    // An empty playlist is remembered too, so it is not asked every launch.
                    drawnCovers[playlist.uri] = url ?: ""
                    if (url != null) playlists = playlists.map { if (it.uri == playlist.uri && it.imageUrl == null) it.copy(imageUrl = url) else it }
                    if (i % 10 == 9 || i == missing.lastIndex) {
                        prefs.edit().putString("drawn_covers", JSONObject(drawnCovers as Map<*, *>).toString()).apply()
                    }
                }
                saveLibrary()
            } finally {
                drawingCovers = false
            }
        }
    }

    /** The library as last loaded, so a launch Spotify refuses still shows it. */
    private fun restoreLibrary() {
        val saved = runCatching { JSONObject(prefs.getString("library", null) ?: return) }.getOrNull() ?: return
        fun list(key: String) = saved.optJSONArray(key).objects().mapNotNull(::collectionFromJson)
        userId = saved.optStringOrNull("me")
        userImage = prefs.getString("me_image", null)
        playlists = withDrawnCovers(list("playlists"))
        albums = list("albums")
        shows = list("shows")
    }

    private fun saveLibrary() {
        if (playlists.isEmpty() && albums.isEmpty() && shows.isEmpty()) return
        val saved = JSONObject()
            .put("me", userId)
            .put("playlists", JSONArray(playlists.map(::collectionToJson)))
            .put("albums", JSONArray(albums.map(::collectionToJson)))
            .put("shows", JSONArray(shows.map(::collectionToJson)))
        prefs.edit().putString("library", saved.toString()).apply()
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

    // ----- Home -----

    /** The account's favourite artists lately, for the home page. */
    var homeArtists by mutableStateOf<List<Collection>>(emptyList())
        private set

    private fun loadHome() = viewModelScope.launch {
        homeArtists = runCatching { Spotify.topArtists("short_term") }.getOrDefault(homeArtists).take(20)
    }

    /** Playlists and albums in the library, latest played first. */
    val recentCollections: List<Collection>
        get() = (playlists + albums + if (hideTalk) emptyList() else shows).filter { it.uri in played }
            .sortedByDescending { played[it.uri] }
            .take(12)

    /** Spotify's own playlists the account saved: its mixes, Discover Weekly and the like. */
    val madeForYou: List<Collection>
        get() = playlists.filter { it.ownerId == "spotify" }

    // ----- Blocking -----

    var blocklist by mutableStateOf(Blocklist.parse(prefs.getString("blocked", null)))
        private set

    private fun saveBlocklist(changed: Blocklist) {
        blocklist = changed
        prefs.edit().putString("blocked", changed.toJson()).apply()
    }

    fun blockSong(song: Song, on: Boolean) = saveBlocklist(
        blocklist.copy(songs = if (on) blocklist.songs + (song.uri to "${song.name} · ${song.artists}") else blocklist.songs - song.uri),
    )

    fun blockArtist(uri: String, name: String, on: Boolean) = saveBlocklist(
        blocklist.copy(artists = if (on) blocklist.artists + (uri to name) else blocklist.artists - uri),
    )

    fun unblock(uri: String) = saveBlocklist(Blocklist(blocklist.songs - uri, blocklist.artists - uri))

    /** The blocked song that was skipped last, so it is skipped once. */
    private var skippedBlocked: String? = null

    // ----- Shuffle -----

    /**
     * Plays [shown] in Spotifast's own shuffle ([smartShuffle]): each song
     * once, the unheard first, artists and albums spread apart.
     */
    fun playShuffled(shown: List<Song>) = viewModelScope.launch {
        val plays = withContext(Dispatchers.Default) { lastPlays(PlayLog.plays()) }
        val order = withContext(Dispatchers.Default) {
            smartShuffle(shown.filter { it.playable && !blocklist.blocks(it) }, plays)
        }
        if (order.firstOrNull()?.isLocal() == true) playLocal(order, 0) else playList(order, 0)
    }

    // ----- Artist pictures chosen on this phone -----

    var artistImages by mutableStateOf(
        runCatching { JSONObject(prefs.getString("artist_images", "{}")!!) }.getOrNull()?.let { o ->
            o.keys().asSequence().associateWith { o.optString(it) }
        } ?: emptyMap(),
    )
        private set

    /** [collection] with the picture chosen for it on this phone, if any. */
    fun look(collection: Collection): Collection =
        artistImages[collection.id]?.takeIf { collection.kind == Collection.Kind.Artist }
            ?.let { collection.copy(imageUrl = it) } ?: collection

    fun setArtistImage(artist: Collection, picture: android.net.Uri?) = viewModelScope.launch {
        val app = getApplication<Application>()
        val dir = java.io.File(app.filesDir, "artists")
        io { dir.listFiles { f -> f.name.startsWith("${artist.id}-") }?.forEach { it.delete() } }
        val next = if (picture == null) {
            artistImages - artist.id
        } else {
            val jpeg = withContext(Dispatchers.Default) { runCatching { coverJpeg(app, picture) }.getOrNull() }
            if (jpeg == null) {
                error = text(R.string.cover_unreadable)
                return@launch
            }
            val file = java.io.File(dir, "${artist.id}-${System.currentTimeMillis()}.jpg")
            io {
                dir.mkdirs()
                file.writeBytes(jpeg)
            }
            artistImages + (artist.id to android.net.Uri.fromFile(file).toString())
        }
        artistImages = next
        prefs.edit().putString("artist_images", JSONObject(next).toString()).apply()
    }

    // ----- Liked songs and saved albums -----

    /** Whether songs are liked, by URI, as far as this session has asked. */
    val likedSongs = mutableStateMapOf<String, Boolean>()

    fun checkLiked(uri: String) {
        if (uri in likedSongs || !uri.startsWith("spotify:")) return
        viewModelScope.launch {
            runCatching { Spotify.inLibrary(listOf(uri)).firstOrNull() }.getOrNull()?.let { likedSongs[uri] = it }
        }
    }

    fun setLiked(uri: String, on: Boolean) {
        val before = likedSongs[uri]
        likedSongs[uri] = on
        viewModelScope.launch {
            try {
                Spotify.saveToLibrary(listOf(uri), save = on)
                forget(liked)
            } catch (e: Exception) {
                if (before == null) likedSongs.remove(uri) else likedSongs[uri] = before
                failed(e)
            }
        }
    }

    fun saveAlbum(album: Collection, on: Boolean) {
        val before = albums
        albums = if (on) listOf(album.copy(addedAt = java.time.Instant.now().toString())) + albums else albums.filterNot { it.uri == album.uri }
        viewModelScope.launch {
            try {
                Spotify.saveToLibrary(listOf(album.uri), save = on)
            } catch (e: Exception) {
                albums = before
                failed(e)
            }
        }
    }

    // ----- Radio, lyrics, queue, devices -----

    /** Plays Spotify's radio station seeded by [uri]: a song, an artist, an album or a playlist. */
    fun startRadio(uri: String) {
        if (spotifyAppMode) {
            error = text(R.string.spotify_app_no_radio)
            return
        }
        if (!status.playbackSignedIn) {
            error = text(R.string.set_up_playback_first)
            return
        }
        viewModelScope.launch {
            try {
                val uris = Spotify.session("radio", uri).optJSONArray("uris").strings()
                send(JSONObject().put("cmd", "load").put("uris", JSONArray(uris)).put("index", 0).put("shuffle", false))
                notice = Notice(text(R.string.radio_started))
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    var lyrics by mutableStateOf<Pair<String, List<LyricLine>?>?>(null)
        private set

    fun loadLyrics(uri: String) {
        if (lyrics?.first == uri) return
        lyrics = uri to null
        viewModelScope.launch {
            val lines = runCatching {
                Spotify.session("lyrics", uri).optJSONObject("lyrics")?.let { o ->
                    val synced = o.optString("syncType") == "LINE_SYNCED"
                    o.optJSONArray("lines").objects().map { line ->
                        LyricLine(
                            startMs = if (synced) line.optString("startTimeMs").toLongOrNull() else null,
                            words = line.optString("words").replace("♪", "").trim(),
                        )
                    }
                }
            }.getOrNull().orEmpty()
            if (lyrics?.first == uri) lyrics = uri to lines
        }
    }

    var queueSongs by mutableStateOf<List<Song>?>(null)
        private set

    fun loadQueue() = viewModelScope.launch {
        queueSongs = null
        queueSongs = try {
            Spotify.queue()
        } catch (e: Exception) {
            failed(e)
            emptyList()
        }
    }

    var devices by mutableStateOf<List<JSONObject>?>(null)
        private set

    fun loadDevices() = viewModelScope.launch {
        devices = null
        devices = try {
            Spotify.devices()
        } catch (e: Exception) {
            failed(e)
            emptyList()
        }
    }

    fun playOn(deviceId: String) = viewModelScope.launch {
        try {
            Spotify.transferTo(deviceId)
        } catch (e: Exception) {
            failed(e)
        }
    }

    // ----- Sleep timer -----

    /** When the sleep timer pauses, in milliseconds; [SLEEP_END_OF_SONG] at the end of the song. */
    var sleepAt by mutableStateOf<Long?>(null)
        private set
    private var sleepJob: Job? = null

    /** Songs left before the sleep timer pauses, when it counts songs. */
    var sleepSongsLeft by mutableStateOf<Int?>(null)
        private set

    /**
     * Pauses after [minutes], or after [songs] songs end, or never when
     * both are null. The volume fades out over the last [SLEEP_FADE_MS]
     * and is put back once paused.
     */
    fun setSleep(minutes: Int?, songs: Int? = null) {
        if (minutes == SLEEP_END_OF_SONG) return setSleep(null, 1)
        sleepJob?.cancel()
        sleepAt = null
        sleepSongsLeft = null
        if (minutes == null && songs == null) return
        if (songs != null) {
            sleepAt = SLEEP_END_OF_SONG.toLong()
            sleepSongsLeft = songs
        } else {
            sleepAt = System.currentTimeMillis() + minutes!! * 60_000L
        }
        sleepJob = viewModelScope.launch {
            var song = player.track?.uri
            var volume: Int? = null
            while (true) {
                delay(1_000)
                val now = runCatching { PlayerState.parse(io { Playback.state() }) }.getOrNull() ?: continue
                if (songs != null && now.track?.uri != song) {
                    song = now.track?.uri
                    sleepSongsLeft = (sleepSongsLeft ?: 1) - 1
                    if ((sleepSongsLeft ?: 0) <= 0) break
                }
                val left = if (songs != null) {
                    if ((sleepSongsLeft ?: 0) == 1) (now.track?.durationMs ?: 0) - now.positionNow() else Long.MAX_VALUE
                } else {
                    (sleepAt ?: 0L) - System.currentTimeMillis()
                }
                if (left <= 0) break
                if (left < SLEEP_FADE_MS && now.playing) {
                    val start = volume ?: now.volume.also { volume = it }
                    val level = (start * left / SLEEP_FADE_MS).toInt().coerceIn(0, 65535)
                    runCatching { io { Native.command("{\"cmd\":\"volume\",\"value\":$level}") } }
                }
            }
            sleepAt = null
            sleepSongsLeft = null
            runCatching { io { Playback.command("{\"cmd\":\"pause\"}") } }
            volume?.let { start ->
                delay(500)
                runCatching { io { Native.command("{\"cmd\":\"volume\",\"value\":$start}") } }
            }
        }
    }

    // ----- Reordering and exporting -----

    /** Moves the song at [from] to [to] in a playlist in Spotify's order. */
    fun moveSong(collection: Collection, from: Int, to: Int) {
        val before = songs[collection.uri]?.sortedBy { it.order } ?: return
        if (from !in before.indices || to !in before.indices || from == to) return
        val moved = before.toMutableList().apply { add(to, removeAt(from)) }
        songs[collection.uri] = moved.mapIndexed { i, song -> song.copy(order = i) }
        viewModelScope.launch {
            try {
                Spotify.moveSong(collection.id, from, if (to > from) to + 1 else to)
            } catch (e: Exception) {
                songs[collection.uri] = before
                failed(e)
            }
        }
    }

    /**
     * Makes the order on screen the playlist's own. Spotify keeps no date
     * added for songs written this way, so the dialog warns first; Undo
     * puts back the old order.
     */
    fun saveOrder(collection: Collection, shown: List<Song>) {
        val before = songs[collection.uri]?.sortedBy { it.order } ?: return
        if (shown.size != before.size) return
        songs[collection.uri] = shown.mapIndexed { i, song -> song.copy(order = i) }
        sortSongs(SongSort.Default)
        viewModelScope.launch {
            try {
                Spotify.replaceSongs(collection.id, shown.map { it.uri })
                notice = Notice(text(R.string.order_saved)) {
                    Spotify.replaceSongs(collection.id, before.map { it.uri })
                    songs[collection.uri] = before
                }
            } catch (e: Exception) {
                songs[collection.uri] = before
                failed(e)
            }
        }
    }

    /** Writes every playlist in the library, with its songs, as JSON to [target]. */
    fun exportLibrary(target: android.net.Uri) = viewModelScope.launch {
        val all = playlists
        try {
            val out = JSONArray()
            all.forEachIndexed { i, playlist ->
                busy = text(R.string.exporting, i + 1, all.size)
                busyJob = coroutineContext[Job]
                ensureActive()
                val list = songs[playlist.uri] ?: runCatching { Spotify.songs(playlist) }.getOrDefault(emptyList())
                out.put(
                    JSONObject()
                        .put("name", playlist.name)
                        .put("uri", playlist.uri)
                        .put("owner", playlist.ownerId)
                        .put("description", playlist.description)
                        .put("public", playlist.public)
                        .put("songs", JSONArray(list.map { songJson(it) })),
                )
            }
            val text = JSONObject()
                .put("exported_at", java.time.Instant.now().toString())
                .put("playlists", out)
                .toString(2)
            io { write(target, text) }
            notice = Notice(text(R.string.exported))
        } catch (e: Exception) {
            failed(e)
        } finally {
            busy = null
        }
    }

    /** Writes a list's songs as CSV to [target]: one row each, in Spotify's order. */
    fun exportCsv(collection: Collection, target: android.net.Uri) = viewModelScope.launch {
        val list = songs[collection.uri]?.sortedBy { it.order } ?: return@launch
        try {
            val csv = buildString {
                appendLine("title,artists,album,duration_ms,added_at,uri")
                list.forEach { song ->
                    appendLine(listOf(song.name, song.artists, song.album, song.durationMs.toString(), song.addedAt ?: "", song.uri).joinToString(",") { csvField(it) })
                }
            }
            io { write(target, csv) }
            notice = Notice(text(R.string.exported))
        } catch (e: Exception) {
            failed(e)
        }
    }

    private fun write(target: android.net.Uri, text: String) {
        getApplication<Application>().contentResolver.openOutputStream(target, "wt")?.use {
            it.write(text.toByteArray(Charsets.UTF_8))
        } ?: error("could not write")
    }

    // ----- Music stored on the phone -----

    /** The phone's own music, opened like a playlist. */
    val local: Collection
        get() = Collection(id = "local", uri = "local:all", name = text(R.string.on_this_phone), subtitle = "", imageUrl = null, kind = Collection.Kind.Local)

    private var localEdits: Map<String, LocalEdit> =
        runCatching { JSONObject(prefs.getString("local_edits", "{}")!!) }.getOrNull()?.let { o ->
            o.keys().asSequence().associateWith { LocalEdit.fromJson(o.getJSONObject(it)) }
        } ?: emptyMap()

    /** Reads the phone's music again, with what the listener changed applied. */
    fun loadLocal() = viewModelScope.launch {
        val app = getApplication<Application>()
        songs[local.uri] = try {
            withContext(Dispatchers.IO) { LocalMusic.read(app, localEdits) }
        } catch (e: Exception) {
            failed(e)
            emptyList()
        }
    }

    /** Changes how a song on the phone is shown; a null field goes back to its tags. */
    fun editLocal(song: Song, title: String, artist: String, album: String, picture: android.net.Uri?) = viewModelScope.launch {
        val app = getApplication<Application>()
        var image = localEdits[song.uri]?.imageUrl
        if (picture != null) {
            val jpeg = withContext(Dispatchers.Default) { runCatching { coverJpeg(app, picture) }.getOrNull() }
            if (jpeg == null) {
                error = text(R.string.cover_unreadable)
            } else {
                val dir = java.io.File(app.filesDir, "local-covers")
                val id = song.uri.removePrefix(LOCAL_PREFIX)
                val file = java.io.File(dir, "$id-${System.currentTimeMillis()}.jpg")
                io {
                    dir.listFiles { f -> f.name.startsWith("$id-") }?.forEach { it.delete() }
                    dir.mkdirs()
                    file.writeBytes(jpeg)
                }
                image = android.net.Uri.fromFile(file).toString()
            }
        }
        localEdits = localEdits + (song.uri to LocalEdit(title.trim().ifEmpty { null }, artist.trim().ifEmpty { null }, album.trim().ifEmpty { null }, image))
        prefs.edit().putString("local_edits", JSONObject(localEdits.mapValues { it.value.toJson() }).toString()).apply()
        loadLocal()
    }

    /**
     * Writes the listener's changes into the song's file too, once Android
     * allowed it, so other music apps on the phone show them.
     */
    fun writeLocalFile(song: Song, title: String, artist: String, album: String, picture: android.net.Uri?) = viewModelScope.launch {
        val app = getApplication<Application>()
        try {
            io {
                val jpeg = picture?.let { coverJpeg(app, it) }
                LocalMusic.writeTags(app, song, title, artist, album, jpeg)
            }
            notice = Notice(text(R.string.saved_in_file))
            // The media store takes a moment to read the file again.
            delay(1_500)
            loadLocal()
        } catch (e: Exception) {
            error = text(R.string.file_not_saved, e.message ?: e.toString())
        }
    }

    /** Plays songs stored on the phone from [index], with Android's own player. */
    fun playLocal(shown: List<Song>, index: Int) = viewModelScope.launch {
        val list = shown.filter { !blocklist.blocks(it) || it == shown.getOrNull(index) }
        val start = shown.getOrNull(index)?.let(list::indexOf)?.coerceAtLeast(0) ?: 0
        try {
            io { Playback.playLocal(getApplication(), list, start) }
            report(PlayerState.parse(io { Playback.state() }))
        } catch (e: Exception) {
            failed(e)
        }
    }

    // ----- Stars and tags -----

    var ratings by mutableStateOf(Rating.mapFrom(prefs.getString("ratings", null)))
        private set

    fun rate(uri: String, rating: Rating) {
        ratings = if (rating.isEmpty) ratings - uri else ratings + (uri to rating)
        prefs.edit().putString("ratings", Rating.store(ratings)).apply()
    }

    /** Every tag given so far, for the filter. */
    val allTags: List<String> get() = ratings.values.flatMap { it.tags }.distinctBy { it.lowercase() }.sorted()

    // ----- Tired of a song -----

    /** Leaves [song] out of what plays for [days] days. */
    fun snooze(song: Song, days: Int) {
        val until = System.currentTimeMillis() + days * 24L * 60 * 60 * 1000
        saveBlocklist(blocklist.current().copy(snoozed = blocklist.snoozed + (song.uri to ("${song.name} · ${song.artists}" to until))))
        notice = Notice(text(R.string.snoozed_for, days))
    }

    // ----- Albums to hear later -----

    var listenLater by mutableStateOf(
        runCatching { JSONArray(prefs.getString("listen_later", "[]")) }.getOrNull().objects().mapNotNull(::collectionFromJson),
    )
        private set

    fun setListenLater(album: Collection, on: Boolean) {
        listenLater = if (on) listOf(album) + listenLater.filterNot { it.uri == album.uri } else listenLater.filterNot { it.uri == album.uri }
        prefs.edit().putString("listen_later", JSONArray(listenLater.map(::collectionToJson)).toString()).apply()
    }

    /** Opens and plays an album picked at random from the saved and the ones to hear later. */
    fun randomAlbum() {
        val album = (albums + listenLater).distinctBy { it.uri }.randomOrNull() ?: return
        open(album)
        play(album, null)
    }

    // ----- Lists made on the phone -----

    private fun virtual(id: Int, key: String) = Collection(
        id = key, uri = "spotifast:$key", name = text(id), subtitle = "", imageUrl = null, kind = Collection.Kind.Virtual,
    )

    val history: Collection get() = virtual(R.string.history, "history")
    val orphans: Collection get() = virtual(R.string.liked_not_in_playlists, "orphans")
    val releasesFeed: Collection get() = virtual(R.string.new_releases, "releases")
    val smartPage: Collection get() = virtual(R.string.smart_playlists, "smart")

    private fun loadVirtual(collection: Collection) = viewModelScope.launch {
        when (collection.id) {
            "history" -> songs[collection.uri] = withContext(Dispatchers.Default) {
                PlayLog.plays().filterNot { hideTalk && isTalk(it.uri) }.mapIndexed { i, play -> play.toSong(i) }
            }
            "orphans" -> {
                songs.remove(collection.uri)
                try {
                    val liked = songs[liked.uri] ?: Spotify.likedSongs().also { songs[liked.uri] = it }
                    val inPlaylists = allPlaylistSongs { done, total -> songsLoading[collection.uri] = done to total }
                    songs[collection.uri] = liked.filterNot { it.uri in inPlaylists.keys }
                } catch (e: Exception) {
                    songs[collection.uri] = emptyList()
                    failed(e)
                } finally {
                    songsLoading.remove(collection.uri)
                }
            }
            "releases" -> loadReleasesFeed()
        }
    }

    /**
     * Which of the account's own and shared playlists hold each song, by
     * URI, reading the songs of those not read yet, [onProgress] as it goes.
     */
    private suspend fun allPlaylistSongs(onProgress: (Int, Int) -> Unit): Map<String, List<Collection>> {
        val lists = editablePlaylists
        val index = HashMap<String, MutableList<Collection>>()
        lists.forEachIndexed { i, playlist ->
            onProgress(i, lists.size)
            val list = songs[playlist.uri] ?: runCatching { Spotify.songs(playlist) }.getOrNull()?.also {
                if (stack.none { open -> open.uri == playlist.uri }) songs[playlist.uri] = it
            }.orEmpty()
            list.forEach { song -> index.getOrPut(song.uri) { mutableListOf() }.let { if (playlist !in it) it += playlist } }
        }
        return index
    }

    /** The playlists holding the song asked about, null while being found. */
    var containing by mutableStateOf<Pair<Song, List<Collection>?>?>(null)

    fun findPlaylistsWith(song: Song) = viewModelScope.launch {
        containing = song to null
        val index = allPlaylistSongs { _, _ -> }
        if (containing?.first == song) containing = song to index[song.uri].orEmpty()
    }

    // ----- New releases -----

    var releasesFeedItems by mutableStateOf<List<Collection>?>(null)
        private set
    private var releasesFeedJob: Job? = null

    /**
     * The newest albums and singles of the artists the account follows,
     * newest first, a few artists at a time, once per session.
     */
    fun loadReleasesFeed() {
        if (releasesFeedItems != null || releasesFeedJob?.isActive == true) return
        releasesFeedJob = viewModelScope.launch {
            val artists = runCatching { Spotify.followedArtists(max = 60) }.getOrDefault(emptyList())
            val found = mutableListOf<Collection>()
            for (batch in artists.chunked(4)) {
                val pages = kotlinx.coroutines.coroutineScope {
                    batch.map { artist ->
                        async { runCatching { Spotify.newestReleases(artist.id) }.getOrDefault(emptyList()) }
                    }.map { it.await() }
                }
                pages.forEach { found += it }
                releasesFeedItems = found.distinctBy { it.uri }.sortedByDescending { it.releaseDate ?: "" }
            }
            releasesFeedItems = found.distinctBy { it.uri }.sortedByDescending { it.releaseDate ?: "" }
        }
    }

    // ----- Playlist tools -----

    /** Removes the second and later copies of each song listed more than once. */
    fun removeDuplicates(collection: Collection) {
        val before = songs[collection.uri]?.sortedBy { it.order } ?: return
        val firsts = duplicates(before)
        if (firsts.isEmpty()) {
            notice = Notice(text(R.string.no_duplicates))
            return
        }
        val kept = before.filterIndexed { i, song -> song.uri !in firsts || firsts[song.uri] == i }
        songs[collection.uri] = kept.mapIndexed { i, song -> song.copy(order = i) }
        replace(collection.copy(total = kept.size))
        viewModelScope.launch {
            try {
                // Spotify removes a song by URI, every copy. With every copy of
                // each gone, one goes back where the first was, from the top down.
                Spotify.removeSongs(collection.id, firsts.keys.toList())
                for ((place, uri) in kept.withIndex().filter { it.value.uri in firsts }.map { it.index to it.value.uri }) {
                    Spotify.addSongs(collection.id, listOf(uri), position = place)
                }
                notice = Notice(plural(R.plurals.duplicates_removed, before.size - kept.size))
            } catch (e: Exception) {
                songs[collection.uri] = before
                failed(e)
            }
        }
    }

    /** Likes every song of [collection]. */
    fun likeAll(collection: Collection) = viewModelScope.launch {
        try {
            val list = songs[collection.uri] ?: Spotify.songs(collection)
            val uris = list.filter { it.uri.startsWith("spotify:track:") }.map { it.uri }.distinct()
            Spotify.saveToLibrary(uris, save = true)
            uris.forEach { likedSongs[it] = true }
            forget(liked)
            notice = Notice(plural(R.plurals.liked_count, uris.size))
        } catch (e: Exception) {
            failed(e)
        }
    }

    /** Makes a playlist of what plays now and what is queued. */
    fun saveQueue(songs: List<Song>) {
        val uris = songs.filter { it.uri.startsWith("spotify:") }.map { it.uri }
        if (uris.isEmpty()) return
        val name = text(R.string.queue_playlist_name, java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date()))
        createPlaylist(name, "", false, uris) { notice = Notice(text(R.string.playlist_created, it.name)) }
    }

    /**
     * Makes a playlist from an M3U or CSV file: each track is looked for
     * in Spotify by title and artist; those not found are counted.
     */
    fun importPlaylist(target: android.net.Uri, fileName: String) = viewModelScope.launch {
        val app = getApplication<Application>()
        try {
            val text = io { app.contentResolver.openInputStream(target)?.use { String(it.readBytes(), Charsets.UTF_8) } } ?: return@launch
            val tracks = parseImport(text)
            if (tracks.isEmpty()) {
                error = text(R.string.import_nothing)
                return@launch
            }
            val uris = mutableListOf<String>()
            tracks.forEachIndexed { i, track ->
                busy = text(R.string.importing, i + 1, tracks.size)
                busyJob = coroutineContext[Job]
                ensureActive()
                runCatching { Spotify.findTrack(track.title, track.artist) }.getOrNull()?.let { uris += it }
            }
            busy = null
            val name = fileName.substringBeforeLast('.').ifBlank { text(R.string.imported_playlist) }
            try {
                open(makePlaylist(name, "", false, uris.distinct()))
                notice = Notice(text(R.string.imported, uris.size, tracks.size))
            } catch (e: Exception) {
                val until = limitedUntil(e.message ?: "") ?: throw e
                // The songs were found: only making the playlist waits.
                pendingImports = pendingImports + PendingImport(name, uris.distinct(), tracks.size)
                notice = Notice(text(R.string.import_waiting, name, clock(until)))
                makePendingImports(after = until)
            }
        } catch (e: Exception) {
            failed(e)
        } finally {
            busy = null
        }
    }

    /** An imported playlist Spotify would not let the app make yet. */
    data class PendingImport(val name: String, val uris: List<String>, val read: Int)

    private var pendingImports: List<PendingImport>
        get() = runCatching {
            JSONArray(prefs.getString("pending_imports", "[]")).objects().map {
                PendingImport(it.getString("name"), it.getJSONArray("uris").let { a -> List(a.length(), a::getString) }, it.optInt("read"))
            }
        }.getOrDefault(emptyList())
        set(value) {
            val json = JSONArray(value.map { JSONObject().put("name", it.name).put("uris", JSONArray(it.uris)).put("read", it.read) })
            prefs.edit().putString("pending_imports", json.toString()).apply()
        }

    private var makingPending = false

    /**
     * Makes the imported playlists that are waiting, once Spotify allows
     * it: at [after] (a Unix time) when known, otherwise now.
     */
    private fun makePendingImports(after: Long? = null) {
        if (makingPending || pendingImports.isEmpty()) return
        makingPending = true
        viewModelScope.launch {
            try {
                val wait = (after ?: 0L) * 1000 - System.currentTimeMillis()
                if (wait > 0) delay(wait + 5_000)
                for (pending in pendingImports) {
                    try {
                        makePlaylist(pending.name, "", false, pending.uris)
                        pendingImports = pendingImports - pending
                        notice = Notice(text(R.string.imported, pending.uris.size, pending.read))
                    } catch (e: Exception) {
                        // Still refused: the next launch or library load tries again.
                        break
                    }
                }
            } finally {
                makingPending = false
            }
        }
    }

    // ----- Smart playlists -----

    var smartRules by mutableStateOf(SmartRules.listFrom(prefs.getString("smart_playlists", null)))
        private set

    private fun storeSmart(list: List<SmartRules>) {
        smartRules = list
        prefs.edit().putString("smart_playlists", SmartRules.store(list)).apply()
    }

    /** Saves [rules] (replacing [old], if any) and writes its playlist to Spotify. */
    fun saveSmart(rules: SmartRules, old: SmartRules? = null) {
        val kept = rules.copy(playlistId = old?.playlistId)
        storeSmart(smartRules.map { if (it == old) kept else it }.let { if (old == null) it + kept else it })
        viewModelScope.launch { writeSmart(kept) }
    }

    fun deleteSmart(rules: SmartRules) = storeSmart(smartRules - rules)

    /** Writes every smart playlist again; with [onlyStale], those not written for a day. */
    fun refreshSmartPlaylists(onlyStale: Boolean = false) = viewModelScope.launch {
        val day = 24L * 60 * 60 * 1000
        smartRules.filter { !onlyStale || System.currentTimeMillis() - it.updatedAt > day }.forEach { writeSmart(it) }
    }

    private suspend fun writeSmart(rules: SmartRules) {
        try {
            val liked = songs[liked.uri] ?: Spotify.likedSongs().also { songs[liked.uri] = it }
            val plays = withContext(Dispatchers.Default) { playCounts(PlayLog.plays()) }
            val chosen = withContext(Dispatchers.Default) { applyRules(rules, liked, plays, ratings) }.map { it.uri }
            var id = rules.playlistId?.takeIf { pid -> playlists.any { it.id == pid } }
            if (id == null) {
                val made = Spotify.createPlaylist(rules.name, text(R.string.smart_description), false).copy(
                    ownerId = userId, subtitle = userName ?: userId ?: "", public = false, canEdit = true,
                )
                playlists = listOf(made) + playlists
                id = made.id
            }
            Spotify.replaceSongs(id, chosen)
            val written = rules.copy(playlistId = id, updatedAt = System.currentTimeMillis())
            storeSmart(smartRules.map { if (it.name == rules.name && it.playlistId == rules.playlistId) written else it })
            playlists.firstOrNull { it.id == id }?.let { forget(it); replace(it.copy(total = chosen.size)) }
        } catch (e: Exception) {
            failed(e)
        }
    }

    // ----- Choices the listener makes for the whole app -----

    /** Hides podcasts and audiobooks everywhere: library, Home, stats and history. */
    var hideTalk by mutableStateOf(prefs.getBoolean("hide_talk", false))
        private set

    fun chooseHideTalk(on: Boolean) {
        hideTalk = on
        if (on && libraryShow == LibraryShow.Podcasts) libraryShow = LibraryShow.All
        prefs.edit().putBoolean("hide_talk", on).apply()
        stats.clear()
    }

    /** Shows the lists the app makes (on this phone, smart, releases, orphans, history) in the library. */
    var showSpecial by mutableStateOf(prefs.getBoolean("show_special", false))
        private set

    fun chooseShowSpecial(on: Boolean) {
        showSpecial = on
        prefs.edit().putBoolean("show_special", on).apply()
    }

    /** Skips songs marked explicit, from whatever starts them. */
    var skipExplicit by mutableStateOf(prefs.getBoolean("skip_explicit", false))
        private set

    fun chooseSkipExplicit(on: Boolean) {
        skipExplicit = on
        prefs.edit().putBoolean("skip_explicit", on).apply()
        applyEdition()
    }

    /** Of a record or song Spotify has both explicit and clean, shows only the explicit one. */
    var onlyExplicitEdition by mutableStateOf(prefs.getBoolean("only_explicit_edition", false))
        private set

    fun chooseOnlyExplicitEdition(on: Boolean) {
        onlyExplicitEdition = on
        prefs.edit().putBoolean("only_explicit_edition", on).apply()
        applyEdition()
    }

    init {
        applyEdition()
    }

    /** Tells [Spotify] which edition to keep, and forgets lists made with the other choice. */
    private fun applyEdition() {
        val edition = when {
            skipExplicit -> Edition.Clean
            onlyExplicitEdition -> Edition.Explicit
            else -> Edition.Both
        }
        if (edition == Spotify.edition) return
        Spotify.edition = edition
        releases.clear()
        results = SearchResults()
    }

    /** Private listening: plays are not written to this phone's history while on. */
    var privateListening by mutableStateOf(prefs.getLong("private_since", 0L) > 0L)
        private set

    private fun loadPrivate() = PlayLog.loadPrivate(prefs)

    fun choosePrivateListening(on: Boolean) {
        val now = System.currentTimeMillis()
        val edit = prefs.edit()
        if (on) {
            edit.putLong("private_since", now)
        } else {
            val since = prefs.getLong("private_since", 0L)
            if (since > 0) {
                // Spotify may report a play from then a while later; it stays out.
                val ranges = (PlayLog.privateRanges + listOf(since..now)).takeLast(50)
                edit.putString("private_ranges", JSONArray(ranges.map { JSONObject().put("from", it.first).put("to", it.last) }).toString())
            }
            edit.putLong("private_since", 0L)
        }
        edit.apply()
        privateListening = on
        loadPrivate()
    }

    /** Forgets one play shown in the history. */
    fun removeFromHistory(song: Song) {
        val at = song.addedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return
        PlayLog.remove(song.uri, at)
        songs[history.uri] = songs[history.uri].orEmpty().filterNot { it.uri == song.uri && it.addedAt == song.addedAt }
        refreshHeard()
    }

    // ----- Folders made on this phone -----

    var folders by mutableStateOf(Folder.listFrom(prefs.getString("folders", null)))
        private set

    private fun storeFolders(list: List<Folder>) {
        folders = list
        prefs.edit().putString("folders", Folder.store(list)).apply()
    }

    /** Makes a folder named [name] holding [playlists]. */
    fun createFolder(name: String, playlists: List<String>) {
        val id = java.util.UUID.randomUUID().toString().take(8)
        storeFolders(moveIntoFolder(folders + Folder(id, name.trim()), id, playlists))
    }

    fun moveToFolder(folder: Folder, playlists: List<String>) = storeFolders(moveIntoFolder(folders, folder.id, playlists))

    fun removeFromFolder(folder: Folder, playlist: String) =
        storeFolders(folders.map { if (it.id == folder.id) it.copy(playlists = it.playlists - playlist) else it })

    fun renameFolder(folder: Folder, name: String) =
        storeFolders(folders.map { if (it.id == folder.id) it.copy(name = name.trim()) else it })

    fun deleteFolder(folder: Folder) {
        storeFolders(folders - folder)
        if (stack.lastOrNull()?.uri == folder.asCollection().uri) back()
    }

    fun setFolderCover(folder: Folder, picture: android.net.Uri) = viewModelScope.launch {
        val app = getApplication<Application>()
        val jpeg = withContext(Dispatchers.Default) { runCatching { coverJpeg(app, picture) }.getOrNull() }
        if (jpeg == null) {
            error = text(R.string.cover_unreadable)
            return@launch
        }
        val dir = java.io.File(app.filesDir, "folders")
        val file = java.io.File(dir, "${folder.id}-${System.currentTimeMillis()}.jpg")
        io {
            dir.mkdirs()
            dir.listFiles { f -> f.name.startsWith("${folder.id}-") }?.forEach { it.delete() }
            file.writeBytes(jpeg)
        }
        storeFolders(folders.map { if (it.id == folder.id) it.copy(imageUrl = android.net.Uri.fromFile(file).toString()) else it })
    }

    fun folderOf(collection: Collection): Folder? = folders.firstOrNull { it.id == collection.id }

    // ----- Genres -----

    /** Each artist's genres, by URI, as Spotify gave them; kept between launches. */
    var genres by mutableStateOf<Map<String, List<String>>>(
        runCatching { JSONObject(prefs.getString("artist_genres", "{}")!!) }.getOrNull()?.let { o ->
            o.keys().asSequence().associateWith { o.optJSONArray(it).strings() }
        } ?: emptyMap(),
    )
        private set

    private var genresJob: Job? = null

    /** Asks Spotify for the genres of the artists in [uris] not known yet, a few at a time. */
    suspend fun learnGenres(uris: kotlin.collections.Collection<String>, onProgress: (Int, Int) -> Unit = { _, _ -> }) {
        val missing = uris.filter { it.startsWith("spotify:artist:") && it !in genres }.distinct()
        val found = genres.toMutableMap()
        for ((i, batch) in missing.chunked(5).withIndex()) {
            onProgress(i * 5, missing.size)
            val answers = kotlinx.coroutines.coroutineScope {
                batch.map { uri -> async { uri to runCatching { Spotify.artistGenres(uri) }.getOrNull() } }.map { it.await() }
            }
            answers.forEach { (uri, list) -> if (list != null) found[uri] = list }
            genres = found.toMap()
            // Kept as it arrives, so what was learned is never asked again.
            prefs.edit().putString("artist_genres", JSONObject(genres.mapValues { JSONArray(it.value) }).toString()).apply()
            // Spotify refusing means its rate limit: stop, and learn the rest another time.
            if (answers.any { it.second == null }) break
        }
    }

    /** Fetches the genres of the saved albums' artists, for the albums' filters. */
    fun loadAlbumGenres() {
        if (genresJob?.isActive == true) return
        genresJob = viewModelScope.launch { learnGenres(albums.mapNotNull { it.artistUris.firstOrNull() }) }
    }

    var albumDecade by mutableStateOf<Int?>(null)
    var albumGenre by mutableStateOf<String?>(null)

    /** The genre an album is filed under: its first artist's first one. */
    fun genreOf(album: Collection): String? = album.artistUris.firstOrNull()?.let { genres[it]?.firstOrNull() }

    /** Plays [shown] with songs of one genre kept together. */
    fun playByGenre(shown: List<Song>) = viewModelScope.launch {
        busy = text(R.string.reading_genres)
        try {
            learnGenres(shown.mapNotNull { it.artistUris.firstOrNull() }) { done, total -> busy = text(R.string.reading_genres_of, done, total) }
        } finally {
            busy = null
        }
        val plays = withContext(Dispatchers.Default) { lastPlays(PlayLog.plays()) }
        val order = withContext(Dispatchers.Default) {
            genreShuffle(shown.filter { it.playable && !blocklist.blocks(it) && !it.isLocal() }, genres, plays)
        }
        playList(order, 0)
    }

    // ----- Shuffle across many -----

    /**
     * Plays the songs of every collection in [collections] together, each
     * once, in Spotifast's own shuffle; with none, the whole library.
     */
    fun shuffleTogether(collections: List<Collection>) = viewModelScope.launch {
        val chosen = collections.ifEmpty { listOf(liked) + playlists + albums }
            .filter { it.kind != Collection.Kind.Show && it.kind != Collection.Kind.Folder }
        val all = mutableListOf<Song>()
        try {
            chosen.forEachIndexed { i, collection ->
                busy = text(R.string.gathering_songs, i + 1, chosen.size)
                busyJob = coroutineContext[Job]
                ensureActive()
                all += songs[collection.uri] ?: runCatching { Spotify.songs(collection) }.getOrNull().orEmpty()
            }
        } finally {
            busy = null
        }
        val pool = all.filter { it.playable && !it.isLocal() && !blocklist.blocks(it) && !(skipExplicit && it.explicit) }.distinctBy { it.uri }
        if (pool.isEmpty()) return@launch
        val plays = withContext(Dispatchers.Default) { lastPlays(PlayLog.plays()) }
        // A few thousand songs keep the player's list quick to load.
        val order = withContext(Dispatchers.Default) { smartShuffle(pool, plays) }.take(SHUFFLE_TOGETHER_MAX)
        playList(order, 0)
    }

    /** Opens the folders' playlists given by [collections] as their playlists, for [shuffleTogether]. */
    fun expandFolders(collections: List<Collection>): List<Collection> = collections.flatMap { c ->
        folderOf(c)?.takeIf { c.kind == Collection.Kind.Folder }?.playlists?.mapNotNull { uri -> playlists.firstOrNull { it.uri == uri } } ?: listOf(c)
    }

    // ----- Play next -----

    /** The list of songs Spotifast last handed the player, in its order, to change for "play next". */
    private var handedList: List<String>? = null

    /**
     * Puts [song] right after the one playing. When Spotifast handed the
     * player the list, the list is loaded again with the song in place, the
     * playing song carrying on where it is; otherwise it goes to Spotify's
     * queue, which plays before the rest of a playlist anyway.
     */
    fun playNext(song: Song) {
        val list = handedList
        val current = player.track?.uri
        val at = list?.indexOf(current) ?: -1
        if (list == null || at < 0 || song.isLocal()) {
            queue(song)
            notice = Notice(text(R.string.added_to_queue))
            return
        }
        val next = insertNext(list, at, song.uri)
        handedList = next
        val command = JSONObject().put("cmd", "load").put("uris", JSONArray(next)).put("index", at)
            .put("position_ms", player.positionNow().coerceAtLeast(0))
        send(command)
        notice = Notice(text(R.string.plays_next, song.name))
    }

    // ----- Credits -----

    /** The credits asked for: the song, and its roles once read (null while reading). */
    var credits by mutableStateOf<Pair<String, List<CreditRole>?>?>(null)

    fun showCredits(uri: String, title: String) = viewModelScope.launch {
        credits = title to null
        val roles = try {
            parseCredits(Spotify.session("credits", uri).toString())
        } catch (e: Exception) {
            emptyList()
        }
        if (credits?.first == title) credits = title to roles
    }

    // ----- Everywhere a song is -----

    /** Removes [song] from every playlist in [lists] the account may edit. */
    fun removeEverywhere(song: Song, lists: List<Collection>) = viewModelScope.launch {
        val editable = lists.filter { it.editableBy(me) && it.kind == Collection.Kind.Playlist }
        try {
            editable.forEach { playlist ->
                Spotify.removeSongs(playlist.id, listOf(song.uri))
                songs[playlist.uri]?.let { list -> songs[playlist.uri] = list.filterNot { it.uri == song.uri } }
                replace(playlist.copy(total = (playlist.total - 1).coerceAtLeast(0)))
            }
            notice = Notice(plural(R.plurals.removed_from_playlists, editable.size))
        } catch (e: Exception) {
            failed(e)
        }
    }

    // ----- A whole discography -----

    /** Gathers every song of [artist] in [groups] and offers to add them to playlists. */
    fun addDiscography(artist: Collection, groups: Set<ReleaseGroup>) = viewModelScope.launch {
        try {
            busy = text(R.string.gathering_releases)
            val releases = groups.flatMap { Spotify.artistReleases(artist.id, it) }.distinctBy { it.uri }
            val uris = mutableListOf<String>()
            releases.sortedBy { it.releaseDate ?: "" }.forEachIndexed { i, release ->
                busy = text(R.string.gathering_songs, i + 1, releases.size)
                busyJob = coroutineContext[Job]
                ensureActive()
                val tracks = runCatching { Spotify.songs(release) }.getOrNull().orEmpty()
                // A release the artist only appears on gives just the artist's songs.
                uris += tracks.filter { release.group != "appears_on" || artist.uri in it.artistUris }.map { it.uri }
            }
            busy = null
            if (uris.isEmpty()) notice = Notice(text(R.string.nothing_found)) else adding = uris.distinct()
        } catch (e: Exception) {
            failed(e)
        } finally {
            busy = null
        }
    }

    // ----- Bells: new releases and new songs in playlists -----

    var watchedArtists by mutableStateOf(Watched.mapFrom(prefs.getString("watch_artists", null)))
        private set
    var watchedPlaylists by mutableStateOf(Watched.mapFrom(prefs.getString("watch_playlists", null)))
        private set

    /** Rings or silences the bell of an artist: a notification for each new release. */
    fun watchArtist(artist: Collection, on: Boolean) = viewModelScope.launch {
        if (on) {
            // What is out now is not news.
            val now = runCatching { Watcher.releasesNow(artist.uri) }.getOrDefault(emptyList())
            watchedArtists = watchedArtists + (artist.uri to Watched(artist.name, now.map { it.uri }))
        } else {
            watchedArtists = watchedArtists - artist.uri
        }
        prefs.edit().putString("watch_artists", Watched.store(watchedArtists)).apply()
        Watcher.schedule(getApplication())
    }

    /** Rings or silences the bell of a playlist: a notification when it gains songs. */
    fun watchPlaylist(playlist: Collection, on: Boolean) = viewModelScope.launch {
        if (on) {
            val (snapshot, name, total) = runCatching { Spotify.playlistSnapshot(playlist.id) }.getOrNull()
                ?: Triple("", playlist.name, playlist.total)
            watchedPlaylists = watchedPlaylists + (playlist.id to Watched(name.ifBlank { playlist.name }, listOf(snapshot, total.toString())))
        } else {
            watchedPlaylists = watchedPlaylists - playlist.id
        }
        prefs.edit().putString("watch_playlists", Watched.store(watchedPlaylists)).apply()
        Watcher.schedule(getApplication())
    }

    /** Opens the album or playlist in [uri], as a notification names it. */
    fun openUri(uri: String, name: String) {
        val parts = uri.split(":")
        if (parts.size != 3) return
        val known = (playlists + albums).firstOrNull { it.uri == uri }
        val kind = if (parts[1] == "playlist") Collection.Kind.Playlist else Collection.Kind.Album
        open(known ?: Collection(id = parts[2], uri = uri, name = name, subtitle = "", imageUrl = null, kind = kind))
    }

    // ----- Your top as a playlist -----

    /** Makes a playlist of the top songs of the period on screen. */
    fun saveTopAsPlaylist() {
        val period = statsPeriod
        val top = stats[period]?.songs?.map { it.song.uri }?.filter { it.startsWith("spotify:track:") }.orEmpty()
        if (top.isEmpty()) return
        val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date())
        createPlaylist(text(R.string.top_playlist_name, text(period.label), date), text(R.string.top_playlist_description), false, top) {
            notice = Notice(text(R.string.playlist_created, it.name))
        }
    }

    fun open(collection: Collection) {
        songFilter = SongFilter()
        refreshHeard()
        if (collection.kind == Collection.Kind.Folder) {
            stack.add(collection)
            return
        }
        if (collection.kind == Collection.Kind.Virtual) {
            stack.add(collection)
            loadVirtual(collection)
            return
        }
        if (collection.kind == Collection.Kind.Local) {
            stack.add(collection)
            loadLocal()
            return
        }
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
            then(makePlaylist(name, description, public, uris))
        } catch (e: Exception) {
            failed(e)
        }
    }

    /** Makes a playlist in the account with [uris] in it, and lists it. */
    private suspend fun makePlaylist(name: String, description: String, public: Boolean, uris: List<String>): Collection {
        val created = Spotify.createPlaylist(name.trim(), description.trim(), public).copy(
            ownerId = userId,
            subtitle = userName ?: userId ?: "",
            public = public,
            canEdit = true,
        )
        playlists = listOf(created) + playlists.map { it.copy(order = it.order + 1) }
        songs[created.uri] = emptyList()
        if (uris.isNotEmpty()) addTo(listOf(created), uris)
        return created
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
        val oldShows = shows
        playlists = playlists.filterNot { it.uri in uris }
        albums = albums.filterNot { it.uri in uris }
        shows = shows.filterNot { it.uri in uris }
        while (stack.isNotEmpty() && stack.last().uri in uris) stack.removeAt(stack.lastIndex)
        viewModelScope.launch {
            try {
                Spotify.saveToLibrary(uris.toList(), save = false)
                notice = Notice(plural(R.plurals.removed_from_library, items.size)) {
                    Spotify.saveToLibrary(uris.toList(), save = true)
                    playlists = oldPlaylists
                    albums = oldAlbums
                    shows = oldShows
                }
            } catch (e: Exception) {
                playlists = oldPlaylists
                albums = oldAlbums
                shows = oldShows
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

    /** Search filters: years ("1990" or "1990-1999"), a genre, and other takes of songs left out. */
    var searchYears by mutableStateOf("")
    var searchGenre by mutableStateOf("")
    var searchHideVersions by mutableStateOf(false)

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
                results = Spotify.search(searchQuery(text, searchYears, searchGenre))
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
            if (force) io { Native.forget("/me/top,/me/player") }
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
                            statsFromPlays(PlayLog.plays().filterNot { hideTalk && isTalk(it.uri) }, weekAgo, known)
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

    // ----- The free mode: playing through the Spotify app -----

    /** Plays through the Spotify app on the phone, for Free accounts; see [SpotifyApp]. */
    var spotifyAppMode by mutableStateOf(SpotifyApp.active)
        private set

    /** Spotify's plan for this account: premium, free or open, once read. */
    var accountProduct by mutableStateOf<String?>(null)
        private set

    /** The steps that let Spotifast control the Spotify app, while shown. */
    var spotifyAppSetup by mutableStateOf(false)

    /** Something can play: this phone's player is set up, or the Spotify app does it. */
    val canPlay: Boolean get() = status.playbackSignedIn || spotifyAppMode

    private suspend fun readAccount() {
        accountProduct = runCatching { Spotify.me().optString("product").takeIf { it.isNotBlank() } }.getOrNull()
    }

    fun chooseSpotifyAppMode(on: Boolean) {
        prefs.edit().putBoolean(SpotifyApp.PREF, on).apply()
        SpotifyApp.active = on
        spotifyAppMode = on
        player = PlayerState()
        viewModelScope.launch {
            if (on) {
                // Spotify's own app plays now; this phone's player stops.
                runCatching { io { Native.command("""{"cmd":"pause"}""") } }
                try {
                    connectSpotifyApp()
                    notice = Notice(text(R.string.spotify_app_on))
                } catch (e: Exception) {
                    failed(e)
                    spotifyAppSetup = true
                }
            } else {
                SpotifyApp.disconnect()
                if (status.playbackSignedIn) connectQuietly()
            }
        }
    }

    private suspend fun connectSpotifyApp() {
        val clientId = status.clientId ?: throw RuntimeException(text(R.string.spotify_app_no_client))
        busy = text(R.string.spotify_app_connecting)
        try {
            SpotifyApp.connect(getApplication(), clientId, io.github.batatinha.spotifast.ui.REDIRECT_URI)
        } finally {
            busy = null
        }
    }

    /** Connects again from the setup steps, and closes them once it works. */
    fun retrySpotifyApp() = viewModelScope.launch {
        try {
            connectSpotifyApp()
            spotifyAppSetup = false
            notice = Notice(text(R.string.spotify_app_on))
        } catch (e: Exception) {
            failed(e)
        }
    }

    private suspend fun ensureConnected() {
        if (spotifyAppMode) {
            if (!SpotifyApp.connected) connectSpotifyApp()
            return
        }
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
        PlayerWidget.render(getApplication(), reported)
        // A blocked song or artist is skipped as soon as it starts, from
        // whatever told this phone to play it.
        val track = reported.track
        val unwanted = track != null && (blocklist.blocks(track) || (skipExplicit && track.explicit))
        if (track != null && reported.playing && !reported.loading && unwanted && skippedBlocked != track.uri) {
            skippedBlocked = track.uri
            next()
        }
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
            io { Playback.command(json.toString()) }
            // Ask often for a moment, so the result appears as soon as the
            // player has it rather than at the next half-second poll.
            repeat(FAST_POLLS) {
                report(PlayerState.parse(io { Playback.state() }))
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
        if (collection.kind == Collection.Kind.Local) {
            playLocal(shown, index ?: 0)
            return
        }
        // An artist's context ignores the song chosen, so its top songs go as a list.
        // Spotify's context would play blocked songs, so a list with any goes song by song.
        val blocks = shown.any { blocklist.blocks(it) }
        val listed = collection.kind == Collection.Kind.Artist || collection.kind == Collection.Kind.Virtual
        // A Free account in the Spotify app plays whole lists only, so the
        // list itself goes, whatever the order on screen.
        if (spotifyAppMode && !SpotifyApp.canPlayOnDemand && collection.kind != Collection.Kind.Virtual) {
            play(collection, null, shuffle = true)
            return
        }
        // App Remote plays a context from the beginning, ignoring its URI offset.
        val needsRow = spotifyAppMode && index != null
        if (!needsRow && songSort == SongSort.Default && !songFilter.active && !blocks && !listed) {
            play(collection, index?.let { shown.getOrNull(it) }, shuffle)
            return
        }
        playList(shown, index, shuffle)
    }

    /** Plays [shown] as a list of songs, in the order on screen, from [index]. */
    private fun playList(shown: List<Song>, index: Int?, shuffle: Boolean = false) {
        if (!canPlay) {
            error = text(R.string.set_up_playback_first)
            return
        }
        val (playable, start) = playbackRows(shown, index) {
            blocklist.blocks(it) || (skipExplicit && it.explicit)
        } ?: return
        val uris = JSONArray()
        playable.forEach { uris.put(it.uri) }
        val command = JSONObject().put("cmd", "load").put("uris", uris).put("shuffle", shuffle)
        if (!shuffle) command.put("index", start)
        handedList = if (shuffle) null else playable.map { it.uri }
        if (shuffle) {
            send(command)
        } else {
            val (shows, expect) = starting(playable[start])
            send(command, shows, expect)
        }
    }

    /** Plays [song] within [collection], or on its own when there is none. */
    fun play(collection: Collection?, song: Song?, shuffle: Boolean = false) {
        if (!canPlay) {
            error = text(R.string.set_up_playback_first)
            return
        }
        handedList = null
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
    fun queue(song: Song) {
        // Spotify's queue takes only Spotify's songs.
        if (song.isLocal()) {
            error = text(R.string.local_no_queue)
            return
        }
        send(JSONObject().put("cmd", "queue").put("uri", song.uri))
    }
    fun transfer() = send(JSONObject().put("cmd", "transfer"))
}

const val SLEEP_END_OF_SONG = -1

/** How long the sleep timer takes to fade the music out. */
const val SLEEP_FADE_MS = 30_000L

/** At most this many songs go to the player when many lists are shuffled together. */
const val SHUFFLE_TOGETHER_MAX = 2_000

private fun songJson(song: Song): JSONObject = JSONObject()
    .put("uri", song.uri)
    .put("name", song.name)
    .put("artists", song.artists)
    .put("album", song.album)
    .put("duration_ms", song.durationMs)
    .put("added_at", song.addedAt)

/** A CSV field, quoted when it holds a comma, a quote or a line break. */
fun csvField(text: String): String =
    if (text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + text.replace("\"", "\"\"") + "\"" else text

// Count retained rows before the tap. Equal songs can occur more than once.
internal fun playbackRows(
    shown: List<Song>,
    index: Int?,
    blocked: (Song) -> Boolean,
): Pair<List<Song>, Int>? {
    if (index != null && index !in shown.indices) return null
    val playable = mutableListOf<Song>()
    var start = 0
    shown.forEachIndexed { row, song ->
        if (!song.playable || song.isLocal()) {
            if (row == index) return null
        } else if (row == index || !blocked(song)) {
            if (row == index) start = playable.size
            playable.add(song)
        }
    }
    return if (playable.isEmpty()) null else playable to start
}
