package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ShuffleTest {
    private fun song(n: Int, artist: String, album: String = "$artist album") = Song(
        uri = "spotify:track:$n",
        name = "Song $n",
        artists = artist,
        album = album,
        imageUrl = null,
        durationMs = 200_000,
        playable = true,
        artistUris = listOf("spotify:artist:$artist"),
    )

    @Test
    fun every_song_plays_once() {
        val songs = (1..50).map { song(it, "a${it % 7}") }
        val order = smartShuffle(songs + songs.take(5), emptyMap(), Random(1))
        assertEquals(50, order.size)
        assertEquals(songs.map { it.uri }.toSet(), order.map { it.uri }.toSet())
    }

    @Test
    fun songs_never_heard_come_before_those_heard() {
        val songs = (1..20).map { song(it, "a$it") }
        val heard = songs.take(10).mapIndexed { i, s -> s.uri to 1_000L + i }.toMap()
        val order = smartShuffle(songs, heard, Random(2))
        assertTrue(order.take(10).none { it.uri in heard })
        assertTrue(order.drop(10).all { it.uri in heard })
    }

    @Test
    fun the_songs_heard_longest_ago_come_first() {
        val songs = (1..40).map { song(it, "a$it") }
        val heard = songs.mapIndexed { i, s -> s.uri to i.toLong() }.toMap()
        val order = smartShuffle(songs, heard, Random(3))
        // The oldest quarter opens the list, the newest quarter closes it.
        assertEquals(songs.take(10).map { it.uri }.toSet(), order.take(10).map { it.uri }.toSet())
        assertEquals(songs.takeLast(10).map { it.uri }.toSet(), order.takeLast(10).map { it.uri }.toSet())
    }

    @Test
    fun one_artist_does_not_play_twice_in_a_row_when_others_are_left() {
        val songs = (1..10).map { song(it, "solo") } + (11..30).map { song(it, "other$it") }
        repeat(20) { seed ->
            val order = smartShuffle(songs, emptyMap(), Random(seed))
            val doubles = order.zipWithNext().count { (a, b) -> a.artists == b.artists }
            assertEquals("seed $seed", 0, doubles)
        }
    }

    @Test
    fun blocked_songs_and_artists_are_recognised() {
        val list = Blocklist(songs = mapOf("spotify:track:1" to "x"), artists = mapOf("spotify:artist:bad" to "Bad"))
        assertTrue(list.blocks(song(1, "fine")))
        assertTrue(list.blocks(song(2, "bad")))
        assertFalse(list.blocks(song(3, "fine")))
        assertEquals(list, Blocklist.parse(list.toJson()))
        assertTrue(Blocklist.parse(null).isEmpty)
        assertTrue(Blocklist.parse("not json").isEmpty)
    }

    @Test
    fun csv_fields_are_quoted_only_when_needed() {
        assertEquals("plain", csvField("plain"))
        assertEquals("\"a, b\"", csvField("a, b"))
        assertEquals("\"say \"\"hi\"\"\"", csvField("say \"hi\""))
    }

    @Test
    fun only_spotify_uris_have_a_link() {
        assertEquals("https://open.spotify.com/track/abc", io.github.batatinha.spotifast.ui.spotifyLink("spotify:track:abc"))
        assertEquals(null, io.github.batatinha.spotifast.ui.spotifyLink("spotify:local:a:b:c:1"))
    }
}
