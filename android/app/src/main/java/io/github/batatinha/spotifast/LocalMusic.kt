package io.github.batatinha.spotifast

import android.content.ContentUris
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject

/** The URI Spotifast gives a song stored on the phone: `local:` and its MediaStore ID. */
const val LOCAL_PREFIX = "local:"

fun Song.isLocal(): Boolean = uri.startsWith(LOCAL_PREFIX)

/** What the listener changed about a song on the phone; shown in place of its tags. */
data class LocalEdit(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val imageUrl: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("artist", artist).put("album", album).put("image", imageUrl)

    companion object {
        fun fromJson(o: JSONObject) = LocalEdit(
            title = o.optStringOrNull("title"),
            artist = o.optStringOrNull("artist"),
            album = o.optStringOrNull("album"),
            imageUrl = o.optStringOrNull("image"),
        )
    }
}

/** The music stored on the phone, as Android's media store lists it. */
object LocalMusic {
    /**
     * Writes [title], [artist], [album] and the cover [jpeg] into the song's
     * file, so every music app on the phone shows them; a null or blank one
     * is left as the file has it. Needs Android's leave to change the file
     * (MediaStore.createWriteRequest) when Spotifast did not make it.
     */
    fun writeTags(context: Context, song: Song, title: String?, artist: String?, album: String?, jpeg: ByteArray?) {
        val resolver = context.contentResolver
        val uri = contentUri(song)
        val name = resolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: error("song not found")
        // jaudiotagger reads the format from the name and wants a real file:
        // it works on a copy, which then replaces the song's bytes.
        val dir = java.io.File(context.cacheDir, "tag-edit").apply { deleteRecursively(); mkdirs() }
        val copy = java.io.File(dir, "song." + name.substringAfterLast('.', "mp3").lowercase())
        try {
            resolver.openInputStream(uri)!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
            org.jaudiotagger.tag.TagOptionSingleton.getInstance().isAndroid = true
            val audio = org.jaudiotagger.audio.AudioFileIO.read(copy)
            val tag = audio.tagOrCreateAndSetDefault
            title?.takeIf { it.isNotBlank() }?.let { tag.setField(org.jaudiotagger.tag.FieldKey.TITLE, it.trim()) }
            artist?.takeIf { it.isNotBlank() }?.let { tag.setField(org.jaudiotagger.tag.FieldKey.ARTIST, it.trim()) }
            album?.takeIf { it.isNotBlank() }?.let { tag.setField(org.jaudiotagger.tag.FieldKey.ALBUM, it.trim()) }
            if (jpeg != null) {
                tag.deleteArtworkField()
                tag.setField(
                    org.jaudiotagger.tag.images.ArtworkFactory.getNew().apply {
                        binaryData = jpeg
                        mimeType = "image/jpeg"
                        pictureType = org.jaudiotagger.tag.reference.PictureTypes.DEFAULT_ID
                    },
                )
            }
            audio.commit()
            resolver.openOutputStream(uri, "wt")!!.use { out -> copy.inputStream().use { it.copyTo(out) } }
        } finally {
            dir.deleteRecursively()
        }
        // Android reads the new tags (and album art) again from the file.
        resolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?.let { android.media.MediaScannerConnection.scanFile(context, arrayOf(it), null, null) }
    }

    fun read(context: Context, edits: Map<String, LocalEdit>): List<Song> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val songs = mutableListOf<Song>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            columns,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val uri = "$LOCAL_PREFIX$id"
                val edit = edits[uri]
                val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), c.getLong(4))
                songs += Song(
                    uri = uri,
                    name = edit?.title ?: c.getString(1).orEmpty(),
                    artists = edit?.artist ?: c.getString(2)?.takeIf { it != "<unknown>" }.orEmpty(),
                    album = edit?.album ?: c.getString(3).orEmpty(),
                    imageUrl = edit?.imageUrl ?: art.toString(),
                    durationMs = c.getLong(5),
                    playable = true,
                    order = songs.size,
                    addedAt = java.time.Instant.ofEpochSecond(c.getLong(6)).toString(),
                )
            }
        }
        return songs
    }

    fun contentUri(song: Song): Uri =
        ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.uri.removePrefix(LOCAL_PREFIX).toLong())
}

