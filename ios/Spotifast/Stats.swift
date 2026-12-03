import Foundation

/// Listening statistics: the most played artists, songs and albums.
///
/// Spotify's `/me/top` ranks artists and songs over about four weeks, six
/// months and a year, without play counts, and has nothing for a week or for
/// albums. So albums are ranked from the top songs, and the last seven days
/// are counted from the plays this phone has heard (`PlayLog`) together with
/// the last 50 plays Spotify reports for the account's other devices.
enum StatsPeriod: String, CaseIterable, Identifiable {
    case week, month, halfYear, year
    var id: String { rawValue }

    var label: String {
        switch self {
        case .week: String(localized: "Last 7 days")
        case .month: String(localized: "Last 4 weeks")
        case .halfYear: String(localized: "Last 6 months")
        case .year: String(localized: "Past year")
        }
    }

    /// Spotify's `time_range`, or nil for the week this app counts.
    var range: String? {
        switch self {
        case .week: nil
        case .month: "short_term"
        case .halfYear: "medium_term"
        case .year: "long_term"
        }
    }
}

enum StatsKind: String, CaseIterable, Identifiable {
    case artists, songs, albums
    var id: String { rawValue }

    var label: String {
        switch self {
        case .artists: String(localized: "Artists")
        case .songs: String(localized: "Songs")
        case .albums: String(localized: "Albums")
        }
    }
}

struct RankedSong {
    let song: Song
    var plays: Int?
}

/// An artist or an album in a ranking. `songs` counts the ranked songs from an album.
struct RankedItem {
    let collection: MusicList
    var plays: Int?
    var songs = 0
}

struct ListeningStats {
    var artists: [RankedItem] = []
    var songs: [RankedSong] = []
    var albums: [RankedItem] = []
    /// Plays and minutes, known only for a counted period.
    var plays: Int?
    var minutes: Int?
}

struct Credit: Codable, Equatable {
    let name: String
    let uri: String?
}

/// One song heard, here or on another device. `at` is in Unix milliseconds.
struct Play: Codable, Equatable {
    let uri: String
    let name: String
    let artists: [Credit]
    let album: String
    let albumUri: String?
    let imageUrl: String?
    let durationMs: Int
    let at: Int64

    enum CodingKeys: String, CodingKey {
        case uri, name, artists, album, at
        case albumUri = "album_uri"
        case imageUrl = "image"
        case durationMs = "duration_ms"
    }

    /// A play from `/me/player/recently-played`, which dates it when it ends.
    static func fromRecent(_ o: JSON) -> Play? {
        guard let track = o.object("track"), let uri = track.string("uri"),
              let at = parseInstant(o.text("played_at")) else { return nil }
        let album = track.object("album")
        return Play(
            uri: uri,
            name: track.text("name"),
            artists: track.objects("artists").map { Credit(name: $0.text("name"), uri: $0.string("uri")) },
            album: album?.text("name") ?? "",
            albumUri: album?.string("uri"),
            imageUrl: Spotifast.imageUrl(album?.objects("images") ?? []),
            durationMs: track.int("duration_ms"),
            at: at
        )
    }
}

private func parseInstant(_ text: String) -> Int64? {
    let withFraction = ISO8601DateFormatter()
    withFraction.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    guard let date = withFraction.date(from: text) ?? ISO8601DateFormatter().date(from: text) else { return nil }
    return Int64(date.timeIntervalSince1970 * 1000)
}

/// A play counts after 30 seconds, or halfway through a shorter song.
func countsAfter(_ durationMs: Int) -> Int64 { max(1_000, min(30_000, Int64(durationMs) / 2)) }

/// Watches the player's reports and says when the song playing has been
/// listened to long enough to count as a play. Skips are not counted, and a
/// song played again from the start counts again.
struct PlayCounter {
    private var uri: String?
    private var listened: Int64 = 0
    private var lastAt: Int64 = 0
    private var lastPosition: Int64 = 0
    private var counted = false

