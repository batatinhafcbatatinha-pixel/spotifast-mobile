package io.github.batatinha.spotifast

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.Capabilities
import com.spotify.protocol.types.Empty
import com.spotify.protocol.types.PlayerState as RemoteState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Playback through the Spotify app installed on the phone, with Spotify's
 * App Remote SDK. The Spotify app plays the audio, with its ads and the
 * limits of the account: a Free account plays playlists, albums and
 * artists shuffled, and cannot start one chosen song. This is the free
 * mode; librespot (the Rust core) stays the player for Premium.
 */
object SpotifyApp {
    /** On while the free mode is chosen; [Playback] then sends everything here. */
    @Volatile
    var active = false

    /** The application, for the messages; set when the app starts. */
    private var app: Context? = null

    /** Restores the free mode chosen before, so the widget and notification follow it at once. */
    fun init(context: Context) {
        app = context.applicationContext
        active = context.getSharedPreferences("view", Context.MODE_PRIVATE).getBoolean(PREF, false)
    }

    const val PREF = "spotify_app_mode"

    @Volatile
    private var remote: SpotifyAppRemote? = null

    @Volatile
    private var state: RemoteState? = null

    @Volatile
    private var stateAt = 0L

    @Volatile
    private var lastError: String? = null

    /** False until the Spotify app says otherwise: a Free account can't pick one song. */
    @Volatile
    var canPlayOnDemand = false
        private set

    private var stateSubscription: Subscription<RemoteState>? = null
    private var capabilitySubscription: Subscription<Capabilities>? = null

    val connected: Boolean get() = remote?.isConnected == true

    fun installed(context: Context): Boolean = SpotifyAppRemote.isSpotifyInstalled(context)

