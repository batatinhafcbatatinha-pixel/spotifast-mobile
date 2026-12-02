package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MoreTest {
    private fun song(n: Int, artist: String) = Song(
        "spotify:track:$n", "Song $n", artist, "", null, 1000, true, artistUris = listOf("spotify:artist:$artist"),
    )

    @Test
    fun foldersHoldEachPlaylistOnce() {
        val folders = listOf(Folder("a", "A", playlists = listOf("p1", "p2")), Folder("b", "B"))
        val moved = moveIntoFolder(folders, "b", listOf("p2", "p3"))
        assertEquals(listOf("p1"), moved[0].playlists)
        assertEquals(listOf("p2", "p3"), moved[1].playlists)
        assertEquals(moved, Folder.listFrom(Folder.store(moved)))
    }

    @Test
    fun playNextGoesRightAfterTheCurrentSong() {
        assertEquals(listOf("a", "b", "x", "c"), insertNext(listOf("a", "b", "c"), 1, "x"))
        assertEquals(listOf("a", "x"), insertNext(listOf("a"), 0, "x"))
    }

    @Test
    fun searchFiltersAndVersions() {
        assertEquals("queen year:1970-1979 genre:\"rock\"", searchQuery("queen ", "1970-1979", "rock"))
        assertEquals("queen", searchQuery("queen", "19", ""))
        assertTrue(isOtherVersion("Bohemian Rhapsody - Remastered 2011"))
        assertTrue(isOtherVersion("Ao Vivo em São Paulo"))
        assertFalse(isOtherVersion("Alive"))
        assertEquals(1990, decadeOf("1994-05-01"))
        assertNull(decadeOf(null))
    }

    @Test
    fun genreShuffleKeepsGenresTogether() {
        val songs = (1..6).map { song(it, if (it % 2 == 0) "rap" else "jazz") } + song(7, "unknown")
        val genres = mapOf("spotify:artist:rap" to listOf("hip hop"), "spotify:artist:jazz" to listOf("jazz"))
        val order = genreShuffle(songs, genres, emptyMap(), Random(3))
        val runs = order.map { it.artists }.fold(mutableListOf<String>()) { acc, a -> if (acc.lastOrNull() != a) acc += a; acc }
        assertEquals(3, runs.size)
        assertEquals("unknown", order.last().artists)
        assertEquals(songs.toSet(), order.toSet())
    }

    @Test
    fun durationsAndCredits() {
        assertEquals("2 d 3 h", longDuration((2L * 24 * 60 + 3 * 60 + 5) * 60_000, "d", "h", "min"))
        assertEquals("1 h 5 min", longDuration(65 * 60_000L, "d", "h", "min"))
        assertEquals("0 min", longDuration(10_000, "d", "h", "min"))
        val json = """{"roleCredits":[{"roleTitle":"Writers","artists":[{"name":"A"},{"name":"B"}]},{"roleTitle":"Empty","artists":[]}]}"""
        assertEquals(listOf(CreditRole("Writers", listOf("A", "B"))), parseCredits(json))
        assertTrue(isTalk("spotify:episode:x"))
        assertFalse(isTalk("spotify:track:x"))
    }
}
