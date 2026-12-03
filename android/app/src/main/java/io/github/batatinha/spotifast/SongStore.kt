package io.github.batatinha.spotifast

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The songs of each playlist opened, kept on the phone with the playlist's
 * version (Spotify's `snapshot_id`), so opening one that has not changed
 * asks Spotify nothing: a playlist of 7870 songs was 79 calls every time
 * its 15 minutes in the API cache ran out. Only what the app shows is
 * kept, compressed: about 100 bytes a song, under [MAX_BYTES] in all.
 */
object SongStore {
    const val MAX_BYTES = 10L * 1024 * 1024

    /** Set at launch; nothing is kept until then. */
    @Volatile
    var dir: File? = null

    /** The saved songs of [key] (a playlist ID, or `liked`) and the version they were saved at. */
    class Kept(val version: String, val songs: List<Song>, val savedAt: Long)

    fun get(key: String): Kept? {
        val file = file(key) ?: return null
        if (!file.exists()) return null
        return runCatching {
            val o = JSONObject(GZIPInputStream(file.inputStream()).bufferedReader().use { it.readText() })
            file.setLastModified(System.currentTimeMillis())
            Kept(o.getString("version"), songsFromJson(o.getJSONArray("songs")), o.optLong("saved"))
        }.getOrNull()
    }

    fun put(key: String, version: String, songs: List<Song>) {
        val file = file(key) ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".tmp")
            val text = JSONObject().put("version", version).put("saved", System.currentTimeMillis()).put("songs", songsToJson(songs)).toString()
            GZIPOutputStream(temp.outputStream()).bufferedWriter().use { it.write(text) }
            temp.renameTo(file)
            trim()
        }
    }

    /** Forgets [key]'s songs, after the app changed them itself. */
    fun drop(key: String) {
        file(key)?.delete()
    }

    fun clear() {
        dir?.deleteRecursively()
    }

    private fun file(key: String): File? {
        val safe = key.filter { it.isLetterOrDigit() }.ifEmpty { return null }
        return dir?.let { File(it, "$safe.json.gz") }
    }

    /** Drops the playlists opened longest ago once over [MAX_BYTES]. */
    private fun trim() {
        val files = dir?.listFiles { f -> f.name.endsWith(".json.gz") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= MAX_BYTES) break
            total -= f.length()
            f.delete()
        }
    }
}

/** Songs as short JSON, every field the app shows, sorts or filters by. */
fun songsToJson(songs: List<Song>): JSONArray = JSONArray(
    songs.map { s ->
        JSONObject().put("u", s.uri).put("n", s.name).put("a", s.artists).put("al", s.album)
            .put("i", s.imageUrl).put("d", s.durationMs).put("o", s.order).put("t", s.addedAt)
            .put("r", s.releaseDate)
            .apply {
                if (!s.playable) put("np", true)
                if (s.explicit) put("e", true)
                if (s.popularity >= 0) put("p", s.popularity)
                if (s.artistUris.isNotEmpty()) put("au", JSONArray(s.artistUris))
            }
    },
)

fun songsFromJson(a: JSONArray): List<Song> = a.objects().map { o ->
    Song(
        uri = o.getString("u"),
        name = o.optString("n"),
        artists = o.optString("a"),
        album = o.optString("al"),
        imageUrl = o.optStringOrNull("i"),
        durationMs = o.optLong("d"),
        playable = !o.optBoolean("np"),
        order = o.optInt("o"),
        addedAt = o.optStringOrNull("t"),
        releaseDate = o.optStringOrNull("r"),
        explicit = o.optBoolean("e"),
        popularity = o.optInt("p", -1),
        artistUris = o.optJSONArray("au").strings(),
    )
}
