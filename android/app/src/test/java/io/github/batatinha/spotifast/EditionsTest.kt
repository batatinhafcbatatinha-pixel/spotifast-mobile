package io.github.batatinha.spotifast

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class EditionsTest {
    private fun album(id: String, name: String, date: String, total: Int) =
        Collection(id = id, uri = "spotify:album:$id", name = name, subtitle = "", imageUrl = null, kind = Collection.Kind.Album, total = total, releaseDate = date)

    private fun song(id: String, name: String, explicit: Boolean, artists: String = "Kanye West") =
        Song(uri = "spotify:track:$id", name = name, artists = artists, album = "", imageUrl = null, durationMs = 1000, playable = true, explicit = explicit)

    // a (explicit) and b (clean) are two editions; c and d are copies of one clean record.
    private val releases = listOf(
        album("a", "KIDS SEE GHOSTS", "2018-06-08", 7),
        album("b", "KIDS SEE GHOSTS", "2018-06-08", 7),
        album("c", "ye", "2018-06-01", 7),
        album("d", "ye", "2018-06-01", 7),
        album("e", "Donda", "2021-08-29", 27),
    )
    private val explicit = mapOf("a" to true, "b" to false, "c" to false, "d" to false)

    private fun kept(keep: Edition) = runBlocking { Editions.releases(releases, keep) { explicit[it.id] } }.map { it.id }

    @Test
    fun recordsKeepTheChosenEditionAndDropCopies() {
        assertEquals(listOf("a", "c", "e"), kept(Edition.Explicit))
        assertEquals(listOf("b", "c", "e"), kept(Edition.Clean))
        assertEquals(listOf("a", "b", "c", "e"), kept(Edition.Both))
    }

    @Test
    fun onlyRecordsListedTwiceAreLookedUp() {
        val asked = mutableListOf<String>()
        runBlocking { Editions.releases(releases, Edition.Explicit) { asked += it.id; explicit[it.id] } }
        assertEquals(listOf("a", "b", "c", "d"), asked)
    }

    @Test
    fun songsInBothEditionsShowOnceInTheFirstPlace() {
        val songs = listOf(
            song("1", "Stronger", explicit = false),
            song("2", "Heartless", explicit = false),
            song("3", "Stronger", explicit = true),
            song("4", "Stronger", explicit = true, artists = "Someone Else"),
        )
        assertEquals(listOf("3", "2", "4"), Editions.songs(songs, Edition.Explicit).map { it.uri.removePrefix("spotify:track:") })
        assertEquals(listOf("1", "2", "4"), Editions.songs(songs, Edition.Clean).map { it.uri.removePrefix("spotify:track:") })
        assertEquals(songs, Editions.songs(songs, Edition.Both))
    }
}
