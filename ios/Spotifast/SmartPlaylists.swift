import SwiftUI
import UIKit
import UniformTypeIdentifiers

// ----- Smart playlists -----

/// How a smart playlist orders the songs it picks, before keeping the first `limit`.
enum SmartOrder: String, Codable, CaseIterable, Identifiable {
    case newest, mostPlayed, random

    var id: String { rawValue }

    var label: String {
        switch self {
        case .newest: String(localized: "Recently added")
        case .mostPlayed: String(localized: "Most played")
        case .random: String(localized: "Shuffle")
        }
    }
}

/// The rules of a smart playlist: which Liked Songs it picks, and the
/// Spotify playlist it writes them to, once made.
struct SmartRules: Codable, Identifiable, Equatable {
    var id = UUID().uuidString
    var name: String
    var artist = ""
    var fromYear: Int?
    var toYear: Int?
    var neverHeard = false
    var minPlays = 0
    var minStars = 0
    var tag = ""
    var order = SmartOrder.newest
    var limit = 100
    /// The Spotify playlist it writes, once made.
    var playlistId: String?
    /// When it was last written, in seconds since 1970; 0 for never.
    var updatedAt: Double = 0

    enum CodingKeys: String, CodingKey {
        case id, name, artist, fromYear, toYear, neverHeard, minPlays, minStars, tag, order, limit, playlistId, updatedAt
    }

    static func listFrom(_ data: Data?) -> [SmartRules] {
        guard let data else { return [] }
        return (try? JSONDecoder().decode([SmartRules].self, from: data)) ?? []
    }

    static func store(_ list: [SmartRules]) -> Data? { try? JSONEncoder().encode(list) }
}

extension SmartRules {
    /// Reads rules saved by any version, filling in what an older one left out.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        artist = try c.decodeIfPresent(String.self, forKey: .artist) ?? ""
        fromYear = try c.decodeIfPresent(Int.self, forKey: .fromYear)
        toYear = try c.decodeIfPresent(Int.self, forKey: .toYear)
        neverHeard = try c.decodeIfPresent(Bool.self, forKey: .neverHeard) ?? false
        minPlays = try c.decodeIfPresent(Int.self, forKey: .minPlays) ?? 0
        minStars = try c.decodeIfPresent(Int.self, forKey: .minStars) ?? 0
        tag = try c.decodeIfPresent(String.self, forKey: .tag) ?? ""
        order = (try? c.decodeIfPresent(SmartOrder.self, forKey: .order)) ?? .newest
        let asked = try c.decodeIfPresent(Int.self, forKey: .limit) ?? 100
        limit = min(max(asked, 1), 10_000)
        playlistId = try c.decodeIfPresent(String.self, forKey: .playlistId)
        updatedAt = try c.decodeIfPresent(Double.self, forKey: .updatedAt) ?? 0
    }
}

/// The songs of `liked` that `rules` choose, in the rules' order.
func applyRules(_ rules: SmartRules, _ liked: [Song], plays: [String: Int], ratings: [String: Int],
                tags: [String: [String]]) -> [Song] {
    let artist = rules.artist.trimmingCharacters(in: .whitespaces)
    let tag = rules.tag.trimmingCharacters(in: .whitespaces)
    let picked = liked.filter { song in
        let year = song.releaseDate.flatMap { Int($0.prefix(4)) }
        let count = plays[song.uri] ?? 0
        if !artist.isEmpty && song.artists.range(of: artist, options: .caseInsensitive) == nil { return false }
        if let from = rules.fromYear, (year ?? Int.min) < from { return false }
        if let to = rules.toYear, (year ?? Int.max) > to { return false }
        if rules.neverHeard && count > 0 { return false }
        if count < rules.minPlays { return false }
        if (ratings[song.uri] ?? 0) < rules.minStars { return false }
        if !tag.isEmpty && !(tags[song.uri] ?? []).contains(where: { $0.caseInsensitiveCompare(tag) == .orderedSame }) { return false }
        return true
    }
    let ordered: [Song]
    switch rules.order {
    case .newest: ordered = picked.sorted { ($0.addedAt ?? "") > ($1.addedAt ?? "") }
    case .mostPlayed: ordered = picked.sorted { (plays[$0.uri] ?? 0) > (plays[$1.uri] ?? 0) }
    case .random: ordered = picked.shuffled()
    }
    var seen = Set<String>()
    return Array(ordered.filter { seen.insert($0.uri).inserted }.prefix(rules.limit))
}

