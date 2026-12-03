import CoreTransferable
import SwiftUI
import UIKit
import UniformTypeIdentifiers

// ----- Folders made on this phone -----

/// A folder made on this phone to group playlists. Spotify's own folders
/// cannot be edited by apps, so these live only here; a playlist sits in at
/// most one.
struct Folder: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var playlists: [String]

    var uri: String { "spotifast:folder:\(id)" }

    /// The folder as a library row.
    var asList: MusicList {
        let count = playlists.count
        var c = MusicList(spotifyId: id, uri: uri, name: name,
                          subtitle: count == 1 ? String(localized: "1 playlist") : String(localized: "\(count) playlists"),
                          imageUrl: nil, kind: .folder)
        c.total = count
        return c
    }
}

/// `folders` with `playlists` moved into the folder `id`, out of any other.
func moveIntoFolder(_ folders: [Folder], id: String, playlists: [String]) -> [Folder] {
    let moving = Set(playlists)
    return folders.map { folder in
        var f = folder
        if f.id == id {
            var seen = Set<String>()
            f.playlists = (f.playlists + playlists).filter { seen.insert($0).inserted }
        } else {
            f.playlists.removeAll { moving.contains($0) }
        }
        return f
    }
}

// ----- Drawn covers -----

/// A drawn cover: two colours and a symbol, for the lists the app makes.
struct CoverArt: Equatable {
    let from: Color
    let to: Color
    let symbol: String

    static let liked = CoverArt(from: Color(hex: 0x4A2BD8), to: Color(hex: 0x9AC7C2), symbol: "heart.fill")
    static let history = CoverArt(from: Color(hex: 0x1E3A8A), to: Color(hex: 0x60A5FA), symbol: "clock.arrow.circlepath")
    static let orphans = CoverArt(from: Color(hex: 0x9D174D), to: Color(hex: 0xF9A8D4), symbol: "heart.slash.fill")
    static let later = CoverArt(from: Color(hex: 0xC2410C), to: Color(hex: 0xFDBA74), symbol: "bookmark.fill")
    static let releases = CoverArt(from: Color(hex: 0xB45309), to: Color(hex: 0xFCD34D), symbol: "sparkles")
    static let folder = CoverArt(from: Color(hex: 0x374151), to: Color(hex: 0x9CA3AF), symbol: "folder.fill")

    /// Two colours picked from `seed`, so one album always gets the same.
    static func seeded(_ seed: String) -> CoverArt {
        let hue = Double(stableHash(seed.trimmingCharacters(in: .whitespaces).lowercased()) % 360) / 360
        let next = (hue + 40.0 / 360).truncatingRemainder(dividingBy: 1)
        return CoverArt(from: Color(hue: hue, saturation: 0.55, brightness: 0.45),
                        to: Color(hue: next, saturation: 0.45, brightness: 0.75), symbol: "music.note")
    }
}

/// A hash that is the same on every launch (Swift's own is not).
func stableHash(_ text: String) -> UInt32 {
    var h: UInt32 = 0
    for u in text.unicodeScalars { h = h &* 31 &+ u.value }
    return h
}

extension MusicList {
    /// The drawn cover of Liked Songs and the lists made on the phone; nil for the rest.
    var coverArt: CoverArt? {
        switch kind {
        case .liked: return .liked
        case .history: return .history
        case .folder: return .folder
        case .special:
            switch spotifyId {
            case "orphans": return .orphans
            case "later": return .later
            case "releases": return .releases
            default: return nil
            }
        default: return nil
        }
    }
}

/// Whether a URI is a podcast episode, a show, or an audiobook.
func isTalk(_ uri: String) -> Bool {
    uri.hasPrefix("spotify:episode:") || uri.hasPrefix("spotify:show:") ||
        uri.hasPrefix("spotify:audiobook:") || uri.hasPrefix("spotify:chapter:")
}

// ----- Messages with Undo, and songs on their way to playlists -----

