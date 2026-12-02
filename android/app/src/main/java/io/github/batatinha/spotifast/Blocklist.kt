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
) {
    fun blocks(song: Song): Boolean = song.uri in songs || song.artistUris.any { it in artists }

    fun blocks(track: NowPlaying): Boolean = track.uri in songs || track.artistUris.any { it in artists }

    val isEmpty: Boolean get() = songs.isEmpty() && artists.isEmpty()

    fun toJson(): String = JSONObject()
        .put("songs", JSONObject(songs))
        .put("artists", JSONObject(artists))
        .toString()

    companion object {
        fun parse(text: String?): Blocklist {
            val o = runCatching { JSONObject(text ?: return Blocklist()) }.getOrNull() ?: return Blocklist()
            fun map(key: String): Map<String, String> {
                val m = o.optJSONObject(key) ?: return emptyMap()
                return m.keys().asSequence().associateWith { m.optString(it) }
            }
            return Blocklist(map("songs"), map("artists"))
        }
    }
}