private func smartUrisBody(_ uris: [String]) -> String {
    let data = (try? JSONSerialization.data(withJSONObject: ["uris": uris])) ?? Data("{\"uris\":[]}".utf8)
    return String(decoding: data, as: UTF8.self)
}

extension Spotify {
    /// Replaces a playlist's songs: the first 100 at once, the rest added after.
    static func writeSmartItems(_ id: String, _ uris: [String]) async throws {
        let chunks = stride(from: 0, to: uris.count, by: 100).map { Array(uris[$0..<min($0 + 100, uris.count)]) }
        try await send("PUT", "/playlists/\(id)/items", body: smartUrisBody(chunks.first ?? []))
        for chunk in chunks.dropFirst() {
            try await send("POST", "/playlists/\(id)/items", body: smartUrisBody(chunk))
        }
    }
}

/// What the smart playlists, pending imports and exports are doing now.
@MainActor
enum SmartState {
    static var writing = false
    static var makingPending = false
}

extension AppModel {
    /// Saves `rules` (replacing the ones with its ID, if any) and writes its playlist to Spotify.
    func saveSmart(_ rules: SmartRules) {
        var kept = rules
        kept.name = rules.name.trimmingCharacters(in: .whitespaces)
        if let i = smartRules.firstIndex(where: { $0.id == rules.id }) {
            kept.playlistId = smartRules[i].playlistId
            kept.updatedAt = smartRules[i].updatedAt
            smartRules[i] = kept
        } else {
            smartRules.append(kept)
        }
        let id = kept.id
        Task {
            if await writeSmart(id, quiet: false) { showNotice(String(localized: "Smart playlist written.")) }
        }
    }

    /// Forgets the rules; the playlist stays on Spotify as it is.
    func deleteSmart(_ rules: SmartRules) {
        smartRules.removeAll { $0.id == rules.id }
    }

    func updateSmart(_ rules: SmartRules) {
        let id = rules.id
        Task {
            if await writeSmart(id, quiet: false) { showNotice(String(localized: "Smart playlist written.")) }
        }
    }

    /// Writes every smart playlist again; with `onlyStale`, those not written
    /// for a day. A refusal stops it: the rest wait for the next launch.
    func refreshSmartPlaylists(onlyStale: Bool = false) {
        guard !SmartState.writing, !smartRules.isEmpty else { return }
        // Without the library the playlists already made cannot be told apart from deleted ones.
        if playlists.isEmpty && smartRules.contains(where: { $0.playlistId != nil }) { return }
        SmartState.writing = true
        Task {
            defer { SmartState.writing = false }
            let day: Double = 24 * 60 * 60
            var all = true
            for rules in smartRules where !onlyStale || Date().timeIntervalSince1970 - rules.updatedAt > day {
                if !(await writeSmart(rules.id, quiet: onlyStale)) {
                    all = false
                    break
                }
            }
            if !onlyStale && all { showNotice(String(localized: "Smart playlists updated.")) }
        }
    }

