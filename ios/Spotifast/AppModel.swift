import AVFoundation
import MediaPlayer
import SwiftUI
import UIKit

enum Tab { case home, library, search, stats }

@MainActor
final class AppModel: ObservableObject {
    @Published private(set) var status = Status()
    /// What a long operation is doing, shown with a spinner.
    @Published var busy: String?
    @Published var error: String?
    /// A sign-in page to show in Safari.
    @Published var loginURL: URL?

    @Published var tab = Tab.home
    @Published var stack: [MusicList] = []
    @Published var songs: [String: [Song]] = [:]
    @Published var songsLoading: [String: (Int, Int)] = [:]
    @Published var showNowPlaying = false

    @Published var playlists: [MusicList] = []
    @Published var albums: [MusicList] = []
    @Published var shows: [MusicList] = []
    /// The account's picture, for the profile button; nil when it has none.
    @Published var userImage: String?
    /// A short message that goes away on its own.
    @Published var notice: String?
    /// The work the busy screen waits on, for its Cancel.
    var busyTask: Task<Void, Never>?
    /// An artist's releases, by the artist's URI.
    @Published var releases: [String: [MusicList]] = [:]
    @Published var lyrics: (uri: String, lines: [LyricLine]?)?
    @Published var devices: [JSON]?
    @Published var queueSongs: [Song]?
    /// When the sleep timer pauses; `.distantFuture` for the end of the song.
    @Published var sleepAt: Date?
    var sleepTask: Task<Void, Never>?
    var sleepTrack: String?
    @Published private(set) var libraryLoading = false
    @Published private(set) var played: [String: String] = [:]

    @Published var query = ""
    @Published private(set) var results = SearchResults()
    @Published private(set) var searching = false
    private var searchTask: Task<Void, Never>?

    // Artists, profile, home and search extras (ArtistViews.swift, HomeView.swift, SearchExtras.swift).
    /// Whether each artist is followed, by URI, as far as this session has asked.
    @Published var following: [String: Bool] = [:]
    /// Followers and picture of each artist opened, by URI.
    @Published var artistInfo: [String: ArtistInfo] = [:]
    @Published var profile: Profile?
    /// The account's favourite artists lately, for the home page.
    @Published var homeArtists: [MusicList] = []
    /// Pictures chosen on this phone for artists: file names in `artistPhotoDirectory`, by artist URI.
    @Published var artistImages: [String: String] = UserDefaults.standard.dictionary(forKey: "artist_images") as? [String: String] ?? [:] {
        didSet { UserDefaults.standard.set(artistImages, forKey: "artist_images") }
    }
    /// Each artist's genres, by URI, as Spotify gave them; kept between launches.
    @Published var genres: [String: [String]] = UserDefaults.standard.dictionary(forKey: "artist_genres") as? [String: [String]] ?? [:] {
        didSet { UserDefaults.standard.set(genres, forKey: "artist_genres") }
    }
    /// The library's songs gathered for "Shuffle by genre", while its genre is picked.
    @Published var genrePool: [Song]?
    /// Search filters: years ("1990" or "1990-1999"), a genre, and other takes left out.
    @Published var searchYears = ""
    @Published var searchGenre = ""
    @Published var searchHideVersions = false

    @Published private(set) var player = PlayerState()
    private(set) var userId: String?

    @Published private(set) var statsPeriod = StatsPeriod.week
    @Published var statsKind = StatsKind.artists
    @Published private(set) var stats: [StatsPeriod: ListeningStats] = [:]
    @Published private(set) var statsLoading = false
    private var statsTask: Task<Void, Never>?
    let playLog: PlayLog