/**
 * Plays songs stored on the phone with Android's own player, since
 * librespot plays Spotify's. It answers with the core's state JSON, so the
 * screen, the media notification and the widget show it the same way.
 */
object LocalPlayer {
    private var player: MediaPlayer? = null
    private var queue: List<Song> = emptyList()
    private var index = 0
    private var context: Context? = null
    private var positionAt = 0L

    /** Whether a song on the phone is what plays (or is paused) now. */
    @Volatile
    var active = false
        private set

    @Synchronized
    fun play(context: Context, songs: List<Song>, start: Int) {
        this.context = context.applicationContext
        queue = songs
        index = start.coerceIn(0, songs.lastIndex.coerceAtLeast(0))
        active = songs.isNotEmpty()
        if (active) open()
    }

    @Synchronized
    private fun open() {
        val context = context ?: return
        player?.release()
        val song = queue.getOrNull(index) ?: return stop()
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            setDataSource(context, LocalMusic.contentUri(song))
            setOnCompletionListener { next() }
            prepare()
            start()
        }
        positionAt = System.currentTimeMillis()
    }

    @Synchronized
    fun stop() {
        player?.release()
        player = null
        active = false
    }

    @Synchronized
    fun next() {
        if (index + 1 >= queue.size) {
            player?.pause()
            return
        }
        index++
        open()
    }

    @Synchronized
    fun previous() {
        val p = player
        if (p != null && p.currentPosition > 3_000 || index == 0) {
            p?.seekTo(0)
        } else {
            index--
            open()
        }
    }

    /** Runs a player command meant for the core; false when it is not one this player takes. */
    @Synchronized
    fun command(json: String): Boolean {
        val o = JSONObject(json)
        val p = player ?: return false
        when (o.optString("cmd")) {
            "toggle" -> if (p.isPlaying) p.pause() else p.start()
            "play" -> p.start()
            "pause" -> p.pause()
            "next" -> next()
            "prev" -> previous()
            "seek" -> p.seekTo(o.optInt("ms"))
            else -> return false
        }
        positionAt = System.currentTimeMillis()
        return true
    }

    /** The state in the core's JSON shape. */
    @Synchronized
    fun stateJson(): String {
        val p = player
        val song = queue.getOrNull(index)
        val now = System.currentTimeMillis()
        val track = song?.let {
            JSONObject()
                .put("uri", it.uri)
                .put("title", it.name)
                .put("artists", JSONArray().put(it.artists))
                .put("artist_uris", JSONArray())
                .put("album", it.album)
                .put("art_url", it.imageUrl)
                .put("duration_ms", it.durationMs)
        }
        return JSONObject()
            .put("connected", true)
            .put("playing", p?.isPlaying == true)
            .put("loading", false)
            .put("position_ms", runCatching { p?.currentPosition ?: 0 }.getOrDefault(0))
            .put("position_at", now)
            .put("track", track)
            .put("shuffle", false)
            .put("repeat", "off")
            .put("active_client", "")
            .toString()
    }
}

/**
 * Where player commands and state go: the phone's own player while one of
 * its songs is on, librespot otherwise. Loading anything from Spotify
 * hands playback back to librespot.
 */
object Playback {
    fun state(): String = when {
        LocalPlayer.active -> LocalPlayer.stateJson()
        SpotifyApp.active -> SpotifyApp.stateJson()
        else -> Native.playerState()
    }

    fun command(json: String) {
        if (LocalPlayer.active) {
            if (LocalPlayer.command(json)) return
            if (JSONObject(json).optString("cmd") in setOf("load", "transfer")) LocalPlayer.stop()
        }
        // The free mode: the Spotify app installed on the phone plays.
        if (SpotifyApp.active) SpotifyApp.command(json) else Native.command(json)
    }

    /** Starts songs on the phone, pausing Spotify's playback first. */
    fun playLocal(context: Context, songs: List<Song>, start: Int) {
        if (!LocalPlayer.active) runCatching {
            if (SpotifyApp.active) SpotifyApp.command("""{"cmd":"pause"}""") else Native.command("""{"cmd":"pause"}""")
        }
        LocalPlayer.play(context, songs, start)
    }
}