    /// Feeds one report taken at `now`; returns the play once it counts.
    mutating func observe(_ state: PlayerState, now: Int64) -> Play? {
        guard let track = state.track else {
            uri = nil
            return nil
        }
        let position = Int64(state.positionNow(now))
        let restarted = track.uri == uri && position + 5_000 < lastPosition
        if track.uri != uri || restarted {
            uri = track.uri
            listened = 0
            counted = false
        } else if state.playing && !state.loading {
            // A long gap means reports stopped (the app was asleep); only
            // a couple of seconds of it are taken as listening.
            listened += min(max(now - lastAt, 0), 2_000)
        }
        lastAt = now
        lastPosition = position
        if counted || listened < countsAfter(track.durationMs) { return nil }
        counted = true
        let names = track.artistNames.isEmpty ? [track.artists] : track.artistNames
        let credits = names.enumerated().map { i, name in
            Credit(name: name, uri: i < track.artistUris.count ? track.artistUris[i] : nil)
        }
        return Play(uri: track.uri, name: track.title, artists: credits, album: track.album,
                    albumUri: nil, imageUrl: track.artUrl, durationMs: track.durationMs, at: now)
    }
}

/// How long after the play heard here Spotify may still report the same play, past the song's length.
private let samePlayMs: Int64 = 60_000

/// The plays heard here and the ones Spotify reports, newest first. Spotify
/// does not always record plays from this phone, and when it does it dates
/// them at their end: a report of the same song from up to its length (and
/// a minute) after a play heard here is that play, and is kept once.
func mergePlays(_ local: [Play], _ remote: [Play]) -> [Play] {
    var unmatched = Dictionary(grouping: local, by: \.uri).mapValues { $0.map(\.at) }
    var extra: [Play] = []
    for report in remote.sorted(by: { $0.at < $1.at }) {
        guard var times = unmatched[report.uri] else {
            extra.append(report)
            continue
        }
        let lag = Int64(report.durationMs) + samePlayMs
        let candidates = times.filter { (-samePlayMs...lag).contains(report.at - $0) }
        guard let match = candidates.min(), let index = times.firstIndex(of: match) else {
            extra.append(report)
            continue
        }
        times.remove(at: index)
        unmatched[report.uri] = times
    }
    return (local + extra).sorted { $0.at > $1.at }
}

private func spotifyId(_ uri: String) -> String {
    uri.split(separator: ":").last.map(String.init) ?? ""
}

/// Counts `plays` (newest first) made at or after `since`. Ties keep the
/// most recently played first. `known` lends artists their pictures, which
/// a play does not carry.
func statsFromPlays(_ plays: [Play], since: Int64, known: [MusicList] = []) -> ListeningStats {
    let pictures = Dictionary(known.map { ($0.uri, $0) }, uniquingKeysWith: { first, _ in first })
    let counted = plays.filter { $0.at >= since }

    // Keys in the order first met, with counts, so a stable sort keeps ties newest first.
    var songOrder: [String] = [], songs: [String: (Play, Int)] = [:]
    var artistOrder: [String] = [], artists: [String: (Credit, Int)] = [:]
    var albumOrder: [String] = [], albums: [String: (Play, Int, Set<String>)] = [:]
    for play in counted {
        if let held = songs[play.uri] {
            songs[play.uri] = (held.0, held.1 + 1)
        } else {
            songOrder.append(play.uri)
            songs[play.uri] = (play, 1)
        }
        var seen = Set<String>()
        for credit in play.artists where !credit.name.isEmpty {
            let key = credit.uri ?? "name:\(credit.name)"
            if !seen.insert(key).inserted { continue }
            if let held = artists[key] {
                artists[key] = (held.0, held.1 + 1)
            } else {
                artistOrder.append(key)
                artists[key] = (credit, 1)
            }
        }
        if !play.album.isEmpty {
            // A play heard here knows the album's name, not its URI.
            let key = "\(play.album)\u{0}\(play.artists.first?.name ?? "")"
            if let held = albums[key] {
                let first = held.0.albumUri == nil && play.albumUri != nil ? play : held.0
                albums[key] = (first, held.1 + 1, held.2.union([play.uri]))
            } else {
                albumOrder.append(key)
                albums[key] = (play, 1, [play.uri])
            }
        }
    }

    func ranked<T>(_ order: [String], _ table: [String: T], count: (T) -> Int) -> [T] {
        order.enumerated().sorted { a, b in
            let ca = count(table[a.element]!), cb = count(table[b.element]!)
            return ca != cb ? ca > cb : a.offset < b.offset
        }.map { table[$0.element]! }
    }

    var stats = ListeningStats()
    stats.songs = ranked(songOrder, songs, count: \.1).map { play, count in
        RankedSong(song: Song(uri: play.uri, name: play.name, artists: play.artists.map(\.name).joined(separator: ", "),
                              album: play.album, imageUrl: play.imageUrl, durationMs: play.durationMs, playable: true),
                   plays: count)
    }
    stats.artists = ranked(artistOrder, artists, count: \.1).map { credit, count in
        let uri = credit.uri ?? ""
        let collection = pictures[uri] ?? MusicList(
            spotifyId: uri.isEmpty ? "" : spotifyId(uri), uri: uri, name: credit.name,
            subtitle: String(localized: "Artist"), imageUrl: nil, kind: .artist
        )
        return RankedItem(collection: collection, plays: count)
    }
    stats.albums = ranked(albumOrder, albums, count: \.1).map { play, count, distinct in
        let uri = play.albumUri ?? ""
        let album = MusicList(
            spotifyId: uri.isEmpty ? "" : spotifyId(uri), uri: uri, name: play.album,
            subtitle: play.artists.first?.name ?? "", imageUrl: play.imageUrl, kind: .album
        )
        return RankedItem(collection: album, plays: count, songs: distinct.count)
    }
    stats.plays = counted.count
    stats.minutes = counted.reduce(0) { $0 + $1.durationMs } / 60_000
    return stats
}

