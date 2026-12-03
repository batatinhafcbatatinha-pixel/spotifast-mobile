package io.github.batatinha.spotifast

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentTest {
    private fun play(context: String?, at: String) = JSONObject().put("played_at", at).apply {
        if (context != null) put("context", JSONObject().put("uri", context))
    }

    @Test
    fun anEnhancedSessionCountsAsItsPlaylist() {
        val played = Spotify.playedByContext(
            listOf(
                play("spotify:playlist:p?sessionId=1796169600001&mode=enhanced", "2026-12-02T10:00:00Z"),
                play("spotify:playlist:p", "2026-12-01T10:00:00Z"),
                play("spotify:album:a", "2026-12-02T09:00:00Z"),
                play(null, "2026-12-02T11:00:00Z"),
            ),
        )
        assertEquals(mapOf("spotify:playlist:p" to "2026-12-02T10:00:00Z", "spotify:album:a" to "2026-12-02T09:00:00Z"), played)
    }
}
