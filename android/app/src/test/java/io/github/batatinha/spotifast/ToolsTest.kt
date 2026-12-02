package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTest {
    private fun song(uri: String, order: Int = 0, artists: String = "A", year: String? = null, added: String? = null) =
        Song(uri, uri, artists, "", null, 1000, true, order = order, releaseDate = year, addedAt = added)

    @Test
    fun duplicatesKeepTheFirstCopyAndIgnoreOtherVersions() {
        val list = listOf(song("spotify:track:a", 0), song("spotify:track:b", 1), song("spotify:track:a", 2), song("spotify:track:a2", 3))
        assertEquals(mapOf("spotify:track:a" to 0), duplicates(list))
        assertTrue(duplicates(listOf(song("spotify:track:a"), song("spotify:track:b", 1))).isEmpty())
    }

    @Test
    fun rulesFilterOrderAndLimit() {
        val liked = listOf(
            song("1", artists = "Queen", year = "1975", added = "2024-01-01"),
            song("2", artists = "Queen", year = "1991", added = "2025-01-01"),
            song("3", artists = "Muse", year = "2001", added = "2026-01-01"),
        )
        val plays = mapOf("1" to 5, "2" to 1)
        val ratings = mapOf("2" to Rating(4, listOf("Rock")), "3" to Rating(5, listOf("rock")))
        assertEquals(listOf("2", "1"), applyRules(SmartRules("x", artist = "queen"), liked, plays, ratings).map { it.uri })
        assertEquals(listOf("1"), applyRules(SmartRules("x", toYear = 1980), liked, plays, ratings).map { it.uri })
        assertEquals(listOf("3"), applyRules(SmartRules("x", neverHeard = true), liked, plays, ratings).map { it.uri })
        assertEquals(listOf("1", "2"), applyRules(SmartRules("x", order = SmartOrder.MostPlayed, minPlays = 1), liked, plays, ratings).map { it.uri })
        assertEquals(listOf("3", "2"), applyRules(SmartRules("x", tag = "ROCK", minStars = 4), liked, plays, ratings).map { it.uri })
        assertEquals(1, applyRules(SmartRules("x", limit = 1), liked, plays, ratings).size)
    }

    @Test
    fun smartRulesAndRatingsRoundTrip() {
        val rules = SmartRules("Mix", artist = "Queen", fromYear = 1970, toYear = null, neverHeard = true, minStars = 3, tag = "rock", order = SmartOrder.Random, limit = 50, playlistId = "id")
        assertEquals(listOf(rules), SmartRules.listFrom(SmartRules.store(listOf(rules))))
        val ratings = mapOf("u" to Rating(3, listOf("a", "b")))
        assertEquals(ratings, Rating.mapFrom(Rating.store(ratings)))
        assertEquals(listOf("rock", "chill"), parseTags(" rock, chill , Rock,,"))
    }

    @Test
    fun snoozeRunsOut() {
        val list = Blocklist(snoozed = mapOf("spotify:track:a" to ("A" to 2_000L)))
        assertTrue(list.blocks(song("spotify:track:a"), now = 1_000))
        assertFalse(list.blocks(song("spotify:track:a"), now = 3_000))
        assertTrue(list.current(now = 3_000).snoozed.isEmpty())
        assertEquals(list, Blocklist.parse(list.toJson()))
    }

    @Test
    fun importsM3uAndCsv() {
        val m3u = "#EXTM3U\n#EXTINF:200,Queen - Bohemian Rhapsody\nmusic/x.mp3\n/sd/Muse - Uprising.flac\n"
        assertEquals(listOf(ImportedTrack("Bohemian Rhapsody", "Queen"), ImportedTrack("Uprising", "Muse")), parseImport(m3u))
        val csv = "Title,Artists,Album\n\"Hey Jude\",The Beatles,Hey\n\"A, \"\"quoted\"\" one\",X,Y\n"
        assertEquals(listOf(ImportedTrack("Hey Jude", "The Beatles"), ImportedTrack("A, \"quoted\" one", "X")), parseImport(csv))
    }
}