    // Remembered between launches.
    private let defaults = UserDefaults.standard
    @Published var librarySort: LibrarySort { didSet { defaults.set(librarySort.rawValue, forKey: "library_sort"); if librarySort == .played { loadPlayed() } } }
    @Published var libraryShow = LibraryShow.all
    @Published var libraryText = ""
    @Published var songSort: SongSort { didSet { defaults.set(songSort.rawValue, forKey: "song_sort") } }
    @Published var songFilter = SongFilter()
    @Published var appearance: Appearance { didSet { defaults.set(appearance.rawValue, forKey: "appearance"); coverURL = nil; followCover() } }
    @Published var accent: Accent { didSet { defaults.set(accent.rawValue, forKey: "accent") } }
    /// Explicit songs are never played or shown.
    @Published var skipExplicit: Bool { didSet { defaults.set(skipExplicit, forKey: "skip_explicit") } }
    /// Of a song Spotify lists twice, explicit and clean, only the explicit one.
    @Published var onlyExplicitEdition: Bool { didSet { defaults.set(onlyExplicitEdition, forKey: "only_explicit_edition") } }
    /// Songs and artists never played, by URI, with their names to list them.
    @Published var blocked: [String: String] { didSet { defaults.set(blocked, forKey: "blocked") } }
    /// The listener's stars for songs, 1 to 5, by URI.
    @Published var ratings: [String: Int] { didSet { defaults.set(ratings, forKey: "ratings") } }
    /// The listener's own tags for songs, by URI.
    @Published var tags: [String: [String]] = UserDefaults.standard.dictionary(forKey: "song_tags") as? [String: [String]] ?? [:] {
        didSet { defaults.set(tags, forKey: "song_tags") }
    }
    /// Songs set aside for a while ("tired of it"): until when, in seconds since 1970, by URI.
    @Published var snoozed: [String: Double] = UserDefaults.standard.dictionary(forKey: "snoozed") as? [String: Double] ?? [:] {
        didSet { defaults.set(snoozed, forKey: "snoozed") }
    }
    /// Whether songs are liked, by URI, as far as this session has asked.
    @Published var likedSongs: [String: Bool] = [:]
    /// Songs left before the sleep timer pauses, when it counts songs.
    @Published var sleepSongsLeft: Int?
    /// The list of songs Spotifast last handed the player, for "Play next".
    var handedList: [String]?
    /// The sheet a song's menu opened (stars and tags, credits and so on).
    @Published var songSheet: SongSheet?
    // Smart playlists, bells, custom themes and exports (SmartPlaylists.swift, Watcher.swift, CustomTheme.swift).
    /// Imported themes (THEMES.md), and the one in use when the appearance is Custom.
    @Published var customThemes: [CustomTheme] = CustomTheme.listFrom(UserDefaults.standard.string(forKey: "custom_themes")) {
        didSet { defaults.set(CustomTheme.store(customThemes), forKey: "custom_themes") }
    }
    @Published var customThemeName: String? = UserDefaults.standard.string(forKey: "custom_theme") {
        didSet { defaults.set(customThemeName, forKey: "custom_theme") }
    }
    /// The rules of each smart playlist, with the Spotify playlist each one writes.
    @Published var smartRules: [SmartRules] = SmartRules.listFrom(UserDefaults.standard.data(forKey: "smart_playlists")) {
        didSet { defaults.set(SmartRules.store(smartRules), forKey: "smart_playlists") }
    }
    /// Artists with their bell on, by URI, and playlists, by ID: what was seen of each.
    @Published var watchedArtists: [String: Watched] = Watched.mapFrom(UserDefaults.standard.data(forKey: "watch_artists")) {
        didSet { defaults.set(Watched.store(watchedArtists), forKey: "watch_artists") }
    }
    @Published var watchedPlaylists: [String: Watched] = Watched.mapFrom(UserDefaults.standard.data(forKey: "watch_playlists")) {
        didSet { defaults.set(Watched.store(watchedPlaylists), forKey: "watch_playlists") }
    }
    /// The newest releases of the artists followed or belled, newest first; nil until read.
    @Published var releasesFeed: [MusicList]?
    /// A file made to be saved, for the file exporter.
    @Published var exportFile: ExportFile?
    // Library and playlists (LibraryFeatures.swift, PlaylistViews.swift).
    /// Folders made on this phone to group playlists.
    @Published var folders: [Folder] { didSet { defaults.set(try? JSONEncoder().encode(folders), forKey: "folders") } }
    /// Songs saved on this phone to hear later, newest first.
    @Published var listenLater: [Song] { didSet { defaults.set(try? JSONEncoder().encode(listenLater), forKey: "listen_later") } }
    /// Shows the lists made on the phone (history and the like) in the library.
    @Published var showSpecial: Bool { didSet { defaults.set(showSpecial, forKey: "show_special") } }
    /// Hides podcasts and audiobooks: podcasts in the library, episodes in lists.
    @Published var hideTalk: Bool {
        didSet {
            defaults.set(hideTalk, forKey: "hide_talk")
            if hideTalk && libraryShow == .podcasts { libraryShow = .all }
        }
    }
    /// Private listening: nothing played goes to the history on this phone.
    @Published var privateListening: Bool { didSet { if privateListening != oldValue { notePrivateListening(privateListening) } } }
    /// Songs on their way to playlists, while the sheet to choose them is open.
    @Published var adding: SongsToAdd?
    /// A message with an Undo button.
    @Published var undoNotice: UndoNotice?
    @Published private(set) var cover: CoverColors?
    private var coverURL: String?

    private let deviceName = "Spotifast (\(UIDevice.current.name))"
    private var poll: Timer?
    private var artworkURL: String?
    private var artwork: MPMediaItemArtwork?

