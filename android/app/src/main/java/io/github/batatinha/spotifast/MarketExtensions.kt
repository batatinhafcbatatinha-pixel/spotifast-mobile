package io.github.batatinha.spotifast

import org.json.JSONObject

/**
 * Native versions of the extensions in rxri/spicetify-extensions (MIT,
 * CharlieS1103 and ririxi). Only the ideas are ported; no JavaScript runs.
 * Each one is off until switched on in the marketplace, and the menus read
 * the switched-on list as state, so switching applies at once.
 */
object MarketExtensions {
    /** Where an extension appears once switched on: the hook Spicetify gave it. */
    enum class Place { SongMenu, PlaylistMenu, LibraryMenu, Nowhere }

    fun place(action: String): Place = when (action) {
        "copy", "open_url", "notes", "song_stats" -> Place.SongMenu
        "feature_shuffle" -> Place.PlaylistMenu
        "export_theme", "export_color_ini", "phrase_playlist" -> Place.LibraryMenu
        else -> Place.Nowhere
    }

    /** Actions a running app can take on or off without reopening. Every native action can. */
    fun appliesLive(action: String): Boolean = action in MarketPackage.ACTIONS
}

/** One song's audio features (Song Stats), formatted; null when Spotify gave none. */
data class AudioFeatures(
    val danceability: Int, val energy: Int, val valence: Int, val acousticness: Int,
    val instrumentalness: Int, val liveness: Int, val speechiness: Int,
    val loudness: Double, val tempo: Double, val key: String?, val major: Boolean, val timeSignature: Int,
) {
    companion object {
        private val KEYS = listOf("C", "C♯/D♭", "D", "D♯/E♭", "E", "F", "F♯/G♭", "G", "G♯/A♭", "A", "A♯/B♭", "B")

        fun parse(o: JSONObject?): AudioFeatures? {
            if (o == null || !o.has("tempo") || o.isNull("tempo")) return null
            fun pct(key: String) = Math.round(100 * o.optDouble(key, 0.0)).toInt().coerceIn(0, 100)
            return AudioFeatures(
                danceability = pct("danceability"), energy = pct("energy"), valence = pct("valence"),
                acousticness = pct("acousticness"), instrumentalness = pct("instrumentalness"),
                liveness = pct("liveness"), speechiness = pct("speechiness"),
                loudness = Math.round(o.optDouble("loudness", 0.0) * 10) / 10.0,
                tempo = Math.round(o.optDouble("tempo", 0.0) * 10) / 10.0,
                key = KEYS.getOrNull(o.optInt("key", -1)),
                major = o.optInt("mode", 1) == 1,
                timeSignature = o.optInt("time_signature", 4),
            )
        }
    }
}

/**
 * Feature Shuffle: the average features of a playlist, and whether another
 * song is close to it. The original accepts any song within 5 BPM of the
 * average tempo; energy and danceability are held within 0.15 here as well,
 * so the new playlist sounds like the old one.
 */
data class FeatureTarget(val tempo: Double, val energy: Double, val danceability: Double) {
    fun matches(o: JSONObject?): Boolean {
        if (o == null || o.isNull("tempo")) return false
        return Math.abs(o.optDouble("tempo") - tempo) <= TEMPO &&
            Math.abs(o.optDouble("energy") - energy) <= SHARE &&
            Math.abs(o.optDouble("danceability") - danceability) <= SHARE
    }

    companion object {
        const val TEMPO = 5.0
        const val SHARE = 0.15

        fun average(features: List<JSONObject?>): FeatureTarget? {
            val known = features.filterNotNull().filter { it.has("tempo") && !it.isNull("tempo") }
            if (known.isEmpty()) return null
            return FeatureTarget(
                tempo = known.map { it.optDouble("tempo") }.average(),
                energy = known.map { it.optDouble("energy") }.average(),
                danceability = known.map { it.optDouble("danceability") }.average(),
            )
        }
    }
}

/** Phrase to Playlist: a phrase's words, and whether a song title spells one. */
object PhrasePlaylist {
    const val MAX_WORDS = 50

    private fun clean(s: String) = s.uppercase()
        .replace(Regex("[^\\p{L}\\p{N}\\s-]"), "")
        .replace(Regex("\\s+"), " ").trim()

    fun words(phrase: String): List<String> =
        clean(phrase).split(' ').filter { it.isNotEmpty() }.take(MAX_WORDS)

    /** A title spells a word when, without punctuation or case, it is that word. */
    fun same(word: String, title: String): Boolean = clean(word) == clean(title)
}

/** The song a note (Writeify) is about. */
data class NoteTarget(val uri: String, val title: String, val artists: String)

/** Song Stats for one song: [song] and [features] once read, or [problem] saying why not. */
data class SongStatsView(
    val uri: String,
    val title: String,
    val song: Song? = null,
    val features: AudioFeatures? = null,
    val problem: String? = null,
    val loading: Boolean = true,
)