    /**
     * Connects to the Spotify app with the listener's own Client ID. The
     * first time, the Spotify app asks them to allow Spotifast.
     */
    suspend fun connect(context: Context, clientId: String, redirectUri: String) {
        if (connected) return
        val app = context.applicationContext
        this.app = app
        if (!installed(app)) throw RuntimeException(app.getString(R.string.spotify_app_missing))
        val connectedRemote = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val params = ConnectionParams.Builder(clientId)
                    .setRedirectUri(redirectUri)
                    .showAuthView(true)
                    .build()
                SpotifyAppRemote.connect(
                    app,
                    params,
                    object : Connector.ConnectionListener {
                        override fun onConnected(spotifyAppRemote: SpotifyAppRemote) {
                            if (cont.isActive) cont.resume(spotifyAppRemote)
                        }

                        override fun onFailure(error: Throwable) {
                            if (cont.isActive) cont.resumeWithException(RuntimeException(readable(app, error), error))
                        }
                    },
                )
            }
        }
        remote = connectedRemote
        lastError = null
        stateSubscription?.cancel()
        stateSubscription = connectedRemote.playerApi.subscribeToPlayerState()
            .setEventCallback { s ->
                state = s
                stateAt = System.currentTimeMillis()
            }
        capabilitySubscription?.cancel()
        capabilitySubscription = connectedRemote.userApi.subscribeToCapabilities()
            .setEventCallback { c -> canPlayOnDemand = c.canPlayOnDemand }
    }

    fun disconnect() {
        stateSubscription?.cancel()
        capabilitySubscription?.cancel()
        stateSubscription = null
        capabilitySubscription = null
        remote?.let { SpotifyAppRemote.disconnect(it) }
        remote = null
        state = null
    }

    /** The Spotify app's state in the core's JSON shape. */
    fun stateJson(): String {
        val s = state
        val t = s?.track
        return stateJson(
            connected = connected,
            playing = s != null && !s.isPaused,
            positionMs = s?.playbackPosition ?: 0,
            positionAt = if (s != null) stateAt else System.currentTimeMillis(),
            track = t?.let {
                RemoteTrack(
                    uri = it.uri ?: "",
                    title = it.name ?: "",
                    artists = it.artists.orEmpty().map { a -> a.name ?: "" }.ifEmpty { listOfNotNull(it.artist?.name) },
                    artistUris = it.artists.orEmpty().mapNotNull { a -> a.uri },
                    album = it.album?.name ?: "",
                    image = it.imageUri?.raw,
                    durationMs = it.duration,
                )
            },
            shuffle = s?.playbackOptions?.isShuffling == true,
            repeat = s?.playbackOptions?.repeatMode ?: REPEAT_OFF,
            error = lastError,
        )
    }

    /**
     * Runs a player command in the core's JSON shape. Throws with a message
     * fit to show when the Spotify app can't do it, such as one chosen song
     * on a Free account.
     */
    fun command(json: String) {
        val context = app ?: throw RuntimeException("The Spotify app is not connected.")
        val r = remote
        if (r == null || !r.isConnected) throw RuntimeException(context.getString(R.string.spotify_app_not_connected))
        val player = r.playerApi
        when (val step = plan(JSONObject(json), canPlayOnDemand, state?.isPaused != false)) {
            is Step.Play -> {
                watch(player.play(step.uri), context)
                if (step.thenShuffle != null) watch(player.setShuffle(step.thenShuffle), context)
                step.queue.forEach { watch(player.queue(it), context) }
            }
            Step.Resume -> watch(player.resume(), context)
            Step.Pause -> watch(player.pause(), context)
            Step.Next -> watch(player.skipNext(), context)
            Step.Prev -> watch(player.skipPrevious(), context)
            is Step.Seek -> watch(player.seekTo(step.ms), context)
            is Step.Shuffle -> watch(player.setShuffle(step.on), context)
            is Step.Repeat -> watch(player.setRepeat(step.mode), context)
            is Step.Queue -> watch(player.queue(step.uri), context)
            is Step.Refuse -> throw RuntimeException(context.getString(step.message))
            Step.Ignore -> Unit
        }
    }

    /** Keeps the Spotify app's refusal to show with the state. */
    private fun watch(call: CallResult<Empty>, context: Context) {
        call.setResultCallback { lastError = null }
            .setErrorCallback { e -> lastError = readable(context, e) }
    }

    private fun readable(context: Context, error: Throwable): String = when (error) {
        is CouldNotFindSpotifyApp -> context.getString(R.string.spotify_app_missing)
        is NotLoggedInException -> context.getString(R.string.spotify_app_signed_out)
        is UserNotAuthorizedException, is AuthenticationFailedException -> context.getString(R.string.spotify_app_refused)
        else -> listOfNotNull(context.getString(R.string.spotify_app_failed), error.message).joinToString(" ")
    }

    data class RemoteTrack(
        val uri: String,
        val title: String,
        val artists: List<String>,
        val artistUris: List<String>,
        val album: String,
        val image: String?,
        val durationMs: Long,
    )

    /** What one command becomes in the Spotify app. */
    sealed class Step {
        data class Play(val uri: String, val thenShuffle: Boolean? = null, val queue: List<String> = emptyList()) : Step()
        object Resume : Step()
        object Pause : Step()
        object Next : Step()
        object Prev : Step()
        data class Seek(val ms: Long) : Step()
        data class Shuffle(val on: Boolean) : Step()
        data class Repeat(val mode: Int) : Step()
        data class Queue(val uri: String) : Step()
        data class Refuse(val message: Int) : Step()
        object Ignore : Step()
    }

    /** At most this many songs after the first go to the Spotify app's queue. */
    const val QUEUE_MAX = 50

    /**
     * Plans one command. A Free account plays a playlist, album or artist
     * (Spotify shuffles it) but not one chosen song, so a list of songs
     * without its playlist is refused with a reason.
     */
    fun plan(o: JSONObject, onDemand: Boolean, paused: Boolean): Step = when (o.optString("cmd")) {
        "load" -> {
            val context = o.optString("context").takeIf { it.startsWith("spotify:") && !it.startsWith("spotify:local") }
            val rows = o.optJSONArray("uris")
            val index = o.optInt("index", 0)
            var selected = -1
            val uris = buildList {
                if (rows != null) for (i in 0 until rows.length()) {
                    val uri = rows.optString(i)
                    if (uri.startsWith("spotify:track:") || uri.startsWith("spotify:episode:")) {
                        if (i == index) selected = size
                        add(uri)
                    }
                }
            }
            val shuffle = o.optBoolean("shuffle")
            when {
                context != null -> Step.Play(context, thenShuffle = if (onDemand) shuffle else null)
                uris.isEmpty() -> Step.Ignore
                !onDemand -> Step.Refuse(R.string.spotify_app_free_needs_list)
                !shuffle && selected < 0 && o.has("index") -> Step.Ignore
                else -> {
                    val start = if (shuffle) uris.indices.random() else selected.coerceAtLeast(0)
                    val rest = (uris.drop(start + 1) + uris.take(start)).let { if (shuffle) it.shuffled() else it }
                    Step.Play(uris[start], queue = rest.take(QUEUE_MAX))
                }
            }
        }
        "toggle" -> if (paused) Step.Resume else Step.Pause
        "play" -> Step.Resume
        "pause" -> Step.Pause
        "next" -> Step.Next
        "prev" -> Step.Prev
        "seek" -> Step.Seek(o.optLong("ms"))
        "shuffle" -> Step.Shuffle(o.optBoolean("on"))
        "repeat" -> Step.Repeat(
            when (o.optString("mode")) {
                "track" -> REPEAT_ONE
                "context" -> REPEAT_ALL
                else -> REPEAT_OFF
            },
        )
        "queue" -> o.optString("uri").takeIf { it.isNotBlank() }?.let { Step.Queue(it) } ?: Step.Ignore
        // The Spotify app keeps its own volume and device.
        else -> Step.Ignore
    }

    // Spotify's Repeat constants, kept here so the plan is testable without the SDK.
    const val REPEAT_OFF = 0
    const val REPEAT_ONE = 1
    const val REPEAT_ALL = 2

    /** The state JSON from plain values; see [PlayerState.parse]. */
    fun stateJson(
        connected: Boolean,
        playing: Boolean,
        positionMs: Long,
        positionAt: Long,
        track: RemoteTrack?,
        shuffle: Boolean,
        repeat: Int,
        error: String?,
    ): String {
        val t = track?.takeIf { it.uri.isNotBlank() }?.let {
            JSONObject()
                .put("uri", it.uri)
                .put("title", it.title)
                .put("artists", JSONArray(it.artists))
                .put("artist_uris", JSONArray(it.artistUris))
                .put("album", it.album)
                .put("art_url", imageUrl(it.image))
                .put("duration_ms", it.durationMs)
        }
        return JSONObject()
            .put("connected", connected)
            .put("playing", playing)
            .put("loading", false)
            .put("position_ms", positionMs)
            .put("position_at", positionAt)
            .put("track", t ?: JSONObject.NULL)
            .put("shuffle", shuffle)
            .put(
                "repeat",
                when (repeat) {
                    REPEAT_ONE -> "track"
                    REPEAT_ALL -> "context"
                    else -> "off"
                },
            )
            .put("active_client", "Spotify")
            .put("error", error ?: JSONObject.NULL)
            .toString()
    }

    /** `spotify:image:<id>` as its address on Spotify's image server. */
    fun imageUrl(raw: String?): Any {
        if (raw == null || !raw.startsWith("spotify:image:")) return JSONObject.NULL
        val id = raw.removePrefix("spotify:image:")
        return if (id.matches(Regex("[0-9a-fA-F]{8,64}"))) "https://i.scdn.co/image/$id" else JSONObject.NULL
    }

    /**
     * The SHA-1 fingerprint of the key this build is signed with, as
     * Spotify's dashboard asks for it under Android packages.
     */
    fun fingerprint(context: Context): String? = runCatching {
        val pm = context.packageManager
        val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
        } ?: return null
        colonHex(MessageDigest.getInstance("SHA-1").digest(bytes))
    }.getOrNull()

    fun colonHex(bytes: ByteArray): String = bytes.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
}
