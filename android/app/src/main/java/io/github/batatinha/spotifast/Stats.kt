package io.github.batatinha.spotifast

import androidx.annotation.StringRes

import org.json.JSONArray
import org.json.JSONObject

/**
 * Listening statistics: the most played artists, songs and albums.
 *
 * Spotify's `/me/top` ranks artists and songs over about four weeks, six
 * months and a year, without play counts, and has nothing for a week or for
 * albums. So albums are ranked from the top songs, and the last seven days
 * are counted from the plays this phone has heard ([PlayLog]) together with
 * the last 50 plays Spotify reports for the account's other devices.
 */
enum class StatsPeriod(@StringRes val label: Int, val range: String?) {
    Week(R.string.period_week, null),
    Month(R.string.period_month, "short_term"),
    HalfYear(R.string.period_half_year, "medium_term"),
    Year(R.string.period_year, "long_term"),
}

enum class StatsKind(@StringRes val label: Int) {
    Artists(R.string.artists),
    Songs(R.string.songs),
    Albums(R.string.albums),
}

data class RankedSong(val song: Song, val plays: Int? = null)

/** An artist or an album in a ranking. [songs] counts the ranked songs from an album. */
data class RankedItem(val collection: Collection, val plays: Int? = null, val songs: Int = 0)

data class ListeningStats(
    val artists: List<RankedItem> = emptyList(),
    val songs: List<RankedSong> = emptyList(),
    val albums: List<RankedItem> = emptyList(),
    /** Plays and minutes, known only for a counted period. */
    val plays: Int? = null,
    val minutes: Int? = null,
)

data class Credit(val name: String, val uri: String?)

/** One song heard, here or on another device. [at] is in Unix milliseconds. */
data class Play(
    val uri: String,
    val name: String,
    val artists: List<Credit>,
    val album: String,
    val albumUri: String?,
    val imageUrl: String?,
    val durationMs: Long,
    val at: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("uri", uri)
        .put("name", name)
        .put(
            "artists",
            JSONArray().also { array ->
                artists.forEach { array.put(JSONObject().put("name", it.name).put("uri", it.uri ?: JSONObject.NULL)) }
            },
        )
        .put("album", album)
        .put("album_uri", albumUri ?: JSONObject.NULL)
        .put("image", imageUrl ?: JSONObject.NULL)
        .put("duration_ms", durationMs)
        .put("at", at)

    companion object {
        fun fromJson(o: JSONObject): Play? {
            val uri = o.optString("uri")
            if (uri.isEmpty()) return null
            return Play(
                uri = uri,
                name = o.optString("name"),
                artists = o.optJSONArray("artists").objects().map { Credit(it.optString("name"), it.optStringOrNull("uri")) },
                album = o.optString("album"),
                albumUri = o.optStringOrNull("album_uri"),
                imageUrl = o.optStringOrNull("image"),
                durationMs = o.optLong("duration_ms"),
                at = o.optLong("at"),
            )
        }

        /** A play from `/me/player/recently-played`, which dates it when it ends. */
        fun fromRecent(o: JSONObject): Play? {
            val track = o.optJSONObject("track") ?: return null
            val uri = track.optString("uri")
            val at = parseInstant(o.optString("played_at")) ?: return null
            if (uri.isEmpty()) return null
            val album = track.optJSONObject("album")
            return Play(
                uri = uri,
                name = track.optString("name"),
                artists = track.optJSONArray("artists").objects().map { Credit(it.optString("name"), it.optStringOrNull("uri")) },
                album = album?.optString("name") ?: "",
                albumUri = album?.optStringOrNull("uri"),
                imageUrl = album?.optJSONArray("images").imageUrl(),
                durationMs = track.optLong("duration_ms"),
                at = at,
            )
        }

        private fun parseInstant(text: String): Long? =
            runCatching { java.time.Instant.parse(text).toEpochMilli() }.getOrNull()
    }
}

/** A play counts after 30 seconds, or halfway through a shorter song. */
fun countsAfter(durationMs: Long): Long = minOf(30_000L, durationMs / 2).coerceAtLeast(1_000L)

/**
 * Watches the player's reports and says when the song playing has been
 * listened to long enough to count as a play. Skips are not counted, and a
 * song played again from the start counts again.
 */
class PlayCounter {
    private var uri: String? = null
    private var listened = 0L
    private var lastAt = 0L
    private var lastPosition = 0L
    private var counted = false

    /** Feeds one report taken at [now]; returns the play once it counts. */
    fun observe(state: PlayerState, now: Long): Play? {
        val track = state.track
        if (track == null) {
            uri = null
            return null
        }
        val position = state.positionNow(now)
        val restarted = track.uri == uri && position + 5_000 < lastPosition
        if (track.uri != uri || restarted) {
            uri = track.uri
            listened = 0
            counted = false
        } else if (state.playing && !state.loading) {
            // A long gap means reports stopped (the app was asleep); only
            // a couple of seconds of it are taken as listening.
            listened += (now - lastAt).coerceIn(0, 2_000)
        }
        lastAt = now
        lastPosition = position
        if (counted || listened < countsAfter(track.durationMs)) return null
        counted = true
        val credits = track.artistNames.ifEmpty { listOf(track.artists) }
            .mapIndexed { i, name -> Credit(name, track.artistUris.getOrNull(i)) }
        return Play(
            uri = track.uri,
            name = track.title,
            artists = credits,
            album = track.album,
            albumUri = null,
            imageUrl = track.artUrl,
            durationMs = track.durationMs,
            at = now,
        )
    }
}