    init() {
        let saved = UserDefaults.standard
        librarySort = LibrarySort(rawValue: saved.string(forKey: "library_sort") ?? "") ?? .recent
        songSort = SongSort(rawValue: saved.string(forKey: "song_sort") ?? "") ?? .standard
        appearance = Appearance(rawValue: saved.string(forKey: "appearance") ?? "") ?? .system
        accent = Accent(rawValue: saved.string(forKey: "accent") ?? "") ?? .green
        skipExplicit = saved.bool(forKey: "skip_explicit")
        onlyExplicitEdition = saved.bool(forKey: "only_explicit_edition")
        blocked = saved.dictionary(forKey: "blocked") as? [String: String] ?? [:]
        ratings = saved.dictionary(forKey: "ratings") as? [String: Int] ?? [:]
        userImage = saved.string(forKey: "me_image")
        folders = saved.data(forKey: "folders").flatMap { try? JSONDecoder().decode([Folder].self, from: $0) } ?? []
        listenLater = saved.data(forKey: "listen_later").flatMap { try? JSONDecoder().decode([Song].self, from: $0) } ?? []
        showSpecial = saved.bool(forKey: "show_special")
        hideTalk = saved.bool(forKey: "hide_talk")
        privateListening = saved.double(forKey: "private_since") > 0

        let files = FileManager.default
        let data = files.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("spotifast")
        let cache = files.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("spotifast")
        try? files.createDirectory(at: data, withIntermediateDirectories: true)
        playLog = PlayLog(directory: data)
        SongStore.directory = cache.appendingPathComponent("songs")
        do {
            try Core.initialize(dataDir: data.path, cacheDir: cache.path)
        } catch {
            self.error = error.localizedDescription
        }
        setUpRemoteCommands()
        observeAudioSession()

        Task {
            await refreshStatus()
            if status.webSignedIn { loadLibrary() }
            if status.playbackSignedIn { await connectQuietly() }
        }
        poll = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            Task { @MainActor in await self?.pollPlayer() }
        }
    }

    var liked: MusicList {
        MusicList(spotifyId: "liked", uri: "spotify:user:\(userId ?? "me"):collection",
                   name: String(localized: "Liked Songs"), subtitle: String(localized: "Your saved songs"), imageUrl: nil, kind: .liked)
    }

    var library: [MusicList] {
        // Playlists in a folder show in the folder, unless looked for by name.
        let inFolders = libraryText.isEmpty ? Set(folders.flatMap(\.playlists)) : Set<String>()
        let items = playlists.filter { !inFolders.contains($0.uri) } + albums + (hideTalk ? [] : shows)
        return arrangeLibrary(items, sort: librarySort, show: libraryShow, text: libraryText, myId: userId, played: played)
    }

    /// The songs played here and reported from other devices, newest first.
    var history: MusicList {
        MusicList(spotifyId: "history", uri: "spotifast:history", name: String(localized: "History"),
                  subtitle: String(localized: "What you played, newest first"), imageUrl: nil, kind: .history)
    }

    func shownSongs(_ c: MusicList) -> [Song]? {
        songs[c.uri].map { all in
            let kept = all.filter { !(skipExplicit && $0.explicit) && !(hideTalk && c.kind != .show && isTalk($0.uri)) }
            return arrangeSongs(keepEdition(kept, onlyExplicitEdition ? .explicit : .both), sort: songSort, filter: songFilter, ratings: ratings,
                                plays: songSort == .mostPlayed ? playCounts() : [:])
        }
    }

    func isBlocked(_ song: Song) -> Bool {
        blocked[song.uri] != nil || song.artistUris.contains { blocked[$0] != nil } || isSnoozed(song.uri)
    }

    /// Whether the song is set aside ("tired of it") for now.
    func isSnoozed(_ uri: String) -> Bool { (snoozed[uri] ?? 0) > Date().timeIntervalSince1970 }

    func loading(_ c: MusicList) -> (Int, Int)? { songsLoading[c.uri] }

    private func refreshStatus() async {
        if let text = try? await background({ try Core.status() }) {
            status = Status(parseJSON(text))
        }
    }

    func failed(_ error: Error) {
        if error is CancellationError { return }
        let message = error.localizedDescription
        // Cancelling is the user's own choice, not an error to report.
        if message != "sign-in cancelled" { self.error = readable(message) }
    }

    // ----- Sign-in -----

    func signIn(clientId: String) {
        let id = clientId.trimmingCharacters(in: .whitespaces)
        login(String(localized: "Waiting for Spotify…"), begin: { try Core.beginWebLogin(clientId: id) }) { [weak self] in
            self?.loadLibrary()
        }
    }

    func setUpPlayback() {
        login(String(localized: "Waiting for playback approval…"), begin: { try Core.beginPlaybackLogin() }) { [weak self] in
            guard let self else { return }
            self.busy = String(localized: "Connecting playback…")
            Task {
                do { try await self.connect() } catch { self.failed(error) }
                self.busy = nil
                await self.refreshStatus()
            }
        }
    }

    private func login(_ message: String, begin: @escaping @Sendable () throws -> String, then: @escaping () -> Void) {
        error = nil
        Task {
            do {
                let url = try await background(begin)
                busy = message
                loginURL = URL(string: url)
                try await background { try Core.awaitLogin() }
                loginURL = nil
                busy = nil
                await refreshStatus()
                then()
            } catch {
                loginURL = nil
                busy = nil
                failed(error)
                await refreshStatus()
            }
        }
    }

    /// The sign-in page was closed, or Cancel tapped.
    func cancelLogin() {
        Core.cancelLogin()
        loginURL = nil
    }

    func signOut() {
        Task {
            try? await background { try Core.signOut() }
            // What was listened to is the account's; it goes with it.
            playLog.clear()
            SongStore.clear()
            stats = [:]
            playlists = []
            albums = []
            shows = []
            songs = [:]
            stack = []
            await refreshStatus()
        }
    }

    // ----- Library -----

    func loadLibrary() {
        libraryLoading = true
        Task {
            do {
                let me = try await Spotify.me()
                userId = me.string("id")
                userImage = imageUrl(me.objects("images"))
                defaults.set(userImage, forKey: "me_image")
                let web = try await Spotify.myPlaylists()
                // The session's list adds the playlists shared by invitation.
                let rootlist = status.playbackSignedIn ? await Spotify.rootlist() : nil
                playlists = mergeLibrary(rootlist, web)
                albums = try await Spotify.savedAlbums()
                shows = (try? await Spotify.savedShows()) ?? shows
                loadPlayed()
                libraryLoaded()
            } catch {
                failed(error)
            }
            libraryLoading = false
        }
    }

    private func loadPlayed() {
        Task { await readRecentlyPlayed() }
    }

    /// Reads Spotify's last 50 plays: the library's "recently played" order,
    /// and plays from other devices kept for the Stats tab, since Spotify
    /// forgets all but the latest 50. False when Spotify could not be reached.
    @discardableResult
    private func readRecentlyPlayed() async -> Bool {
        guard let recent = try? await Spotify.recentlyPlayed() else { return false }
        played = recent.contexts
        playLog.keepReported(recent.plays.filter { !isPrivatePlay($0.at) })
        return true
    }

    // ----- Stats -----

    func showStats(_ period: StatsPeriod) {
        statsPeriod = period
        loadStats()
    }

    /// Loads the period on screen. Spotify's rankings are read once a
    /// session unless `force`; the week is counted again every time, since
    /// new plays may have come in.
    func loadStats(force: Bool = false) {
        let period = statsPeriod
        if period.range != nil && stats[period] != nil && !force { return }
        statsTask?.cancel()
        statsTask = Task {
            statsLoading = true
            defer { if !Task.isCancelled { statsLoading = false } }
            do {
                let result: ListeningStats
                if let range = period.range {
                    let artists = try await Spotify.topArtists(range)
                    let songs = try await Spotify.topSongs(range)
                    result = statsFromTop(artists: artists, songs: songs)
                } else {
                    let weekAgo = nowMs() - 7 * 24 * 60 * 60 * 1000
                    if !(await readRecentlyPlayed()) {
                        error = String(localized: "Spotify could not be reached: showing only the plays saved on this phone.")
                    }
                    // Spotify's four-week ranking lends the artists their pictures.
                    var known = stats[.month]?.artists.map(\.collection)
                    if known == nil { known = try? await Spotify.topArtists("short_term") }
                    result = statsFromPlays(playLog.plays, since: weekAgo, known: known ?? [])
                }
                if !Task.isCancelled { stats[period] = result }
            } catch {
                if !Task.isCancelled { failed(error) }
            }
        }
    }

    /// Plays a ranked list of songs from `index`, in the order shown.
    func playRanked(_ songs: [Song], from index: Int) { playList(songs, from: index) }

    func open(_ c: MusicList) {
        songFilter = SongFilter()
        stack.append(c)
        if c.kind == .folder { return }
        if c.kind == .special {
            loadSpecial(c)
            return
        }
        if c.kind == .history {
            songs[c.uri] = historySongs()
            return
        }
        if c.kind == .artist { loadReleases(c) }
        if songs[c.uri] != nil { return }
        load(c)
    }

    /// Reads `c`'s songs, the kept ones when its version has not changed.
    func load(_ c: MusicList) {
        Task {
            do {
                try await Spotify.streamSongs(c) { [weak self] read, total in
                    self?.songs[c.uri] = read
                    self?.songsLoading[c.uri] = read.count < total ? (read.count, total) : nil
                }
            } catch {
                if songs[c.uri] == nil { songs[c.uri] = [] }
                failed(error)
            }
            songsLoading[c.uri] = nil
        }
    }

    func back() {
        if showNowPlaying {
            showNowPlaying = false
        } else if !stack.isEmpty {
            stack.removeLast()
        }
    }

    func search(_ text: String) {
        query = text
        searchTask?.cancel()
        if text.trimmingCharacters(in: .whitespaces).isEmpty {
            results = SearchResults()
            return
        }
        searchTask = Task {
            try? await Task.sleep(nanoseconds: 350_000_000)
            if Task.isCancelled { return }
            searching = true
            do {
                let found = try await Spotify.search(searchQueryWithFilters(text))
                if !Task.isCancelled { results = found }
            } catch {
                if !Task.isCancelled { failed(error) }
            }
            searching = false
        }
    }

    // ----- Playback -----

    private func connect() async throws {
        let name = deviceName
        try await background { try Core.connect(deviceName: name) }
    }

    private func connectQuietly() async {
        do { try await connect() } catch { failed(error) }
        await refreshStatus()
    }

    func send(_ command: [String: Any]) {
        if command["cmd"] as? String == "load" {
            // Kept for "Play next", which loads the list again with a song added.
            let uris = command["uris"] as? [String] ?? []
            handedList = uris.isEmpty ? nil : uris
        }
        Task {
            do {
                if !player.connected {
                    busy = String(localized: "Connecting playback…")
                    defer { busy = nil }
                    try await connect()
                    await refreshStatus()
                }
                let json = command
                try await background { try Core.command(json) }
                await pollPlayer()
            } catch {
                failed(error)
                await refreshStatus()
            }
        }
    }

    /// Plays `song` within `collection`, or on its own when there is none.
    func play(_ collection: MusicList?, _ song: Song?, shuffle: Bool = false) {
        guard status.playbackSignedIn else {
            error = String(localized: "Set up playback on this phone first.")
            return
        }
        var command: [String: Any] = ["cmd": "load", "shuffle": shuffle]
        if let collection {
            command["context"] = collection.uri
            if let song { command["offset"] = song.uri }
        } else if let song {
            command["uris"] = [song.uri]
        }
        send(command)
    }

    /// Plays `shown` from `index`: the collection itself in Spotify's order,
    /// or, sorted or filtered, the songs as a list in the order on screen.
    func playShown(_ collection: MusicList, _ shown: [Song], from index: Int?, shuffle: Bool = false) {
        // An artist's context ignores the song chosen, so its top songs go as a list;
        // shuffling, blocking and the explicit choices need the list too.
        if songSort == .standard && !songFilter.active && !shuffle && collection.kind != .artist && collection.kind != .history && collection.kind != .special
            && !skipExplicit && !onlyExplicitEdition && !shown.contains(where: isBlocked) {
            play(collection, index.map { shown[$0] }, shuffle: shuffle)
            return
        }
        playList(shown, from: index, shuffle: shuffle)
    }

    /// Plays `shown` as a list of songs, in the order on screen, from `index`;
    /// shuffled by Spotifast's own shuffle, which spreads artists apart and
    /// plays what was heard least recently first. Blocked songs are left out.
    func playList(_ shown: [Song], from index: Int?, shuffle: Bool = false) {
        guard status.playbackSignedIn else {
            error = String(localized: "Set up playback on this phone first.")
            return
        }
        let chosen = index.map { shown[$0] }
        var playable = shown.filter { $0.playable && ($0 == chosen || (!isBlocked($0) && !(skipExplicit && $0.explicit))) }
        guard !playable.isEmpty else { return }
        if shuffle {
            playable = Array(smartShuffle(playable, lastPlayed: lastPlays(playLog.plays)).prefix(shuffleMax))
        }
        let start = chosen.flatMap { playable.firstIndex(of: $0) } ?? 0
        send(["cmd": "load", "uris": playable.map(\.uri), "shuffle": false, "index": shuffle ? 0 : start])
    }

    /// A few thousand songs keep the player's list quick to load.
    private let shuffleMax = 2_000

    func toggle() { send(["cmd": "toggle"]) }
    func next() { send(["cmd": "next"]) }
    func previous() { send(["cmd": "prev"]) }
    func seek(_ ms: Int) { send(["cmd": "seek", "ms": ms]) }
    func setShuffle(_ on: Bool) { send(["cmd": "shuffle", "on": on]) }
    func cycleRepeat() {
        let next = switch player.repeatMode {
        case "off": "context"
        case "context": "track"
        default: "off"
        }
        send(["cmd": "repeat", "mode": next])
    }
    func queue(_ song: Song) { send(["cmd": "queue", "uri": song.uri]) }
    func transfer() { send(["cmd": "transfer"]) }

    private func pollPlayer() async {
        guard let text = try? await background({ try Core.playerState() }) else { return }
        let state = PlayerState(parseJSON(text))
        // Every report, changed or not: listening time is counted between them.
        if !privateListening { playLog.observe(state) }
        if state != player {
            if sleepAt == .distantFuture, let was = sleepTrack, state.track?.uri != was, state.track != nil {
                // The song the timer waited for has ended.
                sleepAt = nil
                sleepTrack = nil
                try? await background { try Core.command(["cmd": "pause"]) }
            }
            let started = state.playing && !player.playing
            player = state
            if started { activateAudioSession() }
            updateNowPlaying()
            followCover()
        }
    }

    // ----- iOS media integration -----

    private func activateAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default)
        try? session.setActive(true)
    }

    private func observeAudioSession() {
        activateAudioSession()
        let center = NotificationCenter.default
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
            let options = (note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt).map { AVAudioSession.InterruptionOptions(rawValue: $0) }
            Task { @MainActor in
                switch type {
                case .began: self?.send(["cmd": "pause"])
                case .ended:
                    if options?.contains(.shouldResume) == true {
                        self?.activateAudioSession()
                        self?.send(["cmd": "play"])
                    }
                @unknown default: break
                }
            }
        }
        center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            // Headphones unplugged: pause rather than play out loud.
            guard let raw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  AVAudioSession.RouteChangeReason(rawValue: raw) == .oldDeviceUnavailable else { return }
            Task { @MainActor in self?.send(["cmd": "pause"]) }
        }
    }

    private func setUpRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.send(["cmd": "play"]) }
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.send(["cmd": "pause"]) }
            return .success
        }
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.toggle() }
            return .success
        }
        center.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.next() }
            return .success
        }
        center.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.previous() }
            return .success
        }
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            let ms = Int(event.positionTime * 1000)
            Task { @MainActor in self?.seek(ms) }
            return .success
        }
    }

    private func updateNowPlaying() {
        let center = MPNowPlayingInfoCenter.default()
        guard let track = player.track else {
            center.nowPlayingInfo = nil
            return
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artists,
            MPMediaItemPropertyAlbumTitle: track.album,
            MPMediaItemPropertyPlaybackDuration: Double(track.durationMs) / 1000,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: Double(player.positionNow()) / 1000,
            MPNowPlayingInfoPropertyPlaybackRate: player.playing ? 1.0 : 0.0,
        ]
        if artworkURL == track.artUrl, let artwork { info[MPMediaItemPropertyArtwork] = artwork }
        center.nowPlayingInfo = info
        center.playbackState = player.playing ? .playing : .paused
        if artworkURL != track.artUrl, let url = track.artUrl.flatMap(URL.init(string:)) {
            artworkURL = track.artUrl
            artwork = nil
            Task {
                guard let answer = try? await URLSession.shared.data(from: url), let image = UIImage(data: answer.0) else { return }
                artwork = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
                updateNowPlaying()
            }
        }
    }

    private func followCover() {
        guard appearance == .dynamic, let url = player.track?.artUrl, url != coverURL else { return }
        coverURL = url
        Task {
            guard let link = URL(string: url),
                  let answer = try? await URLSession.shared.data(from: link),
                  let image = UIImage(data: answer.0),
                  let colors = coverColors(of: image), coverURL == url else { return }
            cover = colors
        }
    }
}