/// A message shown for a moment with an Undo button that reverses what was just done.
struct UndoNotice: Identifiable {
    let id = UUID()
    let text: String
    let undo: @MainActor () async throws -> Void
}

/// Songs to add to playlists, while the sheet to choose them is open.
struct SongsToAdd: Identifiable {
    let id = UUID()
    let songs: [Song]
}

// ----- Covers and exports -----

/// Spotify takes a playlist cover of at most 256 KB of base64: about 190 KB of JPEG.
private let maxCoverBytes = 190_000
private let coverSide: CGFloat = 640

/// The picture in `data` as a square JPEG cover for Spotify: cropped to its
/// centre, at most 640 pixels a side, and compressed until it fits.
func playlistCoverJpeg(_ data: Data) -> Data? {
    guard let image = UIImage(data: data), image.size.width > 0, image.size.height > 0 else { return nil }
    let side = min(image.size.width, image.size.height)
    let target = min(side, coverSide)
    let scale = target / side
    let drawn = CGSize(width: image.size.width * scale, height: image.size.height * scale)
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    format.opaque = true
    let square = UIGraphicsImageRenderer(size: CGSize(width: target, height: target), format: format).image { _ in
        image.draw(in: CGRect(x: (target - drawn.width) / 2, y: (target - drawn.height) / 2, width: drawn.width, height: drawn.height))
    }
    var quality: CGFloat = 0.9
    while true {
        guard let jpeg = square.jpegData(compressionQuality: quality) else { return nil }
        if jpeg.count <= maxCoverBytes { return jpeg }
        if quality <= 0.3 { return nil }
        quality -= 0.1
    }
}

/// Writes `text` to a file named after `name` in the temporary folder, for sharing.
private func writeExportFile(_ name: String, ext: String, text: String) throws -> URL {
    let safe = name.components(separatedBy: CharacterSet(charactersIn: "/\\:?%*|\"<>")).joined(separator: " ")
        .trimmingCharacters(in: .whitespaces)
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent("export", isDirectory: true)
    try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    let url = dir.appendingPathComponent("\(safe.isEmpty ? "songs" : safe).\(ext)")
    try Data(text.utf8).write(to: url, options: .atomic)
    return url
}

/// A list's songs as an M3U playlist, written only when shared.
struct M3USongsFile: Transferable {
    let name: String
    let songs: [Song]

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: .m3uPlaylist) { file in
            SentTransferredFile(try writeExportFile(file.name, ext: "m3u", text: m3u(file.songs.sorted { $0.order < $1.order })))
        }
    }
}

// ----- Web API calls for editing playlists -----

private func jsonText(_ object: Any) -> String {
    (try? JSONSerialization.data(withJSONObject: object)).map { String(decoding: $0, as: UTF8.self) } ?? "{}"
}

extension Spotify {
    /// `base64` is a JPEG of at most 256 KB, base64-encoded, as Spotify asks.
    static func uploadCover(_ id: String, base64: String) async throws {
        try await send("PUT", "/playlists/\(id)/images", body: base64)
    }

    /// Adds `uris` to the playlist at `position`.
    static func insertSongs(_ id: String, _ uris: [String], at position: Int) async throws {
        for start in stride(from: 0, to: uris.count, by: 100) {
            let chunk = Array(uris[start..<min(start + 100, uris.count)])
            try await send("POST", "/playlists/\(id)/items", body: jsonText(["uris": chunk, "position": position + start]))
        }
    }

    /// Puts `uris` in the playlist in this order, in place of what it held.
    static func replaceSongs(_ id: String, _ uris: [String]) async throws {
        try await send("PUT", "/playlists/\(id)/items", body: jsonText(["uris": Array(uris.prefix(100))]))
        if uris.count > 100 { try await addSongs(id, Array(uris.dropFirst(100))) }
    }
}

// ----- What the library and playlist screens do -----

extension AppModel {
    // ----- Undo -----

