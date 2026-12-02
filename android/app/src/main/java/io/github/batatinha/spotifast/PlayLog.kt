package io.github.batatinha.spotifast

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors

/**
 * The songs played on this phone, and those Spotify reported from other
 * devices, newest first, kept in `plays.json` in the app's private files.
 * Spotify does not always record plays from librespot and tells apps only
 * its last 50 plays, so this is what the Stats tab's last seven days count.
 * Plays older than [KEEP_MS] go, and at most [KEPT] are kept, so the file
 * stays small.
 */
object PlayLog {
    private const val FILE = "plays.json"
    private const val KEPT = 5_000
    private const val KEEP_MS = 400L * 24 * 60 * 60 * 1000

    private var file: File? = null
    private var plays: MutableList<Play> = mutableListOf()
    private val counter = PlayCounter()
    private val writer = Executors.newSingleThreadExecutor()

    /** Reads the file on the writer's thread, off the main thread. */
    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val path = File(context.filesDir, FILE)
        file = path
        writer.execute {
            val saved = runCatching {
                JSONArray(path.readText()).objects().mapNotNull(Play::fromJson)
            }.getOrDefault(emptyList())
            synchronized(this) {
                // Plays heard or reported while the file was being read are
                // added to it, a report of a play already saved only once.
                plays = mergePlays(saved, plays).toMutableList()
            }
        }
    }

    @Synchronized
    fun plays(): List<Play> = plays.toList()

    /**
     * Private listening: while on, nothing heard is written down, and plays
     * Spotify reports from within [privateRanges] are left out too.
     */
    @Volatile
    var privateSince: Long? = null

    /** Earlier private stretches, start to end in milliseconds. */
    @Volatile
    var privateRanges: List<LongRange> = emptyList()

    /** Reads the private-listening state the app's preferences keep. */
    fun loadPrivate(prefs: android.content.SharedPreferences) {
        privateSince = prefs.getLong("private_since", 0L).takeIf { it > 0 }
        privateRanges = runCatching { JSONArray(prefs.getString("private_ranges", "[]")) }.getOrNull().objects()
            .map { it.optLong("from")..it.optLong("to") }
    }

    private fun isPrivate(at: Long): Boolean =
        privateSince?.let { at >= it } == true || privateRanges.any { at in it }

    /** Forgets one play, the one of [uri] at [at]. */
    @Synchronized
    fun remove(uri: String, at: Long) {
        plays = plays.filterNot { it.uri == uri && it.at == at }.toMutableList()
        save()
    }

    /** Feeds a player report; a song listened to long enough is written down. */
    @Synchronized
    fun observe(state: PlayerState, now: Long = System.currentTimeMillis()) {
        val play = counter.observe(state, now) ?: return
        if (isPrivate(play.at)) return
        plays = trimmed(listOf(play) + plays, now).toMutableList()
        save()
    }

    /**
     * Adds the plays Spotify reports (from any device) that are not saved
     * yet; a report of a play heard here, or one reported before, is not
     * added again.
     */
    @Synchronized
    fun keepReported(reported: List<Play>) {
        val merged = mergePlays(plays, reported.filterNot { isPrivate(it.at) })
        if (merged.size == plays.size) return
        plays = trimmed(merged, System.currentTimeMillis()).toMutableList()
        save()
    }

    @Synchronized
    fun clear() {
        plays.clear()
        save()
    }

    private fun trimmed(plays: List<Play>, now: Long): List<Play> =
        plays.filter { now - it.at <= KEEP_MS }.take(KEPT)

    /**
     * Writes on the writer's thread, after the file has been read: a new
     * file, then a rename, so a cut-short write never leaves half a file.
     */
    private fun save() {
        val path = file ?: return
        writer.execute {
            val text = synchronized(this) {
                JSONArray().also { array -> plays.forEach { array.put(it.toJson()) } }.toString()
            }
            runCatching {
                val temporary = File(path.parentFile, "$FILE.tmp")
                temporary.writeText(text)
                if (!temporary.renameTo(path)) {
                    path.delete()
                    temporary.renameTo(path)
                }
            }
        }
    }
}