/// One line of a song's lyrics; `startMs` is nil when Spotify does not time them.
struct LyricLine: Equatable {
    let startMs: Int?
    let words: String
}

// ----- What the Android app does too -----

extension AppModel {
    func showNotice(_ text: String) {
        notice = text
        Task {
            try? await Task.sleep(nanoseconds: 3_000_000_000)
            if notice == text { notice = nil }
        }
    }

    /// The busy screen's Cancel: stops a sign-in, or the work it shows.
    func cancelBusy() {
        cancelLogin()
        busyTask?.cancel()
        busyTask = nil
        busy = nil
    }

    /// Runs `work` under the busy screen, which its Cancel stops.
    func runBusy(_ message: String, _ work: @escaping @MainActor () async throws -> Void) {
        busyTask?.cancel()
        busy = message
        busyTask = Task {
            do { try await work() } catch { failed(error) }
            busy = nil
            busyTask = nil
        }
    }

    // ----- History -----

    func historySongs() -> [Song] {
        playLog.plays.enumerated().map { i, play in
            var song = Song(uri: play.uri, name: play.name, artists: play.artists.map(\.name).joined(separator: ", "),
                            album: play.album, imageUrl: play.imageUrl, durationMs: play.durationMs, playable: true)
            song.order = i
            song.addedAt = ISO8601DateFormatter().string(from: Date(timeIntervalSince1970: TimeInterval(play.at) / 1000))
            song.artistUris = play.artists.compactMap(\.uri)
            song.albumUri = play.albumUri
            return song
        }
    }