    /// Shows `text` with an Undo button for a few seconds.
    func showUndo(_ text: String, undo: @escaping @MainActor () async throws -> Void) {
        let shown = UndoNotice(text: text, undo: undo)
        notice = nil
        undoNotice = shown
        Task {
            try? await Task.sleep(nanoseconds: 6_000_000_000)
            if undoNotice?.id == shown.id { undoNotice = nil }
        }
    }

    /// Runs the Undo shown, once.
    func runUndo() {
        guard let shown = undoNotice else { return }
        undoNotice = nil
        Task {
            do { try await shown.undo() } catch { failed(error) }
        }
    }

    // ----- Lists made on the phone -----

    var orphans: MusicList {
        MusicList(spotifyId: "orphans", uri: "spotifast:orphans", name: String(localized: "Liked, in no playlist"),
                  subtitle: String(localized: "Liked songs you have not put in a playlist"), imageUrl: nil, kind: .special)
    }

    var listenLaterList: MusicList {
        MusicList(spotifyId: "later", uri: "spotifast:later", name: String(localized: "Listen later"),
                  subtitle: String(localized: "Songs saved on this phone to hear later"), imageUrl: nil, kind: .special)
    }

    /// The lists the library shows when "Special playlists" is on.
    var specialLists: [MusicList] { [history, orphans, listenLaterList] }

    /// Reads a list made on the phone.
    func loadSpecial(_ c: MusicList) {
        switch c.spotifyId {
        case "later": songs[c.uri] = listenLaterSongs()
        case "orphans": loadOrphans(c)
        default: if songs[c.uri] == nil { songs[c.uri] = [] }
        }
    }

    private func listenLaterSongs() -> [Song] {
        listenLater.enumerated().map { i, song in
            var s = song
            s.order = i
            return s
        }
    }

    func isListenLater(_ song: Song) -> Bool { listenLater.contains { $0.uri == song.uri } }

    /// Saves `song` on this phone to hear later, or takes it out.
    func toggleListenLater(_ song: Song) {
        if isListenLater(song) {
            listenLater.removeAll { $0.uri == song.uri }
            showNotice(String(localized: "Removed from Listen later."))
        } else {
            listenLater.insert(song, at: 0)
            showNotice(String(localized: "Saved to Listen later."))
        }
        if songs[listenLaterList.uri] != nil { songs[listenLaterList.uri] = listenLaterSongs() }
    }

    /// Liked songs found in none of the playlists the account may edit.
    private func loadOrphans(_ c: MusicList) {
        songs[c.uri] = []
        let lists = editablePlaylists.filter { $0.kind == .playlist }
        songsLoading[c.uri] = (0, lists.count)
        Task {
            do {
                let likedSongs: [Song]
                if let read = songs[liked.uri] {
                    likedSongs = read
                } else {
                    likedSongs = try await Spotify.allSongs(liked)
                }
                var inPlaylists = Set<String>()
                for (i, playlist) in lists.enumerated() {
                    try Task.checkCancellation()
                    songsLoading[c.uri] = (i, lists.count)
                    let read: [Song]
                    if let known = songs[playlist.uri] {
                        read = known
                    } else {
                        read = (try? await Spotify.allSongs(playlist)) ?? []
                    }
                    for song in read { inPlaylists.insert(song.uri) }
                }
                songs[c.uri] = likedSongs.filter { !inPlaylists.contains($0.uri) }
            } catch {
                failed(error)
            }
            songsLoading[c.uri] = nil
        }
    }

    // ----- Folders -----

    func folder(of c: MusicList) -> Folder? {
        guard c.kind == .folder else { return nil }
        return folders.first { $0.id == c.spotifyId }
    }

    /// The folder rows the library shows, before the rest.
    var folderRows: [MusicList] {
        guard libraryShow == .all || libraryShow == .playlists else { return [] }
        let text = libraryText.trimmingCharacters(in: .whitespaces).lowercased()
        return folders.map(\.asList).filter { text.isEmpty || $0.name.lowercased().contains(text) }
    }

