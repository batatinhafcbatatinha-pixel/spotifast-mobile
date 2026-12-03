package io.github.batatinha.spotifast

import org.json.JSONArray
import org.json.JSONObject

/** The listener's own stars (0 for none, up to 5) and tags for a song or an album, kept on the phone. */
data class Rating(val stars: Int = 0, val tags: List<String> = emptyList()) {
    val isEmpty: Boolean get() = stars == 0 && tags.isEmpty()

    fun toJson(): JSONObject = JSONObject().put("stars", stars).put("tags", JSONArray(tags))

    companion object {
        fun fromJson(o: JSONObject) = Rating(o.optInt("stars").coerceIn(0, 5), o.optJSONArray("tags").strings())

        fun mapFrom(text: String?): Map<String, Rating> {
            val o = runCatching { JSONObject(text ?: return emptyMap()) }.getOrNull() ?: return emptyMap()
            return o.keys().asSequence().associateWith { fromJson(o.getJSONObject(it)) }
        }

        fun store(ratings: Map<String, Rating>): String = JSONObject(ratings.mapValues { it.value.toJson() }).toString()
    }
}

/** Splits what the listener typed into tags: by commas, trimmed, without repeats. */
fun parseTags(text: String): List<String> =
    text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

fun collectionToJson(c: Collection): JSONObject = JSONObject()
    .put("id", c.id).put("uri", c.uri).put("name", c.name).put("subtitle", c.subtitle)
    .put("image", c.imageUrl).put("kind", c.kind.name).put("release_date", c.releaseDate).put("total", c.total)
    // Everything else, so a saved copy of the library filters and sorts like the live one.
    .put("order", c.order).put("owner", c.ownerId).put("added_at", c.addedAt).put("description", c.description)
    .put("public", c.public).put("collaborative", c.collaborative).put("can_edit", c.canEdit)
    .put("group", c.group).put("artists", if (c.artistUris.isEmpty()) null else JSONArray(c.artistUris))
    .put("snapshot", c.snapshot)

fun collectionFromJson(o: JSONObject): Collection? = runCatching {
    Collection(
        id = o.getString("id"),
        uri = o.getString("uri"),
        name = o.optString("name"),
        subtitle = o.optString("subtitle"),
        imageUrl = o.optStringOrNull("image"),
        kind = Collection.Kind.valueOf(o.getString("kind")),
        releaseDate = o.optStringOrNull("release_date"),
        total = o.optInt("total"),
        order = o.optInt("order"),
        ownerId = o.optStringOrNull("owner"),
        addedAt = o.optStringOrNull("added_at"),
        description = o.optString("description"),
        public = if (o.has("public")) o.optBoolean("public") else null,
        collaborative = o.optBoolean("collaborative"),
        canEdit = o.optBoolean("can_edit"),
        group = o.optStringOrNull("group"),
        artistUris = o.optJSONArray("artists").strings(),
        snapshot = o.optStringOrNull("snapshot"),
    )
}.getOrNull()

/**
 * A playlist made by rules from Liked Songs, written to Spotify as an
 * ordinary playlist and refreshed with the rules: by artist, by year, only
 * what was never heard here, or at least [minPlays] plays, ordered by
 * [order], at most [limit] songs.
 */
data class SmartRules(
    val name: String,
    val artist: String = "",
    val fromYear: Int? = null,
    val toYear: Int? = null,
    val neverHeard: Boolean = false,
    val minPlays: Int = 0,
    val minStars: Int = 0,
    val tag: String = "",
    val order: SmartOrder = SmartOrder.Newest,
    val limit: Int = 100,
    /** The Spotify playlist it writes, once made. */
    val playlistId: String? = null,
    val updatedAt: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("artist", artist).put("from_year", fromYear).put("to_year", toYear)
        .put("never_heard", neverHeard).put("min_plays", minPlays).put("min_stars", minStars).put("tag", tag)
        .put("order", order.name).put("limit", limit).put("playlist_id", playlistId).put("updated_at", updatedAt)

    companion object {
        fun fromJson(o: JSONObject) = SmartRules(
            name = o.optString("name"),
            artist = o.optString("artist"),
            fromYear = if (o.isNull("from_year")) null else o.optInt("from_year"),
            toYear = if (o.isNull("to_year")) null else o.optInt("to_year"),
            neverHeard = o.optBoolean("never_heard"),
            minPlays = o.optInt("min_plays"),
            minStars = o.optInt("min_stars"),
            tag = o.optString("tag"),
            order = runCatching { SmartOrder.valueOf(o.optString("order")) }.getOrDefault(SmartOrder.Newest),
            limit = o.optInt("limit", 100).coerceIn(1, 10_000),
            playlistId = o.optStringOrNull("playlist_id"),
            updatedAt = o.optLong("updated_at"),
        )

        fun listFrom(text: String?): List<SmartRules> =
            runCatching { JSONArray(text ?: "[]").objects().map(::fromJson) }.getOrDefault(emptyList())

        fun store(list: List<SmartRules>): String = JSONArray(list.map { it.toJson() }).toString()
    }
}

enum class SmartOrder(val label: Int) {
    Newest(R.string.sort_added_new),
    MostPlayed(R.string.sort_most_played),
    Random(R.string.shuffle),
}