    // ----- Reading again -----

    /// Reads `c` again from Spotify, past the songs kept on the phone.
    func refresh(_ c: MusicList) {
        if c.kind == .folder { return }
        if c.kind == .special {
            loadSpecial(c)
            return
        }
        if c.kind == .history {
            songs[c.uri] = historySongs()
            return
        }
        SongStore.drop(c.kind == .liked ? Spotify.likedKey : c.spotifyId)
        var fresh = c
        fresh.snapshot = nil
        songs[c.uri] = nil
        load(fresh)
    }

    // ----- Artists and albums -----

    func loadReleases(_ artist: MusicList) {
        guard releases[artist.uri] == nil else { return }
        Task {
            do {
                let all = try await Spotify.artistReleases(artist.spotifyId)
                releases[artist.uri] = all
            } catch {
                releases[artist.uri] = []
                failed(error)
            }
        }
    }

    /// Opens the artist or album behind `uri` (`spotify:artist:…`, `spotify:album:…`).
    func openUri(_ uri: String) {
        let parts = uri.split(separator: ":")
        guard parts.count == 3 else { return }
        let id = String(parts[2])
        Task {
            do {
                switch parts[1] {
                case "artist": open(try await Spotify.artist(id))
                case "album": open(try await Spotify.album(id))
                default: break
                }
            } catch {
                failed(error)
            }
        }
    }