    func folderPlaylists(_ folder: Folder) -> [MusicList] {
        folder.playlists.compactMap { uri in playlists.first { $0.uri == uri } }
    }

    /// The folders among `items` as their playlists, for shuffling together.
    func expandFolders(_ items: [MusicList]) -> [MusicList] {
        items.flatMap { c -> [MusicList] in
            guard let folder = folder(of: c) else { return [c] }
            return folderPlaylists(folder)
        }
    }

    /// Makes a folder named `name` holding `playlists`.
    func createFolder(_ name: String, playlists: [String]) {
        let id = String(UUID().uuidString.prefix(8)).lowercased()
        let made = Folder(id: id, name: name.trimmingCharacters(in: .whitespaces), playlists: [])
        folders = moveIntoFolder(folders + [made], id: id, playlists: playlists)
    }

    func moveToFolder(_ folder: Folder, playlists: [String]) {
        folders = moveIntoFolder(folders, id: folder.id, playlists: playlists)
    }

    func removeFromFolder(_ folder: Folder, playlist: String) {
        folders = folders.map { f in
            var changed = f
            if f.id == folder.id { changed.playlists.removeAll { $0 == playlist } }
            return changed
        }
    }

    func renameFolder(_ folder: Folder, name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else { return }
        folders = folders.map { f in
            var changed = f
            if f.id == folder.id { changed.name = trimmed }
            return changed
        }
    }

    func deleteFolder(_ folder: Folder) {
        folders.removeAll { $0.id == folder.id }
        if stack.last?.uri == folder.uri { stack.removeLast() }
    }

    // ----- The library -----

    /// The latest version of `c` in the library, after an edit.
    func latest(_ c: MusicList) -> MusicList {
        switch c.kind {
        case .playlist: return playlists.first { $0.uri == c.uri } ?? c
        case .album: return albums.first { $0.uri == c.uri } ?? c
        case .show: return shows.first { $0.uri == c.uri } ?? c
        default: return c
        }
    }

    func inLibrary(_ c: MusicList) -> Bool {
        switch c.kind {
        case .playlist: return playlists.contains { $0.uri == c.uri }
        case .album: return albums.contains { $0.uri == c.uri }
        case .show: return shows.contains { $0.uri == c.uri }
        default: return false
        }
    }

    /// Puts `changed` wherever the playlist with its URI is listed.
    func replaceList(_ changed: MusicList) {
        if let i = playlists.firstIndex(where: { $0.uri == changed.uri }) { playlists[i] = changed }
    }

    private func adjustTotal(_ c: MusicList, by change: Int) {
        if let i = playlists.firstIndex(where: { $0.uri == c.uri }) {
            playlists[i].total = max(0, playlists[i].total + change)
        }
    }

    /// Drops a list's songs, so they are read afresh; read again now when it is open.
    func forget(_ c: MusicList) {
        if stack.contains(where: { $0.uri == c.uri }) {
            refresh(c)
        } else {
            songs[c.uri] = nil
        }
    }

    /// Removes playlists, albums and podcasts from the library: deleting a
    /// playlist the account made is unfollowing it, which Undo reverses.
    func removeFromLibrary(_ items: [MusicList]) {
        let chosen = items.filter { $0.kind == .playlist || $0.kind == .album || $0.kind == .show }
        guard !chosen.isEmpty else { return }
        let uris = Set(chosen.map(\.uri))
        let oldPlaylists = playlists, oldAlbums = albums, oldShows = shows
        playlists.removeAll { uris.contains($0.uri) }
        albums.removeAll { uris.contains($0.uri) }
        shows.removeAll { uris.contains($0.uri) }
        while let last = stack.last, uris.contains(last.uri) { stack.removeLast() }
        let count = chosen.count
        Task {
            do {
                try await Spotify.saveToLibrary(Array(uris), save: false)
                Core.forget(["/me/playlists", "/me/albums", "/me/shows"])
                let text = count == 1 ? String(localized: "Removed 1 item from your library")
                    : String(localized: "Removed \(count) items from your library")
                showUndo(text) { [weak self] in
                    try await Spotify.saveToLibrary(Array(uris), save: true)
                    Core.forget(["/me/playlists", "/me/albums", "/me/shows"])
                    guard let self else { return }
                    self.playlists = oldPlaylists
                    self.albums = oldAlbums
                    self.shows = oldShows
                }
            } catch {
                playlists = oldPlaylists
                albums = oldAlbums
                shows = oldShows
                failed(error)
            }
        }
    }

