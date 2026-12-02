package io.github.batatinha.spotifast

import kotlin.random.Random

/** Songs looked ahead to find one by another artist or from another album. */
private const val SPREAD_WINDOW = 12

/** How many groups the songs already heard fall into, oldest first. */
private const val HEARD_TIERS = 4

/**
 * Spotifast's shuffle, played as an ordered list rather than by the
 * player's own: each song once, those never heard on this account first
 * and those heard longest ago next, so starting the same playlist again
 * does not bring back the same opening songs; and songs by the same artist
 * or from the same album are spread apart instead of landing together.
 * [lastPlayed] is each song's last play by URI, in milliseconds.
 */
fun smartShuffle(songs: List<Song>, lastPlayed: Map<String, Long>, random: Random = Random.Default): List<Song> {
    val distinct = songs.distinctBy { it.uri }
    val (fresh, heard) = distinct.partition { it.uri !in lastPlayed }
    val byAge = heard.sortedBy { lastPlayed[it.uri] ?: 0L }
    val tierSize = ((byAge.size + HEARD_TIERS - 1) / HEARD_TIERS).coerceAtLeast(1)
    val ordered = fresh.shuffled(random) + byAge.chunked(tierSize).flatMap { it.shuffled(random) }
    return spreadApart(ordered)
}

/**
 * The songs in about the same order, with each artist and album spread
 * apart: each next song is taken from the next few, by an artist not just
 * heard, and among those from the artist with the most songs still to
 * come, so a prolific artist is spaced out from the start rather than
 * left bunched at the end.
 */
fun spreadApart(songs: List<Song>): List<Song> {
    val pool = songs.toMutableList()
    val left = HashMap<String, Int>()
    pool.forEach { left.merge(it.artistKey(), 1, Int::plus) }
    val result = ArrayList<Song>(songs.size)
    while (pool.isNotEmpty()) {
        val recentArtists = result.takeLast(2).map { it.artistKey() }.toSet()
        val lastArtist = result.lastOrNull()?.artistKey()
        val lastAlbum = result.lastOrNull()?.album?.takeIf { it.isNotBlank() }
        fun choose(range: IntRange, ok: (Song) -> Boolean): Int? =
            range.filter { ok(pool[it]) }.maxByOrNull { i -> (left[pool[i].artistKey()] ?: 0) * 1000 - i }
        val window = 0 until minOf(SPREAD_WINDOW, pool.size)
        val pick = choose(window) { it.artistKey() !in recentArtists && (lastAlbum == null || it.album != lastAlbum) }
            ?: choose(window) { it.artistKey() !in recentArtists }
            ?: choose(pool.indices) { it.artistKey() != lastArtist }
            ?: 0
        val song = pool.removeAt(pick)
        left.merge(song.artistKey(), -1, Int::plus)
        result += song
    }
    return result
}

private fun Song.artistKey(): String =
    artistUris.firstOrNull() ?: artists.substringBefore(",").trim().lowercase()

/** Each song's last play on this account, from the play log. */
fun lastPlays(plays: List<Play>): Map<String, Long> {
    val last = HashMap<String, Long>()
    plays.forEach { play -> if (play.at > (last[play.uri] ?: 0L)) last[play.uri] = play.at }
    return last
}