    // ----- Playlists -----

    /// The playlists songs may be added to.
    var editablePlaylists: [MusicList] { playlists.filter { $0.editableBy(userId) } }

    func createPlaylist(name: String, description: String = "", isPublic: Bool = false, uris: [String] = [], then: ((MusicList) -> Void)? = nil) {
        Task {
            do {
                let created = try await makePlaylist(name, description: description, isPublic: isPublic, uris: uris)
                then?(created)
            } catch {
                failed(error)
            }
        }
    }

    @discardableResult
    func makePlaylist(_ name: String, description: String, isPublic: Bool, uris: [String]) async throws -> MusicList {
        var created = try await Spotify.createPlaylist(name: name.trimmingCharacters(in: .whitespaces),
                                                       description: description, isPublic: isPublic)
        created.ownerId = userId
        created.order = -1
        playlists = [created] + playlists
        songs[created.uri] = []
        if !uris.isEmpty { try await Spotify.addSongs(created.spotifyId, uris) }
        created.total = uris.count
        if let i = playlists.firstIndex(where: { $0.uri == created.uri }) { playlists[i] = created }
        return created
    }

    func editPlaylist(_ c: MusicList, name: String, description: String, isPublic: Bool) {
        Task {
            do {
                try await Spotify.updatePlaylist(c.spotifyId, name: name, description: description, isPublic: isPublic)
                Core.forget(["/me/playlists", "/playlists/\(c.spotifyId)"])
                loadLibrary()
                showNotice(String(localized: "Playlist saved."))
            } catch {
                failed(error)
            }
        }
    }

