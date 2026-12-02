package io.github.batatinha.spotifast

import org.json.JSONObject

/**
 * Songs and artists the listener never wants to hear, kept on this phone:
 * Spotify offers apps no way to share them with its own. Each is kept by
 * URI with a name to list it by.
 */
data class Blocklist(
    val songs: Map<String, String> = emptyMap(),
    val artists: Map<String, String> = emptyMap(),
    /** Songs set aside for a while ("tired of it"): name, and until when in milliseconds. */
    val snoozed: Map<String, Pair<String, Long>> = emptyMap(),
) {
    private fun snoozes(uri: String, now: Long): Boolean = (snoozed[uri]?.second ?: 0L) > now

    fun blocks(song: Song, now: Long = System.currentTimeMillis()): Boolean =
        song.uri in songs || song.artistUris.any { it in artists } || snoozes(song.uri, now)

    fun blocks(track: NowPlaying, now: Long = System.currentTimeMillis()): Boolean =
        track.uri in songs || track.artistUris.any { it in artists } || snoozes(track.uri, now)

    val isEmpty: Boolean get() = songs.isEmpty() && artists.isEmpty() && snoozed.isEmpty()

    /** The list without snoozes that have run out. */
    fun current(now: Long = System.currentTimeMillis()): Blocklist = copy(snoozed = snoozed.filterValues { it.second > now })

    fun toJson(): String = JSONObject()
        .put("songs", JSONObject(songs))
        .put("artists", JSONObject(artists))
        .put("snoozed", JSONObject(snoozed.mapValues { JSONObject().put("name", it.value.first).put("until", it.value.second) }))
        .toString()

    companion object {
        fun parse(text: String?): Blocklist {
            val o = runCatching { JSONObject(text ?: return Blocklist()) }.getOrNull() ?: return Blocklist()
            fun map(key: String): Map<String, String> {
                val m = o.optJSONObject(key) ?: return emptyMap()
                return m.keys().asSequence().associateWith { m.optString(it) }
            }
            val snoozed = o.optJSONObject("snoozed")?.let { m ->
                m.keys().asSequence().associateWith { key ->
                    val entry = m.getJSONObject(key)
                    entry.optString("name") to entry.optLong("until")
                }
            } ?: emptyMap()
            return Blocklist(map("songs"), map("artists"), snoozed)
        }
    }
}