/// A period's rankings from Spotify's top artists and songs, each song with
/// its album. An album scores its songs' places counted from the bottom, so
/// a song at the top outweighs one further down, and an album with several
/// ranked songs rises above one with a single song; a tie keeps the album
/// met first.
func statsFromTop(artists: [MusicList], songs: [(Song, MusicList?)]) -> ListeningStats {
    var order: [String] = []
    var scores: [String: (MusicList, Int, Int)] = [:]
    for (rank, entry) in songs.enumerated() {
        guard let album = entry.1, !album.uri.isEmpty else { continue }
        let weight = songs.count - rank
        if let held = scores[album.uri] {
            scores[album.uri] = (held.0, held.1 + weight, held.2 + 1)
        } else {
            order.append(album.uri)
            scores[album.uri] = (album, weight, 1)
        }
    }
    var stats = ListeningStats()
    stats.artists = artists.map { RankedItem(collection: $0) }
    stats.songs = songs.map { RankedSong(song: $0.0) }
    stats.albums = order.enumerated().sorted { a, b in
        let sa = scores[a.element]!.1, sb = scores[b.element]!.1
        return sa != sb ? sa > sb : a.offset < b.offset
    }.map { let s = scores[$0.element]!; return RankedItem(collection: s.0, songs: s.2) }
    return stats
}

/// The songs played on this phone, and those Spotify reported from other
/// devices, newest first, kept in `plays.json` in the app's private files.
/// Spotify does not always record plays from librespot and tells apps only
/// its last 50 plays, so this is what the Stats tab's last seven days count.
/// Plays older than 400 days go, and at most 5,000 are kept.
@MainActor
final class PlayLog {
    private static let kept = 5_000
    private static let keepMs: Int64 = 400 * 24 * 60 * 60 * 1000

    private let file: URL
    private(set) var plays: [Play] = []
    private var counter = PlayCounter()
    private let writer = DispatchQueue(label: "spotifast.playlog")

    init(directory: URL) {
        file = directory.appendingPathComponent("plays.json")
        if let data = try? Data(contentsOf: file), let saved = try? JSONDecoder().decode([Play].self, from: data) {
            plays = saved
        }
    }

    /// Feeds a player report; a song listened to long enough is written down.
    func observe(_ state: PlayerState, now: Int64 = nowMs()) {
        guard let play = counter.observe(state, now: now) else { return }
        plays = trimmed([play] + plays, now: now)
        save()
    }

    /// Adds the plays Spotify reports (from any device) that are not saved
    /// yet; a report of a play heard here, or one reported before, is not
    /// added again.
    func keepReported(_ reported: [Play]) {
        let merged = mergePlays(plays, reported)
        if merged.count == plays.count { return }
        plays = trimmed(merged, now: nowMs())
        save()
    }

    func clear() {
        plays = []
        save()
    }

    /// Forgets the play of `uri` made at `at` (Unix milliseconds); the
    /// history shows times to the second, so within a second of it.
    func remove(_ uri: String, at: Int64) {
        guard let index = plays.firstIndex(where: { $0.uri == uri && abs($0.at - at) < 1_000 }) else { return }
        plays.remove(at: index)
        save()
    }

    private func trimmed(_ plays: [Play], now: Int64) -> [Play] {
        Array(plays.filter { now - $0.at <= Self.keepMs }.prefix(Self.kept))
    }

    /// Written off the main thread, atomically, so a cut-short write never leaves half a file.
    private func save() {
        let snapshot = plays, path = file
        writer.async {
            if let data = try? JSONEncoder().encode(snapshot) { try? data.write(to: path, options: .atomic) }
        }
    }
}

func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