    /// Removes a playlist from the library (Spotify keeps it, unfollowed),
    /// or an album or podcast.
    func removeFromLibrary(_ c: MusicList) {
        Task {
            do {
                try await Spotify.saveToLibrary([c.uri], save: false)
                playlists.removeAll { $0.uri == c.uri }
                albums.removeAll { $0.uri == c.uri }
                shows.removeAll { $0.uri == c.uri }
                if stack.last?.uri == c.uri { stack.removeLast() }
            } catch {
                failed(error)
            }
        }
    }

    func saveToLibrary(_ c: MusicList) {
        Task {
            do {
                try await Spotify.saveToLibrary([c.uri], save: true)
                showNotice(String(localized: "Saved to your library."))
                loadLibrary()
            } catch {
                failed(error)
            }
        }
    }

    func add(_ songs: [Song], to playlist: MusicList) {
        let uris = songs.map(\.uri)
        Task {
            do {
                if playlist.kind == .liked {
                    try await Spotify.saveToLibrary(uris, save: true)
                } else {
                    try await Spotify.addSongs(playlist.spotifyId, uris)
                }
                if var list = self.songs[playlist.uri] {
                    list += songs.enumerated().map { i, song in
                        var s = song
                        s.order = list.count + i
                        return s
                    }
                    self.songs[playlist.uri] = list
                }
                showNotice(String(localized: "Added to \(playlist.name)."))
            } catch {
                failed(error)
            }
        }
    }

    func remove(_ song: Song, from collection: MusicList) {
        let before = songs[collection.uri]
        songs[collection.uri] = before?.filter { $0.uri != song.uri }
        Task {
            do {
                if collection.kind == .liked {
                    try await Spotify.saveToLibrary([song.uri], save: false)
                } else {
                    try await Spotify.removeSongs(collection.spotifyId, [song.uri])
                }
            } catch {
                songs[collection.uri] = before
                failed(error)
            }
        }
    }

    func like(_ song: Song, _ save: Bool) {
        Task {
            do {
                try await Spotify.saveToLibrary([song.uri], save: save)
                songs[liked.uri] = nil
                showNotice(save ? String(localized: "Saved to Liked Songs.") : String(localized: "Removed from Liked Songs."))
            } catch {
                failed(error)
            }
        }
    }

    // ----- Radio, lyrics, devices, queue -----

    /// Plays Spotify's radio station seeded by `uri`: a song, an artist, an album or a playlist.
    func startRadio(_ uri: String) {
        guard status.playbackSignedIn else {
            error = String(localized: "Set up playback on this phone first.")
            return
        }
        Task {
            do {
                let text = try await background { try Core.session("radio", uri) }
                let uris = (parseJSON(text)["uris"] as? [String]) ?? []
                send(["cmd": "load", "uris": uris, "index": 0, "shuffle": false])
                showNotice(String(localized: "Radio started."))
            } catch {
                failed(error)
            }
        }
    }

