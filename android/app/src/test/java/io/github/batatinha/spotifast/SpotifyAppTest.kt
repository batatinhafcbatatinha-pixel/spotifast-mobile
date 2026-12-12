package io.github.batatinha.spotifast

import io.github.batatinha.spotifast.SpotifyApp.Step
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SpotifyAppTest {
    private fun plan(json: String, onDemand: Boolean = false, paused: Boolean = true) =
        SpotifyApp.plan(JSONObject(json), onDemand, paused)

    @Test fun freeAccountPlaysTheWholeList() {
        val step = plan("""{"cmd":"load","context":"spotify:playlist:abc","offset":"spotify:track:x","shuffle":false}""")
        // Spotify shuffles a Free account's list itself, so nothing is asked of shuffle.
        assertEquals(Step.Play("spotify:playlist:abc", thenShuffle = null), step)
    }

    @Test fun premiumKeepsTheShuffleChosen() {
        assertEquals(
            Step.Play("spotify:album:a", thenShuffle = true),
            plan("""{"cmd":"load","context":"spotify:album:a","shuffle":true}""", onDemand = true),
        )
        assertEquals(
            Step.Play("spotify:album:a", thenShuffle = false),
            plan("""{"cmd":"load","context":"spotify:album:a","shuffle":false}""", onDemand = true),
        )
    }

    @Test fun freeAccountCannotPickOneSong() {
        val step = plan("""{"cmd":"load","uris":["spotify:track:a","spotify:track:b"],"index":1}""")
        assertEquals(Step.Refuse(R.string.spotify_app_free_needs_list), step)
    }

    @Test fun premiumPlaysAListFromItsSongAndQueuesTheRest() {
        val step = plan(
            """{"cmd":"load","uris":["spotify:track:a","spotify:track:b","spotify:local:x","spotify:track:c"],"index":1}""",
            onDemand = true,
        )
        assertEquals(Step.Play("spotify:track:b", queue = listOf("spotify:track:c", "spotify:track:a")), step)
    }

    @Test fun selectionUsesTheOriginalIndexBeforeSkippingLocalFiles() {
        val rows = """["spotify:local:x","spotify:track:a","spotify:episode:b","spotify:track:a"]"""
        assertEquals(
            Step.Play("spotify:episode:b", queue = listOf("spotify:track:a", "spotify:track:a")),
            plan("""{"cmd":"load","uris":$rows,"index":2}""", onDemand = true),
        )
        assertEquals(Step.Ignore, plan("""{"cmd":"load","uris":$rows,"index":0}""", onDemand = true))
    }

    @Test fun theQueueIsCapped() {
        val uris = (1..200).joinToString(",") { "\"spotify:track:$it\"" }
        val step = plan("""{"cmd":"load","uris":[$uris],"index":0}""", onDemand = true) as Step.Play
        assertEquals(SpotifyApp.QUEUE_MAX, step.queue.size)
    }

    @Test fun localContextsAndEmptyLoadsDoNothing() {
        assertEquals(Step.Ignore, plan("""{"cmd":"load","context":"spotify:local:files"}"""))
        assertEquals(Step.Ignore, plan("""{"cmd":"load","context":"liked"}"""))
        assertEquals(Step.Ignore, plan("""{"cmd":"load"}"""))
    }

    @Test fun controlsMapToTheSpotifyApp() {
        assertEquals(Step.Resume, plan("""{"cmd":"toggle"}""", paused = true))
        assertEquals(Step.Pause, plan("""{"cmd":"toggle"}""", paused = false))
        assertEquals(Step.Next, plan("""{"cmd":"next"}"""))
        assertEquals(Step.Prev, plan("""{"cmd":"prev"}"""))
        assertEquals(Step.Seek(42_000), plan("""{"cmd":"seek","ms":42000}"""))
        assertEquals(Step.Shuffle(true), plan("""{"cmd":"shuffle","on":true}"""))
        assertEquals(Step.Repeat(SpotifyApp.REPEAT_ONE), plan("""{"cmd":"repeat","mode":"track"}"""))
        assertEquals(Step.Repeat(SpotifyApp.REPEAT_ALL), plan("""{"cmd":"repeat","mode":"context"}"""))
        assertEquals(Step.Repeat(SpotifyApp.REPEAT_OFF), plan("""{"cmd":"repeat","mode":"off"}"""))
        assertEquals(Step.Queue("spotify:track:q"), plan("""{"cmd":"queue","uri":"spotify:track:q"}"""))
        // The Spotify app keeps its own volume and device.
        assertEquals(Step.Ignore, plan("""{"cmd":"volume","value":100}"""))
        assertEquals(Step.Ignore, plan("""{"cmd":"transfer"}"""))
    }

    @Test fun stateReadsLikeTheCorePlayer() {
        val json = SpotifyApp.stateJson(
            connected = true,
            playing = true,
            positionMs = 1_000,
            positionAt = 5_000,
            track = SpotifyApp.RemoteTrack(
                uri = "spotify:track:t",
                title = "Song",
                artists = listOf("A", "B"),
                artistUris = listOf("spotify:artist:a"),
                album = "Record",
                image = "spotify:image:ab67616d0000b273deadbeef",
                durationMs = 200_000,
            ),
            shuffle = true,
            repeat = SpotifyApp.REPEAT_ALL,
            error = null,
        )
        val state = PlayerState.parse(json)
        assertTrue(state.connected)
        assertTrue(state.playing)
        assertEquals(1_000, state.positionMs)
        assertEquals("Song", state.track?.title)
        assertEquals("A, B", state.track?.artists)
        assertEquals("https://i.scdn.co/image/ab67616d0000b273deadbeef", state.track?.artUrl)
        assertEquals(200_000L, state.track?.durationMs)
        assertTrue(state.shuffle)
        assertEquals("context", state.repeat)
        assertNull(state.error)
    }

    @Test fun nothingPlayingHasNoTrack() {
        val state = PlayerState.parse(SpotifyApp.stateJson(false, false, 0, 0, null, false, SpotifyApp.REPEAT_OFF, "Gone"))
        assertNull(state.track)
        assertFalse(state.connected)
        assertEquals("Gone", state.error)
    }

    @Test fun onlySpotifyImagesBecomeAddresses() {
        assertEquals(JSONObject.NULL, SpotifyApp.imageUrl(null))
        assertEquals(JSONObject.NULL, SpotifyApp.imageUrl("https://example.com/x.png"))
        assertEquals(JSONObject.NULL, SpotifyApp.imageUrl("spotify:image:../../x"))
    }

    @Test fun fingerprintIsColonSeparatedUppercase() {
        assertEquals("00:0A:FF", SpotifyApp.colonHex(byteArrayOf(0, 10, -1)))
    }
}