/** The songs of [liked] that [rules] choose, in its order. */
fun applyRules(
    rules: SmartRules,
    liked: List<Song>,
    plays: Map<String, Int>,
    ratings: Map<String, Rating>,
    random: kotlin.random.Random = kotlin.random.Random.Default,
): List<Song> {
    val picked = liked.filter { song ->
        val year = song.releaseDate?.take(4)?.toIntOrNull()
        val rating = ratings[song.uri]
        (rules.artist.isBlank() || song.artists.contains(rules.artist.trim(), ignoreCase = true)) &&
            (rules.fromYear == null || (year != null && year >= rules.fromYear)) &&
            (rules.toYear == null || (year != null && year <= rules.toYear)) &&
            (!rules.neverHeard || (plays[song.uri] ?: 0) == 0) &&
            (plays[song.uri] ?: 0) >= rules.minPlays &&
            (rating?.stars ?: 0) >= rules.minStars &&
            (rules.tag.isBlank() || rating?.tags?.any { it.equals(rules.tag.trim(), ignoreCase = true) } == true)
    }
    val ordered = when (rules.order) {
        SmartOrder.Newest -> picked.sortedByDescending { it.addedAt ?: "" }
        SmartOrder.MostPlayed -> picked.sortedByDescending { plays[it.uri] ?: 0 }
        SmartOrder.Random -> picked.shuffled(random)
    }
    return ordered.distinctBy { it.uri }.take(rules.limit)
}

/**
 * What to remove so a playlist keeps each song once: for each URI listed
 * more than once, its first place. Other versions of a song, from another
 * album or a remaster, have their own URI and are not duplicates.
 */
fun duplicates(songs: List<Song>): Map<String, Int> {
    val sorted = songs.sortedBy { it.order }
    val counts = sorted.groupingBy { it.uri }.eachCount()
    return sorted.filter { (counts[it.uri] ?: 0) > 1 && !it.isLocal() }
        .distinctBy { it.uri }
        .associate { it.uri to sorted.indexOfFirst { s -> s.uri == it.uri } }
}

/** One play from the log as a song, to list it. */
fun Play.toSong(order: Int): Song = Song(
    uri = uri,
    name = name,
    artists = artists.joinToString(", ") { it.name },
    album = album,
    imageUrl = imageUrl,
    durationMs = durationMs,
    playable = true,
    order = order,
    addedAt = java.time.Instant.ofEpochMilli(at).toString(),
    artistUris = artists.mapNotNull { it.uri },
)

/** Each song's number of plays in the log. */
fun playCounts(plays: List<Play>): Map<String, Int> = plays.groupingBy { it.uri }.eachCount()

/** When a Spotify refusal ends, as a Unix time, from the core's "Too many requests (until …)". */
fun limitedUntil(message: String): Long? =
    Regex("Too many requests \\(until (\\d+)\\)").find(message)?.groupValues?.get(1)?.toLongOrNull()

/** A track to look for in Spotify, read from an imported file. */
data class ImportedTrack(val title: String, val artist: String)

/**
 * The tracks of an M3U playlist (from `#EXTINF` lines, or from file names
 * like "Artist - Title.mp3") or of a CSV with `title` and `artist` (or
 * `artists`) columns, such as Spotifast's own export.
 */
fun parseImport(text: String): List<ImportedTrack> {
    val lines = text.lines().map { it.trim().removePrefix("﻿") }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return emptyList()
    val header = csvRow(lines.first()).map { it.trim().lowercase() }
    val titleColumn = header.indexOfFirst { it == "title" || it == "track name" || it == "name" || it == "titulo" || it == "título" }
    val artistColumn = header.indexOfFirst { it == "artist" || it == "artists" || it == "artist name(s)" || it == "artista" }
    if (titleColumn >= 0 && artistColumn >= 0) {
        return lines.drop(1).mapNotNull { line ->
            val row = csvRow(line)
            val title = row.getOrNull(titleColumn)?.trim().orEmpty()
            if (title.isEmpty()) null else ImportedTrack(title, row.getOrNull(artistColumn)?.trim().orEmpty())
        }
    }
    val tracks = mutableListOf<ImportedTrack>()
    var pending: ImportedTrack? = null
    for (line in lines) {
        when {
            line.startsWith("#EXTINF", ignoreCase = true) -> {
                val info = line.substringAfter(",", "").trim()
                pending = splitArtistTitle(info)
            }
            line.startsWith("#") -> Unit
            else -> {
                tracks += pending ?: splitArtistTitle(line.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.'))
                pending = null
            }
        }
    }
    return tracks.filter { it.title.isNotBlank() }
}

private fun splitArtistTitle(text: String): ImportedTrack {
    val parts = text.split(" - ", limit = 2)
    return if (parts.size == 2) ImportedTrack(parts[1].trim(), parts[0].trim()) else ImportedTrack(text.trim(), "")
}

/** One CSV line's fields, with quoted fields and doubled quotes inside them. */
fun csvRow(line: String): List<String> {
    val fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i]
        when {
            quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> { fields += field.toString(); field.clear() }
            else -> field.append(c)
        }
        i++
    }
    fields += field.toString()
    return fields
}
