import Foundation

// ----- Songs kept by playlist version -----

/// The songs of each playlist opened, kept on the phone with the playlist's
/// version (Spotify's `snapshot_id`), so opening one that has not changed
/// asks Spotify nothing: a playlist of 7870 songs was 79 calls every time
/// the API cache's 15 minutes ran out. Only what the app shows is kept,
/// compressed by the file system's own means: about 300 bytes a song, under
/// `maxBytes` in all, the playlists opened longest ago dropped first.
enum SongStore {
    static let maxBytes = 10 * 1024 * 1024

    /// Set at launch; nothing is kept until then.
    nonisolated(unsafe) static var directory: URL?

    struct Kept: Codable {
        let version: String
        let saved: Double
        let songs: [Song]
    }

    static func get(_ key: String) -> Kept? {
        guard let file = file(key), let data = try? Data(contentsOf: file),
              let kept = try? JSONDecoder().decode(Kept.self, from: data) else { return nil }
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
        return kept
    }

    static func put(_ key: String, version: String, songs: [Song]) {
        guard let file = file(key) else { return }
        let kept = Kept(version: version, saved: Date().timeIntervalSince1970, songs: songs)
        guard let data = try? JSONEncoder().encode(kept) else { return }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: file, options: .atomic)
        trim()
    }

    /// Forgets `key`'s songs, after the app changed them itself.
    static func drop(_ key: String) {
        if let file = file(key) { try? FileManager.default.removeItem(at: file) }
    }

    static func clear() {
        if let directory { try? FileManager.default.removeItem(at: directory) }
    }

    private static func file(_ key: String) -> URL? {
        let safe = key.filter { $0.isLetter || $0.isNumber }
        guard !safe.isEmpty else { return nil }
        return directory?.appendingPathComponent("\(safe).json")
    }

    private static func trim() {
        guard let directory else { return }
        let keys: [URLResourceKey] = [.contentModificationDateKey, .fileSizeKey]
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: keys)) ?? []
        var sized = files.compactMap { url -> (URL, Date, Int)? in
            guard let values = try? url.resourceValues(forKeys: Set(keys)) else { return nil }
            return (url, values.contentModificationDate ?? .distantPast, values.fileSize ?? 0)
        }
        var total = sized.reduce(0) { $0 + $1.2 }
        sized.sort { $0.1 < $1.1 }
        for (url, _, size) in sized where total > maxBytes {
            try? FileManager.default.removeItem(at: url)
            total -= size
        }
    }
}

// ----- Spotify's refusals -----