    /// Picks the songs and writes them to the rules' playlist, making it
    /// first when there is none. False when it could not be written; a
    /// refusal from Spotify is told only when not `quiet`.
    @discardableResult
    func writeSmart(_ id: String, quiet: Bool) async -> Bool {
        guard let rules = smartRules.first(where: { $0.id == id }) else { return false }
        do {
            let likedList = liked
            let all: [Song]
            if let read = songs[likedList.uri], songsLoading[likedList.uri] == nil {
                all = read
            } else {
                all = try await Spotify.allSongs(likedList)
            }
            var counts: [String: Int] = [:]
            for play in playLog.plays { counts[play.uri, default: 0] += 1 }
            let chosen = applyRules(rules, all, plays: counts, ratings: ratings, tags: tags).map(\.uri)
            var target = rules.playlistId.flatMap { pid in playlists.contains { $0.spotifyId == pid } ? pid : nil }
            if target == nil {
                let made = try await makePlaylist(rules.name, description: String(localized: "Made by Spotifast's smart playlists"),
                                                  isPublic: false, uris: [])
                target = made.spotifyId
                // Kept at once, so a refused write does not make another playlist next time.
                if let i = smartRules.firstIndex(where: { $0.id == id }) { smartRules[i].playlistId = made.spotifyId }
            }
            guard let playlistId = target else { return false }
            try await Spotify.writeSmartItems(playlistId, chosen)
            if let i = smartRules.firstIndex(where: { $0.id == id }) {
                smartRules[i].playlistId = playlistId
                smartRules[i].updatedAt = Date().timeIntervalSince1970
            }
            if let i = playlists.firstIndex(where: { $0.spotifyId == playlistId }) {
                playlists[i].total = chosen.count
                playlists[i].snapshot = nil
                songs[playlists[i].uri] = nil
            }
            return true
        } catch {
            if !quiet || limitedUntil(error.localizedDescription) == nil { failed(error) }
            return false
        }
    }
}

/// The list of smart playlists, shown as a sheet.
struct SmartPlaylistsView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    @State private var editing: SmartRules?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Text("Each one is a playlist on Spotify that Spotifast fills by your rules from Liked Songs. Edit it here, not on Spotify: a refresh replaces its songs.")
                        .font(.footnote).foregroundStyle(p.muted)
                    if app.smartRules.isEmpty {
                        Text("No smart playlists yet").foregroundStyle(p.muted)
                    }
                    ForEach(app.smartRules) { rules in
                        HStack(spacing: 12) {
                            Image(systemName: "wand.and.stars").foregroundStyle(p.accent).frame(width: 32)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(rules.name).lineLimit(1)
                                Text(subtitle(rules)).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
                            }
                            Spacer()
                            Menu {
                                Button("Edit") { editing = rules }
                                Button("Update now") { app.updateSmart(rules) }
                                Button("Remove", role: .destructive) { app.deleteSmart(rules) }
                            } label: {
                                Image(systemName: "ellipsis").padding(10)
                            }
                        }
                        .contentShape(Rectangle())
                        .onTapGesture { open(rules) }
                    }
                }
                .listRowBackground(p.background)
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .background(p.background)
            .navigationTitle("Smart playlists")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Done") { dismiss() }
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { app.refreshSmartPlaylists() } label: { Image(systemName: "arrow.clockwise") }
                        .disabled(app.smartRules.isEmpty)
                    Button { editing = SmartRules(name: "") } label: { Image(systemName: "plus") }
                }
            }
            .sheet(item: $editing) { rules in
                SmartEditor(rules: rules, isNew: !app.smartRules.contains { $0.id == rules.id })
                    .environmentObject(app)
                    .environment(\.palette, p)
            }
        }
    }

    private func subtitle(_ rules: SmartRules) -> String {
        guard rules.playlistId != nil, rules.updatedAt > 0 else { return String(localized: "Not written yet") }
        let when = Date(timeIntervalSince1970: rules.updatedAt).formatted(date: .abbreviated, time: .shortened)
        return String(localized: "Updated \(when)")
    }

    private func open(_ rules: SmartRules) {
        guard let id = rules.playlistId, let playlist = app.playlists.first(where: { $0.spotifyId == id }) else {
            editing = rules
            return
        }
        dismiss()
        app.open(playlist)
    }
}

