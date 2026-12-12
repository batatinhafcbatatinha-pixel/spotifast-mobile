package io.github.batatinha.spotifast

import org.junit.Assert.*
import org.junit.Test

class PlaybackRowsTest {
    private val a = Song("spotify:track:a", "A", "Artist", "Album", null, 1000, true)
    private val b = a.copy(uri = "spotify:track:b")
    private val missing = a.copy(playable = false)

    @Test fun keepsTheTappedCopyAfterFiltering() {
        val rows = listOf(missing, a, b, a, b)
        assertEquals(listOf(a, b, a, b) to 2, playbackRows(rows, 3) { false })
        assertEquals(listOf(a, a) to 1, playbackRows(rows, 3) { it == b })
    }

    @Test fun onlyTheTappedCopyOverridesABlock() {
        assertEquals(listOf(b, a) to 1, playbackRows(listOf(a, b, a), 2) { it == a })
    }

    @Test fun invalidSelectionDoesNotStartAnotherSong() {
        val rows = listOf(a, missing)
        for (index in listOf(-1, 1, 2)) assertNull(playbackRows(rows, index) { false })
        assertNull(playbackRows(rows, null) { true })
        assertEquals(listOf(a) to 0, playbackRows(rows, null) { false })
    }
}