/// When a Spotify refusal ends, as a Unix time, from the core's
/// "Too many requests (until …)".
func limitedUntil(_ message: String) -> Int? {
    guard let range = message.range(of: #"Too many requests \(until (\d+)\)"#, options: .regularExpression) else { return nil }
    return Int(message[range].filter(\.isNumber))
}

/// Spotify's refusals in the phone's language, with the time they end when known.
func readable(_ message: String) -> String {
    guard message.contains("Too many requests") else { return message }
    guard let until = limitedUntil(message) else {
        return String(localized: "Spotify is refusing this for now. Try again in a while.")
    }
    let time = Date(timeIntervalSince1970: TimeInterval(until)).formatted(date: .omitted, time: .shortened)
    return String(localized: "Spotify is refusing this until \(time). Try again then.")
}

// ----- Spotifast's own shuffle -----

/// Spotifast's shuffle, played as an ordered list rather than by the
/// player's own: each song once, those never heard on this account first
/// and those heard longest ago next, so starting the same playlist again
/// does not bring back the same opening songs; and songs by the same artist
/// or from the same album are spread apart. `lastPlayed` is each song's
/// last play by URI, in milliseconds.
func smartShuffle(_ songs: [Song], lastPlayed: [String: Int64]) -> [Song] {
    var seen = Set<String>()
    let distinct = songs.filter { seen.insert($0.uri).inserted }
    let fresh = distinct.filter { lastPlayed[$0.uri] == nil }.shuffled()
    let heard = distinct.filter { lastPlayed[$0.uri] != nil }.sorted { (lastPlayed[$0.uri] ?? 0) < (lastPlayed[$1.uri] ?? 0) }
    let tiers = 4
    let tierSize = max(1, (heard.count + tiers - 1) / tiers)
    var ordered = fresh
    var start = 0
    while start < heard.count {
        ordered += heard[start..<min(start + tierSize, heard.count)].shuffled()
        start += tierSize
    }
    return spreadApart(ordered)
}

private func artistKey(_ song: Song) -> String {
    song.artistUris.first ?? song.artists.components(separatedBy: ",").first?.trimmingCharacters(in: .whitespaces).lowercased() ?? ""
}

/// The songs in about the same order, with each artist and album spread apart.
func spreadApart(_ songs: [Song]) -> [Song] {
    let window = 12
    var pool = songs
    var left: [String: Int] = [:]
    for song in pool { left[artistKey(song), default: 0] += 1 }
    var result: [Song] = []
    result.reserveCapacity(songs.count)
    while !pool.isEmpty {
        let recent = Set(result.suffix(2).map(artistKey))
        let lastArtist = result.last.map(artistKey)
        let lastAlbum = result.last?.album.isEmpty == false ? result.last?.album : nil
        func choose(_ range: Range<Int>, _ ok: (Song) -> Bool) -> Int? {
            range.filter { ok(pool[$0]) }.max { a, b in
                ((left[artistKey(pool[a])] ?? 0) * 1000 - a) < ((left[artistKey(pool[b])] ?? 0) * 1000 - b)
            }
        }
        let near = 0..<min(window, pool.count)
        let pick = choose(near) { !recent.contains(artistKey($0)) && (lastAlbum == nil || $0.album != lastAlbum) }
            ?? choose(near) { !recent.contains(artistKey($0)) }
            ?? choose(0..<pool.count) { artistKey($0) != lastArtist }
            ?? 0
        let song = pool.remove(at: pick)
        left[artistKey(song), default: 1] -= 1
        result.append(song)
    }
    return result
}

/// Each song's last play on this account, from the play log.
func lastPlays(_ plays: [Play]) -> [String: Int64] {
    var last: [String: Int64] = [:]
    for play in plays where play.at > (last[play.uri] ?? 0) { last[play.uri] = play.at }
    return last
}

// ----- Explicit and clean editions -----

/// Which edition to keep of a song Spotify has twice, explicit and clean.
enum Edition: String { case both, explicit, clean }

/// One song of each pair Spotify lists twice (same name and artists, one
/// explicit and one clean), in the place of the first: the explicit one
/// for `.explicit`, the clean one for `.clean`; `.both` keeps everything.
func keepEdition(_ songs: [Song], _ keep: Edition) -> [Song] {
    guard keep != .both else { return songs }
    var groups: [String: [Song]] = [:]
    for song in songs { groups["\(song.name.lowercased())|\(song.artists.lowercased())", default: []].append(song) }
    var done = Set<String>()
    var result: [Song] = []
    for song in songs {
        let key = "\(song.name.lowercased())|\(song.artists.lowercased())"
        guard !done.contains(key) else { continue }
        done.insert(key)
        let group = groups[key] ?? [song]
        let wanted = group.first { $0.explicit == (keep == .explicit) } ?? group[0]
        result.append(wanted)
    }
    return result
}

// ----- Importing playlists -----

/// A song to look for in Spotify, read from an imported file.
struct ImportedTrack: Equatable {
    let title: String
    let artist: String
}

/// The songs of an M3U playlist (`#EXTINF` lines, or file names as
/// "Artist - Title") or of a CSV with title and artist columns.
func parseImport(_ text: String) -> [ImportedTrack] {
    let lines = text.components(separatedBy: .newlines)
        .map { $0.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "\u{FEFF}", with: "") }
        .filter { !$0.isEmpty }
    guard let first = lines.first else { return [] }
    let header = csvRow(first).map { $0.trimmingCharacters(in: .whitespaces).lowercased() }
    let titleColumn = header.firstIndex { ["title", "track name", "name", "titulo", "título"].contains($0) }
    let artistColumn = header.firstIndex { ["artist", "artists", "artist name(s)", "artista"].contains($0) }
    if let titleColumn, let artistColumn {
        return lines.dropFirst().compactMap { line in
            let row = csvRow(line)
            let title = titleColumn < row.count ? row[titleColumn].trimmingCharacters(in: .whitespaces) : ""
            let artist = artistColumn < row.count ? row[artistColumn].trimmingCharacters(in: .whitespaces) : ""
            return title.isEmpty ? nil : ImportedTrack(title: title, artist: artist)
        }
    }
    var tracks: [ImportedTrack] = []
    var pending: ImportedTrack?
    for line in lines {
        if line.uppercased().hasPrefix("#EXTINF") {
            let info = line.firstIndex(of: ",").map { String(line[line.index(after: $0)...]) } ?? ""
            pending = splitArtistTitle(info.trimmingCharacters(in: .whitespaces))
        } else if line.hasPrefix("#") {
            continue
        } else {
            var name = line.components(separatedBy: "/").last ?? line
            name = name.components(separatedBy: "\\").last ?? name
            if let dot = name.lastIndex(of: ".") { name = String(name[..<dot]) }
            tracks.append(pending ?? splitArtistTitle(name))
            pending = nil
        }
    }
    return tracks.filter { !$0.title.trimmingCharacters(in: .whitespaces).isEmpty }
}

private func splitArtistTitle(_ text: String) -> ImportedTrack {
    if let range = text.range(of: " - ") {
        return ImportedTrack(title: String(text[range.upperBound...]).trimmingCharacters(in: .whitespaces),
                             artist: String(text[..<range.lowerBound]).trimmingCharacters(in: .whitespaces))
    }
    return ImportedTrack(title: text.trimmingCharacters(in: .whitespaces), artist: "")
}

/// One CSV line's fields, with quoted fields and doubled quotes inside them.
func csvRow(_ line: String) -> [String] {
    var fields: [String] = []
    var field = ""
    var quoted = false
    let chars = Array(line)
    var i = 0
    while i < chars.count {
        let c = chars[i]
        if quoted && c == "\"" && i + 1 < chars.count && chars[i + 1] == "\"" {
            field.append("\"")
            i += 1
        } else if c == "\"" {
            quoted.toggle()
        } else if c == "," && !quoted {
            fields.append(field)
            field = ""
        } else {
            field.append(c)
        }
        i += 1
    }
    fields.append(field)
    return fields
}

/// A playlist as an M3U file, with each song's artist, title and length.
func m3u(_ songs: [Song]) -> String {
    var lines = ["#EXTM3U"]
    for song in songs {
        lines.append("#EXTINF:\(song.durationMs / 1000),\(song.artists) - \(song.name)")
        lines.append(song.uri)
    }
    return lines.joined(separator: "\n") + "\n"
}