/// Makes or edits the rules of a smart playlist.
struct SmartEditor: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var rules: SmartRules
    @State private var fromYear: String
    @State private var toYear: String
    @State private var limit: String
    let isNew: Bool

    init(rules: SmartRules, isNew: Bool) {
        _rules = State(initialValue: rules)
        _fromYear = State(initialValue: rules.fromYear.map { String($0) } ?? "")
        _toYear = State(initialValue: rules.toYear.map { String($0) } ?? "")
        _limit = State(initialValue: String(rules.limit))
        self.isNew = isNew
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Name", text: $rules.name)
                } footer: {
                    Text("Picks from your Liked Songs and writes a private playlist on Spotify, refreshed once a day when the app opens.")
                }
                Section {
                    TextField("Artist", text: $rules.artist).autocorrectionDisabled()
                    TextField("From year", text: $fromYear).keyboardType(.numberPad)
                    TextField("To year", text: $toYear).keyboardType(.numberPad)
                    Toggle("Never heard", isOn: $rules.neverHeard)
                    Stepper(value: $rules.minPlays, in: 0...1_000) {
                        Text("At least \(rules.minPlays) plays")
                    }
                    Picker("At least these stars", selection: $rules.minStars) {
                        Text("Any").tag(0)
                        ForEach(1...5, id: \.self) { stars in
                            Text(String(repeating: "★", count: stars)).tag(stars)
                        }
                    }
                    TextField("Tag", text: $rules.tag).autocorrectionDisabled().textInputAutocapitalization(.never)
                }
                Section {
                    Picker("Order", selection: $rules.order) {
                        ForEach(SmartOrder.allCases) { Text($0.label).tag($0) }
                    }
                    HStack {
                        Text("At most this many songs")
                        Spacer()
                        TextField("100", text: $limit).keyboardType(.numberPad).multilineTextAlignment(.trailing).frame(width: 80)
                    }
                }
            }
            .navigationTitle(isNew ? String(localized: "New smart playlist") : String(localized: "Edit smart playlist"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { save() }
                        .disabled(rules.name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
    }

    private func save() {
        var saved = rules
        saved.fromYear = Int(fromYear.trimmingCharacters(in: .whitespaces))
        saved.toYear = Int(toYear.trimmingCharacters(in: .whitespaces))
        saved.limit = min(max(Int(limit.trimmingCharacters(in: .whitespaces)) ?? 100, 1), 10_000)
        app.saveSmart(saved)
        dismiss()
    }
}

// ----- Exports -----

/// A text file made to be saved where the listener picks.
struct ExportFile: FileDocument {
    static var readableContentTypes: [UTType] { [.json, .commaSeparatedText, .plainText] }

    var text: String
    /// The file's name, without its extension.
    var name: String
    var type: UTType

    init(text: String, name: String, type: UTType) {
        self.text = text
        self.name = name
        self.type = type
    }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
        text = String(decoding: data, as: UTF8.self)
        name = configuration.file.filename ?? ""
        type = .plainText
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(text.utf8))
    }
}

/// Shows the file exporter whenever the app has a file to save.
struct ExportPresenter: ViewModifier {
    @ObservedObject var app: AppModel

    func body(content: Content) -> some View {
        content.fileExporter(
            isPresented: Binding(get: { app.exportFile != nil }, set: { if !$0 { app.exportFile = nil } }),
            document: app.exportFile,
            contentType: app.exportFile?.type ?? .json,
            defaultFilename: app.exportFile?.name
        ) { result in
            if case .success = result { app.showNotice(String(localized: "Exported")) }
            app.exportFile = nil
        }
    }
}

/// A CSV field, quoted when it holds a comma, a quote or a line break.
private func csvQuoted(_ text: String) -> String {
    text.contains(where: { $0 == "," || $0 == "\"" || $0 == "\n" || $0 == "\r" })
        ? "\"" + text.replacingOccurrences(of: "\"", with: "\"\"") + "\""
        : text
}

private func orNull(_ value: Any?) -> Any { value ?? NSNull() }

/// A name that works as a file name.
private func exportFileName(_ name: String) -> String {
    let cleaned = name.components(separatedBy: CharacterSet(charactersIn: "/\\:?%*|\"<>")).joined(separator: " ")
        .trimmingCharacters(in: .whitespaces)
    return cleaned.isEmpty ? "Spotifast" : String(cleaned.prefix(80))
}