/** How long after the play heard here Spotify may still report the same play, past the song's length. */
private const val SAME_PLAY_MS = 60_000L

/**
 * The plays heard here and the ones Spotify reports, newest first. Spotify
 * does not always record plays from this phone, and when it does it dates
 * them at their end: a report of the same song from up to its length (and
 * a minute) after a play heard here is that play, and is kept once.
 */
fun mergePlays(local: List<Play>, remote: List<Play>): List<Play> {
    val unmatched = local.groupBy { it.uri }.mapValues { (_, plays) -> plays.map { it.at }.toMutableList() }
    val extra = remote.sortedBy { it.at }.filter { report ->
        val times = unmatched[report.uri] ?: return@filter true
        val lag = report.durationMs + SAME_PLAY_MS
        val match = times.filter { report.at - it in -SAME_PLAY_MS..lag }.minOrNull() ?: return@filter true
        times.remove(match)
        false
    }
    return (local + extra).sortedByDescending { it.at }
}

private fun artistId(uri: String) = uri.substringAfterLast(':')

/**
 * Counts [plays] (newest first) made at or after [since]. Ties keep the
 * most recently played first. [known] lends artists their pictures, which
 * a play does not carry.
 */
fun statsFromPlays(plays: List<Play>, since: Long, known: List<Collection> = emptyList()): ListeningStats {
    val pictures = known.associateBy { it.uri }
    val counted = plays.filter { it.at >= since }
    val songs = LinkedHashMap<String, Pair<Play, Int>>()
    val artists = LinkedHashMap<String, Pair<Credit, Int>>()
    val albums = LinkedHashMap<String, Triple<Play, Int, MutableSet<String>>>()
    for (play in counted) {
        songs[play.uri] = (songs[play.uri]?.first ?: play) to ((songs[play.uri]?.second ?: 0) + 1)
        for (credit in play.artists.distinctBy { it.uri ?: it.name }) {
            if (credit.name.isEmpty()) continue
            val key = credit.uri ?: "name:${credit.name}"
            artists[key] = (artists[key]?.first ?: credit) to ((artists[key]?.second ?: 0) + 1)
        }
        if (play.album.isNotEmpty()) {
            // A play heard here knows the album's name, not its URI.
            val key = "${play.album}\u0000${play.artists.firstOrNull()?.name.orEmpty()}"
            val held = albums[key]
            if (held == null) {
                albums[key] = Triple(play, 1, mutableSetOf(play.uri))
            } else {
                held.third += play.uri
                val first = if (held.first.albumUri == null && play.albumUri != null) play else held.first
                albums[key] = Triple(first, held.second + 1, held.third)
            }
        }
    }
    return ListeningStats(
        songs = songs.values.sortedByDescending { it.second }.map { (play, count) ->
            RankedSong(
                Song(
                    uri = play.uri,
                    name = play.name,
                    artists = play.artists.joinToString(", ") { it.name },
                    album = play.album,
                    imageUrl = play.imageUrl,
                    durationMs = play.durationMs,
                    playable = true,
                ),
                count,
            )
        },
        artists = artists.values.sortedByDescending { it.second }.map { (credit, count) ->
            val uri = credit.uri.orEmpty()
            val collection = pictures[uri] ?: Collection(
                id = if (uri.isEmpty()) "" else artistId(uri),
                uri = uri,
                name = credit.name,
                // The screen names the kind in the phone's language.
                subtitle = "",
                imageUrl = null,
                kind = Collection.Kind.Artist,
            )
            RankedItem(collection, count)
        },
        albums = albums.values.sortedByDescending { it.second }.map { (play, count, distinct) ->
            val uri = play.albumUri.orEmpty()
            RankedItem(
                Collection(
                    id = if (uri.isEmpty()) "" else artistId(uri),
                    uri = uri,
                    name = play.album,
                    subtitle = play.artists.firstOrNull()?.name.orEmpty(),
                    imageUrl = play.imageUrl,
                    kind = Collection.Kind.Album,
                ),
                count,
                distinct.size,
            )
        },
        plays = counted.size,
        minutes = (counted.sumOf { it.durationMs } / 60_000).toInt(),
    )
}

/**
 * A period's rankings from Spotify's top artists and songs, each song with
 * its album. An album scores its songs' places counted from the bottom, so
 * a song at the top outweighs one further down, and an album with several
 * ranked songs rises above one with a single song; a tie keeps the album
 * met first.
 */
fun statsFromTop(artists: List<Collection>, songs: List<Pair<Song, Collection?>>): ListeningStats {
    val scores = LinkedHashMap<String, Triple<Collection, Int, Int>>()
    songs.forEachIndexed { rank, (_, album) ->
        if (album == null || album.uri.isEmpty()) return@forEachIndexed
        val weight = songs.size - rank
        val held = scores[album.uri]
        scores[album.uri] = Triple(album, (held?.second ?: 0) + weight, (held?.third ?: 0) + 1)
    }
    return ListeningStats(
        artists = artists.map { RankedItem(it) },
        songs = songs.map { RankedSong(it.first) },
        albums = scores.values.sortedByDescending { it.second }.map { (album, _, count) -> RankedItem(album, songs = count) },
    )
}