    func loadLyrics(_ uri: String) {
        if lyrics?.uri == uri { return }
        lyrics = (uri, nil)
        Task {
            var lines: [LyricLine] = []
            if let text = try? await background({ try Core.session("lyrics", uri) }),
               let o = parseJSON(text).object("lyrics") {
                let synced = o.text("syncType") == "LINE_SYNCED"
                lines = o.objects("lines").map { line in
                    LyricLine(startMs: synced ? Int(line.text("startTimeMs")) : nil,
                              words: line.text("words").replacingOccurrences(of: "♪", with: "").trimmingCharacters(in: .whitespaces))
                }
            }
            if lyrics?.uri == uri { lyrics = (uri, lines) }
        }
    }

    func loadDevices() {
        devices = nil
        Task {
            do { devices = try await Spotify.devices() } catch {
                devices = []
                failed(error)
            }
        }
    }

    func playOn(_ deviceId: String) {
        Task {
            do { try await Spotify.transfer(to: deviceId) } catch { failed(error) }
        }
    }

    func loadQueue() {
        queueSongs = nil
        Task {
            do { queueSongs = try await Spotify.queue() } catch {
                queueSongs = []
                failed(error)
            }
        }
    }

    // ----- Blocking and stars -----

    func block(_ uri: String, name: String) {
        blocked[uri] = name
        showNotice(String(localized: "\(name) won't play."))
    }

    func unblock(_ uri: String) { blocked[uri] = nil }

    func rate(_ song: Song, _ stars: Int) {
        ratings[song.uri] = stars == 0 ? nil : stars
    }

    // ----- Sleep timer -----

    /// Pauses after `minutes`, or at the end of the song when nil.
    func sleep(after minutes: Int?) {
        sleepTask?.cancel()
        if let minutes {
            let at = Date().addingTimeInterval(TimeInterval(minutes * 60))
            sleepAt = at
            sleepTrack = nil
            sleepTask = Task {
                try? await Task.sleep(nanoseconds: UInt64(minutes) * 60 * 1_000_000_000)
                if Task.isCancelled || sleepAt != at { return }
                sleepAt = nil
                send(["cmd": "pause"])
            }
        } else {
            sleepAt = .distantFuture
            sleepTrack = player.track?.uri
        }
    }

    func cancelSleep() {
        sleepTask?.cancel()
        sleepAt = nil
        sleepTrack = nil
    }

    // ----- The whole library at once -----

    /// Plays every song of `collections` (the whole library when empty),
    /// shuffled by Spotifast's own shuffle. Playlists that have not changed
    /// come from the phone, so this asks Spotify little.
    func shuffleTogether(_ collections: [MusicList] = []) {
        let chosen = (collections.isEmpty ? [liked] + playlists + albums : collections)
            .filter { $0.kind != .show && $0.kind != .history && $0.kind != .folder && $0.kind != .special }
        runBusy(String(localized: "Gathering songs…")) { [weak self] in
            guard let self else { return }
            var all: [Song] = []
            for (i, c) in chosen.enumerated() {
                try Task.checkCancellation()
                self.busy = String(localized: "Gathering songs \(i + 1) of \(chosen.count)…")
                if let read = self.songs[c.uri] {
                    all += read
                } else if let read = try? await Spotify.allSongs(c) {
                    all += read
                }
            }
            try Task.checkCancellation()
            self.playList(all, from: nil, shuffle: true)
        }
    }

    // ----- Import and export -----

    /// Makes a playlist from an M3U or CSV file's songs, found by name in Spotify.
    func importPlaylist(_ text: String, fileName: String) {
        let tracks = parseImport(text)
        guard !tracks.isEmpty else {
            error = String(localized: "No songs found in that file.")
            return
        }
        runBusy(String(localized: "Importing…")) { [weak self] in
            guard let self else { return }
            var uris: [String] = []
            for (i, track) in tracks.enumerated() {
                try Task.checkCancellation()
                self.busy = String(localized: "Importing \(i + 1) of \(tracks.count)…")
                if let found = try await Spotify.find(track) { uris.append(found.uri) }
            }
            let name = (fileName as NSString).deletingPathExtension
            let title = name.isEmpty ? String(localized: "Imported playlist") : name
            var seen = Set<String>()
            let unique = uris.filter { seen.insert($0).inserted }
            let created: MusicList
            do {
                created = try await self.makePlaylist(title, description: "", isPublic: false, uris: unique)
            } catch {
                // The songs were found: only making the playlist waits for Spotify.
                guard let until = limitedUntil(error.localizedDescription) else { throw error }
                self.waitToImport(PendingImport(name: title, uris: unique, read: tracks.count), until: until)
                return
            }
            self.showNotice(String(localized: "Imported \(uris.count) of \(tracks.count) songs."))
            self.open(created)
        }
    }
}