extension AppModel {
    /// Every playlist in the library, with its songs, as JSON to save.
    func exportLibrary() {
        let all = playlists
        runBusy(String(localized: "Exporting…")) { [weak self] in
            guard let self else { return }
            var out: [[String: Any]] = []
            for (i, playlist) in all.enumerated() {
                try Task.checkCancellation()
                self.busy = String(localized: "Exporting \(i + 1) of \(all.count)…")
                var list = self.songs[playlist.uri]
                if list == nil { list = try? await Spotify.allSongs(playlist) }
                let rows: [[String: Any]] = (list ?? []).sorted { $0.order < $1.order }.map { song in
                    ["uri": song.uri, "name": song.name, "artists": song.artists, "album": song.album,
                     "duration_ms": song.durationMs, "added_at": orNull(song.addedAt)]
                }
                out.append([
                    "name": playlist.name, "uri": playlist.uri, "owner": orNull(playlist.ownerId),
                    "description": playlist.description, "public": orNull(playlist.isPublic), "songs": rows,
                ])
            }
            try Task.checkCancellation()
            let o: [String: Any] = ["exported_at": ISO8601DateFormatter().string(from: Date()), "playlists": out]
            let data = try JSONSerialization.data(withJSONObject: o, options: [.prettyPrinted, .sortedKeys])
            self.exportFile = ExportFile(text: String(decoding: data, as: UTF8.self), name: "Spotifast library", type: .json)
        }
    }

    /// A list's songs as CSV to save: one row each, in Spotify's order.
    func exportCSV(_ collection: MusicList) {
        guard let list = songs[collection.uri]?.sorted(by: { $0.order < $1.order }) else { return }
        var lines = ["title,artists,album,duration_ms,added_at,uri"]
        for song in list {
            lines.append([song.name, song.artists, song.album, String(song.durationMs), song.addedAt ?? "", song.uri]
                .map(csvQuoted).joined(separator: ","))
        }
        exportFile = ExportFile(text: lines.joined(separator: "\n") + "\n", name: exportFileName(collection.name), type: .commaSeparatedText)
    }
}

// ----- Imports waiting for Spotify -----

/// An imported playlist Spotify would not let the app make yet: its songs were found.
struct PendingImport: Codable, Equatable {
    let name: String
    let uris: [String]
    /// How many songs the file had.
    let read: Int
}

extension AppModel {
    var pendingImports: [PendingImport] {
        get {
            guard let data = UserDefaults.standard.data(forKey: "pending_imports") else { return [] }
            return (try? JSONDecoder().decode([PendingImport].self, from: data)) ?? []
        }
        set { UserDefaults.standard.set(try? JSONEncoder().encode(newValue), forKey: "pending_imports") }
    }

    /// Keeps an import's songs to make its playlist when Spotify allows, at `until` (a Unix time).
    func waitToImport(_ pending: PendingImport, until: Int) {
        pendingImports = pendingImports + [pending]
        let date = Date(timeIntervalSince1970: TimeInterval(until))
        let time = date.formatted(date: date.timeIntervalSinceNow > 12 * 60 * 60 ? .abbreviated : .omitted, time: .shortened)
        let name = pending.name
        showNotice(String(localized: "Found the songs for “\(name)”. Spotify won't let apps make playlists until \(time): it will be made then, on its own."))
        makePendingImports(after: until)
    }

    /// Makes the imported playlists that are waiting, once Spotify allows
    /// it: at `after` (a Unix time) when known, otherwise now.
    func makePendingImports(after: Int? = nil) {
        guard !SmartState.makingPending, !pendingImports.isEmpty else { return }
        SmartState.makingPending = true
        Task {
            defer { SmartState.makingPending = false }
            let wait = Double(after ?? 0) - Date().timeIntervalSince1970
            if wait > 0 { try? await Task.sleep(nanoseconds: UInt64((wait + 5) * 1_000_000_000)) }
            for pending in pendingImports {
                do {
                    _ = try await makePlaylist(pending.name, description: "", isPublic: false, uris: pending.uris)
                    pendingImports = pendingImports.filter { $0 != pending }
                    showNotice(String(localized: "Imported \(pending.uris.count) of \(pending.read) songs."))
                } catch {
                    // Still refused: the next launch or library load tries again.
                    break
                }
            }
        }
    }
}