    /// Renames a playlist, changes its description or makes it public or
    /// private, shown at once; and gives it `cover` when one was picked.
    func savePlaylist(_ c: MusicList, name: String, description: String, isPublic: Bool, cover: Data?) {
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        let newName = trimmed.isEmpty ? c.name : trimmed
        let newDescription = description.trimmingCharacters(in: .whitespacesAndNewlines)
        var changed = c
        changed.name = newName
        changed.description = newDescription
        changed.isPublic = isPublic
        if newName != c.name || newDescription != c.description || isPublic != (c.isPublic == true) {
            replaceList(changed)
            Task {
                do {
                    try await Spotify.updatePlaylist(c.spotifyId,
                                                     name: newName != c.name ? newName : nil,
                                                     description: newDescription != c.description ? newDescription : nil,
                                                     isPublic: isPublic != (c.isPublic == true) ? isPublic : nil)
                    Core.forget(["/me/playlists", "/playlists/\(c.spotifyId)"])
                    showNotice(String(localized: "Playlist saved."))
                } catch {
                    replaceList(c)
                    failed(error)
                }
            }
        }
        if let cover { setCover(changed, jpeg: cover) }
    }

    /// Gives a playlist the cover `jpeg`, shown at once from the phone.
    func setCover(_ c: MusicList, jpeg: Data) {
        let before = latest(c)
        let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("covers", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let file = dir.appendingPathComponent("\(c.spotifyId)-\(Int(Date().timeIntervalSince1970)).jpg")
        if (try? jpeg.write(to: file, options: .atomic)) != nil {
            var shown = before
            shown.imageUrl = file.absoluteString
            replaceList(shown)
        }
        let id = c.spotifyId
        Task {
            do {
                try await Spotify.uploadCover(id, base64: jpeg.base64EncodedString())
                Core.forget(["/me/playlists", "/playlists/\(id)"])
            } catch {
                replaceList(before)
                failed(error)
            }
        }
    }

    // ----- Adding and removing songs -----

    /// Opens the sheet that adds `songs` to playlists.
    func pickPlaylists(for songs: [Song]) {
        guard !songs.isEmpty else { return }
        adding = SongsToAdd(songs: songs)
    }

    /// Adds `chosen` to each of `targets`, leaving out songs a target already
    /// holds, as Spotify's own apps do. Reports where they went, with Undo.
    func addToPlaylists(_ targets: [MusicList], songs chosen: [Song]) {
        var seen = Set<String>()
        let wanted = chosen.map(\.uri).filter { $0.hasPrefix("spotify:") && !$0.hasPrefix("spotify:local:") && seen.insert($0).inserted }
        guard !wanted.isEmpty, !targets.isEmpty else { return }
        Task {
            do {
                var added: [(MusicList, [String])] = []
                for target in targets {
                    let present: Set<String>
                    if let known = songs[target.uri] {
                        present = Set(known.map(\.uri))
                    } else if target.total > 0 || target.kind == .liked {
                        present = Set(try await Spotify.allSongs(target).map(\.uri))
                    } else {
                        present = []
                    }
                    let fresh = wanted.filter { !present.contains($0) }
                    if fresh.isEmpty { continue }
                    if target.kind == .liked {
                        try await Spotify.saveToLibrary(fresh, save: true)
                    } else {
                        try await Spotify.addSongs(target.spotifyId, fresh)
                    }
                    added.append((target, fresh))
                    adjustTotal(target, by: fresh.count)
                    forget(target)
                }
                let done = added
                if done.isEmpty {
                    showNotice(String(localized: "Those songs are already there."))
                    return
                }
                let count = done.count
                let text = count == 1 ? String(localized: "Added to 1 playlist") : String(localized: "Added to \(count) playlists")
                showUndo(text) { [weak self] in
                    for (target, uris) in done {
                        if target.kind == .liked {
                            try await Spotify.saveToLibrary(uris, save: false)
                        } else {
                            try await Spotify.removeSongs(target.spotifyId, uris)
                        }
                        self?.adjustTotal(target, by: -uris.count)
                        self?.forget(target)
                    }
                }
            } catch {
                failed(error)
            }
        }
    }

    /// Whether songs can be taken out of `c` from this phone.
    func canRemoveSongs(from c: MusicList) -> Bool {
        c.uri == listenLaterList.uri || c.editableBy(userId)
    }

    /// Removes `chosen` from `c`, gone from the list at once. Undo puts each back where it was.
    func removeSongs(_ c: MusicList, _ chosen: [Song]) {
        guard !chosen.isEmpty else { return }
        let uris = Set(chosen.map(\.uri))
        if c.uri == listenLaterList.uri {
            listenLater.removeAll { uris.contains($0.uri) }
            songs[c.uri] = listenLaterSongs()
            return
        }
        guard c.editableBy(userId) else { return }
        let before = songs[c.uri] ?? []
        // Spotify removes a song by URI, every copy of it at once.
        let gone = before.filter { uris.contains($0.uri) }
        songs[c.uri] = before.filter { !uris.contains($0.uri) }
        adjustTotal(c, by: -gone.count)
        Task {
            do {
                if c.kind == .liked {
                    try await Spotify.saveToLibrary(Array(uris), save: false)
                } else {
                    try await Spotify.removeSongs(c.spotifyId, Array(uris))
                }
                let text = gone.count == 1 ? String(localized: "Removed 1 song") : String(localized: "Removed \(gone.count) songs")
                showUndo(text) { [weak self] in
                    try await AppModel.restore(c, gone)
                    guard let self else { return }
                    self.songs[c.uri] = before
                    self.adjustTotal(c, by: gone.count)
                }
            } catch {
                songs[c.uri] = before
                adjustTotal(c, by: gone.count)
                failed(error)
            }
        }
    }

    /// Puts `gone` back at the places they had, first to last.
    private static func restore(_ c: MusicList, _ gone: [Song]) async throws {
        if c.kind == .liked {
            try await Spotify.saveToLibrary(gone.sorted { $0.order > $1.order }.map(\.uri), save: true)
            return
        }
        var run: [Song] = []
        for song in gone.sorted(by: { $0.order < $1.order }) {
            if let last = run.last, song.order != last.order + 1 {
                try await Spotify.insertSongs(c.spotifyId, run.map(\.uri), at: run[0].order)
                run = []
            }
            run.append(song)
        }
        if !run.isEmpty { try await Spotify.insertSongs(c.spotifyId, run.map(\.uri), at: run[0].order) }
    }

    // ----- Playlist tools -----

    /// Makes `shown`'s order the playlist's own. Spotify keeps no date added
    /// for songs written this way, so the screen warns first; Undo puts back
    /// the old order.
    func saveOrder(_ c: MusicList, _ shown: [Song]) {
        guard let before = songs[c.uri]?.sorted(by: { $0.order < $1.order }), shown.count == before.count else { return }
        songs[c.uri] = shown.enumerated().map { i, song in
            var s = song
            s.order = i
            return s
        }
        songSort = .standard
        let id = c.spotifyId
        Task {
            do {
                try await Spotify.replaceSongs(id, shown.map(\.uri))
                showUndo(String(localized: "Order saved")) { [weak self] in
                    try await Spotify.replaceSongs(id, before.map(\.uri))
                    self?.songs[c.uri] = before
                }
            } catch {
                songs[c.uri] = before
                failed(error)
            }
        }
    }

    /// Removes the second and later copies of each song listed more than once.
    func removeDuplicates(_ c: MusicList) {
        guard let before = songs[c.uri]?.sorted(by: { $0.order < $1.order }) else { return }
        var first: [String: Int] = [:]
        var repeated = Set<String>()
        for (i, song) in before.enumerated() {
            if first[song.uri] == nil { first[song.uri] = i } else { repeated.insert(song.uri) }
        }
        guard !repeated.isEmpty else {
            showNotice(String(localized: "No duplicates"))
            return
        }
        let kept = before.enumerated().filter { i, song in !repeated.contains(song.uri) || first[song.uri] == i }.map { $0.element }
        songs[c.uri] = kept.enumerated().map { i, song in
            var s = song
            s.order = i
            return s
        }
        let removed = before.count - kept.count
        adjustTotal(c, by: -removed)
        let id = c.spotifyId
        Task {
            do {
                // Spotify removes a song by URI, every copy. With every copy of
                // each gone, one goes back where the first was, from the top down.
                try await Spotify.removeSongs(id, Array(repeated))
                for (place, song) in kept.enumerated() where repeated.contains(song.uri) {
                    try await Spotify.insertSongs(id, [song.uri], at: place)
                }
                showNotice(removed == 1 ? String(localized: "Removed 1 duplicate") : String(localized: "Removed \(removed) duplicates"))
            } catch {
                songs[c.uri] = before
                adjustTotal(c, by: removed)
                failed(error)
            }
        }
    }

    /// Likes every song of `c`.
    func likeAll(_ c: MusicList) {
        Task {
            do {
                let list: [Song]
                if let read = songs[c.uri] {
                    list = read
                } else {
                    list = try await Spotify.allSongs(c)
                }
                var seen = Set<String>()
                let uris = list.map(\.uri).filter { $0.hasPrefix("spotify:track:") && seen.insert($0).inserted }
                guard !uris.isEmpty else { return }
                try await Spotify.saveToLibrary(uris, save: true)
                forget(liked)
                showNotice(uris.count == 1 ? String(localized: "Liked 1 song") : String(localized: "Liked \(uris.count) songs"))
            } catch {
                failed(error)
            }
        }
    }

    /// Opens and plays an album picked at random from the saved ones.
    func randomAlbum() {
        guard let album = albums.randomElement() else {
            showNotice(String(localized: "No saved albums yet."))
            return
        }
        open(album)
        play(album, nil)
    }

    /// Makes a playlist from an M3U or CSV file the listener picked.
    func importFile(_ url: URL) {
        let access = url.startAccessingSecurityScopedResource()
        defer { if access { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url) else {
            error = String(localized: "That file could not be read.")
            return
        }
        importPlaylist(String(decoding: data, as: UTF8.self), fileName: url.lastPathComponent)
    }

    // ----- Private listening -----

    /// Remembers when private listening started, or the stretch it lasted.
    func notePrivateListening(_ on: Bool) {
        let saved = UserDefaults.standard
        let now = Double(nowMs())
        if on {
            saved.set(now, forKey: "private_since")
        } else {
            let since = saved.double(forKey: "private_since")
            if since > 0 {
                // Spotify may report a play from then a while later; it stays out.
                var ranges = (saved.array(forKey: "private_ranges") as? [[Double]]) ?? []
                ranges.append([since, now])
                saved.set(Array(ranges.suffix(50)), forKey: "private_ranges")
            }
            saved.set(0.0, forKey: "private_since")
        }
    }

    /// Whether a play at `at` (Unix milliseconds) was heard in private.
    func isPrivatePlay(_ at: Int64) -> Bool {
        let saved = UserDefaults.standard
        let time = Double(at)
        let since = saved.double(forKey: "private_since")
        if since > 0 && time >= since { return true }
        let ranges = (saved.array(forKey: "private_ranges") as? [[Double]]) ?? []
        return ranges.contains { $0.count == 2 && time >= $0[0] && time <= $0[1] }
    }
}
