package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StatsTest {
    private val minute = 60_000L
    private val day = 24 * 60 * minute

    private fun play(uri: String, at: Long, album: String = "A", artist: String = "x", albumUri: String? = null) = Play(
        uri = "spotify:track:$uri",
        name = uri.uppercase(),
        artists = listOf(Credit(artist.uppercase(), "spotify:artist:$artist")),
        album = album,
        albumUri = albumUri,
        imageUrl = null,
        durationMs = 3 * minute,
        at = at,
    )

    private fun playing(uri: String, position: Long, at: Long, playing: Boolean = true) = PlayerState(
        connected = true,
        playing = playing,
        positionMs = position,
        positionAt = at,
        track = NowPlaying(
            uri, uri, "X", "A", null, 3 * minute,
            artistUris = listOf("spotify:artist:x"),
            artistNames = listOf("X"),
        ),
    )

    @Test
    fun a_play_counts_after_half_a_minute_or_half_a_short_song() {
        assertEquals(30_000L, countsAfter(3 * minute))
        assertEquals(10_000L, countsAfter(20_000))
        assertEquals(1_000L, countsAfter(0))
    }

    @Test
    fun a_song_counts_once_after_enough_listening() {
        val counter = PlayCounter()
        var counted: Play? = null
        var times = 0
        for (second in 0..60) {
            val now = second * 1_000L
            counter.observe(playing("a", now, now), now)?.let { counted = it; times++ }
        }
        assertEquals(1, times)
        assertEquals("a", counted?.uri)
        assertEquals(30_000L, counted?.at)
        assertEquals(listOf(Credit("X", "spotify:artist:x")), counted?.artists)
    }

    @Test
    fun a_skipped_or_paused_song_does_not_count() {
        val counter = PlayCounter()
        for (second in 0..10) {
            val now = second * 1_000L
            assertNull(counter.observe(playing("a", now, now), now))
        }
        for (second in 11..100) {
            val now = second * 1_000L
            assertNull(counter.observe(playing("a", 10_000, now, playing = false), now))
        }
        assertNull(counter.observe(playing("b", 0, 101_000), 101_000))
    }

    @Test
    fun a_song_played_again_from_the_start_counts_again() {
        val counter = PlayCounter()
        var count = 0
        for (second in 0..179) {
            val now = second * 1_000L
            if (counter.observe(playing("a", now, now), now) != null) count++
        }
        for (second in 180..240) {
            val now = second * 1_000L
            if (counter.observe(playing("a", now - 180_000, now), now) != null) count++
        }
        assertEquals(2, count)
    }

    @Test
    fun a_long_gap_between_reports_is_not_all_listening() {
        val counter = PlayCounter()
        assertNull(counter.observe(playing("a", 0, 0), 0))
        assertNull(counter.observe(playing("a", 0, 0), 60_000))
    }

    @Test
    fun spotifys_report_of_a_play_heard_here_is_kept_once() {
        val local = listOf(play("a", 10 * minute), play("b", 5 * minute))
        // Spotify dates a play at its end: a minute and a half later here.
        val remote = listOf(play("a", 11 * minute + 30_000), play("c", 2 * minute), play("a", day))
        val merged = mergePlays(local, remote)
        assertEquals(
            listOf("a" to day, "a" to 10 * minute, "b" to 5 * minute, "c" to 2 * minute),
            merged.map { it.uri.substringAfterLast(':') to it.at },
        )
    }

    @Test
    fun a_report_kept_before_is_not_kept_again() {
        val kept = mergePlays(emptyList(), listOf(play("a", 10 * minute), play("b", 5 * minute)))
        // The next read repeats them, with one new play after.
        val again = mergePlays(kept, listOf(play("c", 20 * minute), play("a", 10 * minute), play("b", 5 * minute)))
        assertEquals(listOf("c", "a", "b"), again.map { it.uri.substringAfterLast(':') })
    }

    @Test
    fun a_song_played_twice_in_a_row_is_two_plays() {
        val kept = mergePlays(emptyList(), listOf(play("a", 10 * minute)))
        val again = mergePlays(kept, listOf(play("a", 13 * minute), play("a", 10 * minute)))
        assertEquals(listOf(13 * minute, 10 * minute), again.map { it.at })
    }

    @Test
    fun the_week_counts_songs_artists_and_albums() {
        val since = 10 * day
        val plays = listOf(
            play("a", 16 * day, album = "One", artist = "x"),
            play("b", 15 * day, album = "Two", artist = "y"),
            play("a", 14 * day, album = "One", artist = "x"),
            play("c", 13 * day, album = "Two", artist = "y", albumUri = "spotify:album:two"),
            play("c", 12 * day, album = "Two", artist = "y"),
            play("c", 9 * day, album = "Two", artist = "y"),
        )
        val known = Collection("y", "spotify:artist:y", "Y", "Artist", "https://i.scdn.co/y", Collection.Kind.Artist)
        val stats = statsFromPlays(plays, since, listOf(known))
        assertEquals(5, stats.plays)
        assertEquals(15, stats.minutes)
        // a and c tie on two plays; a was played more recently.
        assertEquals(listOf("A" to 2, "C" to 2, "B" to 1), stats.songs.map { it.song.name to it.plays })
        assertEquals(listOf("Y" to 3, "X" to 2), stats.artists.map { it.collection.name to it.plays })
        assertEquals("https://i.scdn.co/y", stats.artists[0].collection.imageUrl)
        assertEquals("x", stats.artists[1].collection.id)
        assertEquals(listOf("Two" to 3, "One" to 2), stats.albums.map { it.collection.name to it.plays })
        assertEquals(2, stats.albums[0].songs)
        // A report from Spotify gives the album its URI, so it can open.
        assertEquals("two", stats.albums[0].collection.id)
        assertEquals("", stats.albums[1].collection.id)
    }

    @Test
    fun an_empty_week_counts_zero() {
        val stats = statsFromPlays(emptyList(), 0)
        assertEquals(0, stats.plays)
        assertEquals(0, stats.minutes)
        assertEquals(emptyList<RankedSong>(), stats.songs)
    }

    @Test
    fun albums_rank_by_their_songs_places_in_spotifys_ranking() {
        fun song(uri: String) = Song(uri, uri, "", "", null, 0, true)
        fun album(id: String) = Collection(id, "spotify:album:$id", id, "", null, Collection.Kind.Album)
        val stats = statsFromTop(
            emptyList(),
            listOf(song("a") to album("one"), song("b") to album("two"), song("c") to album("two"), song("d") to album("three"), song("e") to null),
        )
        // two: 4 + 3, one: 5, three: 2.
        assertEquals(listOf("two", "one", "three"), stats.albums.map { it.collection.id })
        assertEquals(listOf(2, 1, 1), stats.albums.map { it.songs })
        assertNull(stats.plays)
        assertEquals(5, stats.songs.size)
    }

    @Test
    fun a_play_reads_back_from_its_json() {
        val original = play("a", 123, albumUri = "spotify:album:one")
        assertEquals(original, Play.fromJson(original.toJson()))
        val bare = play("b", 5).copy(albumUri = null, imageUrl = null, artists = listOf(Credit("Z", null)))
        assertEquals(bare, Play.fromJson(bare.toJson()))
    }

    @Test
    fun a_recent_play_reads_spotifys_answer() {
        val json = org.json.JSONObject(
            """
            {"played_at":"2026-11-30T10:00:00.000Z","track":{"uri":"spotify:track:a","name":"A","duration_ms":1000,
             "artists":[{"name":"X","uri":"spotify:artist:x"}],
             "album":{"name":"One","uri":"spotify:album:one","images":[{"url":"u","width":300}]}}}
            """,
        )
        val parsed = Play.fromRecent(json)
        assertNotNull(parsed)
        assertEquals(java.time.Instant.parse("2026-11-30T10:00:00Z").toEpochMilli(), parsed!!.at)
        assertEquals("spotify:album:one", parsed.albumUri)
        assertEquals("u", parsed.imageUrl)
        assertEquals(listOf(Credit("X", "spotify:artist:x")), parsed.artists)
    }
}
