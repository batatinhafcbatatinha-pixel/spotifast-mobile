import BackgroundTasks
import SwiftUI
import UIKit
import UserNotifications

/// What was seen of an artist or a playlist with its bell on: an artist's
/// release URIs, or a playlist's version and song count.
struct Watched: Codable, Equatable {
    var name: String
    var seen: [String]

    static func mapFrom(_ data: Data?) -> [String: Watched] {
        guard let data else { return [:] }
        return (try? JSONDecoder().decode([String: Watched].self, from: data)) ?? [:]
    }

    static func store(_ map: [String: Watched]) -> Data? { try? JSONEncoder().encode(map) }
}

extension Spotify {
    /// An artist's newest albums and singles, to compare with what was seen.
    static func bellReleases(_ artistId: String) async throws -> [MusicList] {
        try await get("/artists/\(artistId)/albums?include_groups=album,single&limit=10").objects("items").map(parseAlbum)
    }

    /// The artists the account follows, for New releases.
    static func bellFollowedArtists(max: Int = 60) async throws -> [MusicList] {
        var artists: [MusicList] = []
        var next: String? = "/me/following?type=artist&limit=50"
        while let url = next, artists.count < max {
            guard let page = try await get(url).object("artists") else { break }
            artists += page.objects("items").map(parseArtist)
            next = page.string("next")
        }
        return artists
    }

    /// A playlist's version, name and song count.
    static func bellPlaylistState(_ id: String) async throws -> (snapshot: String, name: String, total: Int) {
        let o = try await get("/playlists/\(id)?fields=snapshot_id,name,items(total),tracks(total)")
        let total = (o.object("items") ?? o.object("tracks"))?.int("total") ?? 0
        return (o.text("snapshot_id"), o.text("name"), total)
    }
}

/// The checks of the bells: on launch, when the app comes back to the
/// front, and in the background when iOS allows (BGAppRefreshTask). What
/// was seen is kept, so each news is told once.
enum Watcher {
    static let refreshTask = "io.github.batatinha.spotifast.watch"
    /// The least time between two checks.
    static let interval: TimeInterval = 6 * 60 * 60

    /// Called once at launch, before the app finishes launching.
    static func setUp() {
        UNUserNotificationCenter.current().delegate = NotificationOpener.shared
        _ = BGTaskScheduler.shared.register(forTaskWithIdentifier: refreshTask, using: nil) { task in
            guard let refresh = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            handle(refresh)
        }
    }

    /// Asks iOS for the next background check, or cancels it when no bell is on.
    static func schedule(_ any: Bool) {
        guard any else {
            BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: refreshTask)
            return
        }
        let request = BGAppRefreshTaskRequest(identifier: refreshTask)
        request.earliestBeginDate = Date(timeIntervalSinceNow: interval)
        try? BGTaskScheduler.shared.submit(request)
    }

    private static func handle(_ task: BGAppRefreshTask) {
        let work = Task { @MainActor in
            guard let model = WatchState.model else {
                task.setTaskCompleted(success: false)
                return
            }
            schedule(model.hasAnyBell)
            await model.checkBells()
            task.setTaskCompleted(success: true)
        }
        task.expirationHandler = { work.cancel() }
    }

    static func post(title: String, body: String, uri: String, name: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.userInfo = ["uri": uri, "name": name]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: uri, content: content, trigger: nil)) { _ in }
    }
}

/// Shows the bells' notifications while the app is open, and opens what one names when tapped.
final class NotificationOpener: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationOpener()

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list, .sound])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let info = response.notification.request.content.userInfo
        if let uri = info["uri"] as? String {
            let name = info["name"] as? String ?? ""
            Task { @MainActor in WatchState.open(uri, name: name) }
        }
        completionHandler()
    }
}

/// What the bells are doing now, and the app they work for.
@MainActor
enum WatchState {
    static weak var model: AppModel?
    static var checking = false
    static var feedLoading = false
    /// A notification tapped before the library was ready: its URI and name.
    static var pendingOpen: (uri: String, name: String)?
    static var foregroundObserver: NSObjectProtocol?

    static func open(_ uri: String, name: String) {
        guard let model else {
            pendingOpen = (uri, name)
            return
        }
        model.openNotified(uri, name: name)
    }
}

extension AppModel {
    // ----- Launch and coming back -----

    /// After the library loads: makes waiting imports, refreshes stale smart
    /// playlists, checks the bells, and opens a notification tapped meanwhile.
    func libraryLoaded() {
        WatchState.model = self
        makePendingImports()
        refreshSmartPlaylists(onlyStale: true)
        Watcher.schedule(hasAnyBell)
        Task { await checkBells() }
        if let tapped = WatchState.pendingOpen {
            WatchState.pendingOpen = nil
            openNotified(tapped.uri, name: tapped.name)
        }
        if WatchState.foregroundObserver == nil {
            WatchState.foregroundObserver = NotificationCenter.default.addObserver(
                forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main
            ) { [weak self] _ in
                Task { @MainActor in
                    guard let self else { return }
                    self.makePendingImports()
                    await self.checkBells()
                }
            }
        }
    }

    /// Opens the album or playlist a notification names.
    func openNotified(_ uri: String, name: String) {
        let parts = uri.split(separator: ":")
        guard parts.count == 3 else { return }
        if parts[1] == "playlist" {
            let known = playlists.first { $0.uri == uri }
            open(known ?? MusicList(spotifyId: String(parts[2]), uri: uri, name: name, subtitle: "", imageUrl: nil, kind: .playlist))
        } else {
            openUri(uri)
        }
    }

    // ----- Bells -----

    var hasAnyBell: Bool { !watchedArtists.isEmpty || !watchedPlaylists.isEmpty }

    /// Whether the artist's bell is on: a notification for each new release.
    func hasBell(_ artist: MusicList) -> Bool { watchedArtists[artist.uri] != nil }

    /// Rings or silences the bell of an artist.
    func toggleBell(_ artist: MusicList) {
        let uri = artist.uri
        if watchedArtists[uri] != nil {
            watchedArtists[uri] = nil
            Watcher.schedule(hasAnyBell)
            return
        }
        askToNotify()
        // Nothing seen yet: the first check only takes note of what is out.
        watchedArtists[uri] = Watched(name: artist.name, seen: [])
        Watcher.schedule(true)
        let id = artist.spotifyId.isEmpty ? String(uri.split(separator: ":").last ?? "") : artist.spotifyId
        Task {
            // What is out now is not news.
            guard let now = try? await Spotify.bellReleases(id), watchedArtists[uri] != nil else { return }
            watchedArtists[uri] = Watched(name: artist.name, seen: now.map(\.uri))
        }
    }

    /// Whether the playlist's bell is on: a notification when it gains songs.
    func hasPlaylistBell(_ playlist: MusicList) -> Bool { watchedPlaylists[playlist.spotifyId] != nil }

    /// Rings or silences the bell of a playlist.
    func togglePlaylistBell(_ playlist: MusicList) {
        let id = playlist.spotifyId
        if watchedPlaylists[id] != nil {
            watchedPlaylists[id] = nil
            Watcher.schedule(hasAnyBell)
            return
        }
        askToNotify()
        watchedPlaylists[id] = Watched(name: playlist.name, seen: [playlist.snapshot ?? "", String(playlist.total)])
        Watcher.schedule(true)
        Task {
            guard let state = try? await Spotify.bellPlaylistState(id), watchedPlaylists[id] != nil else { return }
            watchedPlaylists[id] = Watched(name: state.name.isEmpty ? playlist.name : state.name,
                                           seen: [state.snapshot, String(state.total)])
        }
    }

    /// Asks once for leave to post notifications; iOS asks the listener only the first time.
    func askToNotify() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    /// Checks the belled artists and playlists, at most every few hours: a
    /// new release, or new songs in a playlist, becomes a notification. A
    /// refusal or no network stops it; the next check goes on.
    func checkBells(force: Bool = false) async {
        guard !WatchState.checking, hasAnyBell else { return }
        let now = Date().timeIntervalSince1970
        guard force || now - UserDefaults.standard.double(forKey: "watch_checked_at") > Watcher.interval else { return }
        WatchState.checking = true
        defer { WatchState.checking = false }
        var stopped = false
        for (uri, watched) in watchedArtists {
            if Task.isCancelled { return }
            let id = String(uri.split(separator: ":").last ?? "")
            guard let releases = try? await Spotify.bellReleases(id) else {
                stopped = true
                break
            }
            guard watchedArtists[uri] != nil else { continue }
            if !watched.seen.isEmpty {
                let fresh = releases.filter { !watched.seen.contains($0.uri) }
                for release in fresh.prefix(3) {
                    Watcher.post(title: String(localized: "New from \(watched.name)"), body: release.name,
                                 uri: release.uri, name: release.name)
                }
            }
            var seen = watched.seen
            for release in releases where !seen.contains(release.uri) { seen.append(release.uri) }
            watchedArtists[uri] = Watched(name: watched.name, seen: Array(seen.suffix(200)))
        }
        if !stopped {
            for (id, watched) in watchedPlaylists {
                if Task.isCancelled { return }
                guard let state = try? await Spotify.bellPlaylistState(id) else {
                    stopped = true
                    break
                }
                guard watchedPlaylists[id] != nil else { continue }
                let name = state.name.isEmpty ? watched.name : state.name
                let before = (watched.seen.count > 1 ? Int(watched.seen[1]) : nil) ?? state.total
                if state.snapshot != watched.seen.first && state.total > before {
                    let added = state.total - before
                    let body = added == 1 ? String(localized: "1 new song") : String(localized: "\(added) new songs")
                    Watcher.post(title: name, body: body, uri: "spotify:playlist:\(id)", name: name)
                }
                watchedPlaylists[id] = Watched(name: name, seen: [state.snapshot, String(state.total)])
            }
        }
        if !stopped { UserDefaults.standard.set(now, forKey: "watch_checked_at") }
    }

    // ----- New releases -----

    /// The newest albums and singles of the artists followed and belled,
    /// newest first, read once a session unless `force`.
    func loadReleasesFeed(force: Bool = false) {
        guard !WatchState.feedLoading, force || releasesFeed == nil else { return }
        WatchState.feedLoading = true
        if force { releasesFeed = nil }
        Task {
            defer { WatchState.feedLoading = false }
            var artists = (try? await Spotify.bellFollowedArtists()) ?? []
            for (uri, watched) in watchedArtists where !artists.contains(where: { $0.uri == uri }) {
                artists.append(MusicList(spotifyId: String(uri.split(separator: ":").last ?? ""), uri: uri,
                                         name: watched.name, subtitle: "", imageUrl: nil, kind: .artist))
            }
            var found: [MusicList] = []
            var seen = Set<String>()
            for artist in artists {
                // Refused or offline: what was read so far is shown.
                guard let releases = try? await Spotify.bellReleases(artist.spotifyId) else { break }
                for release in releases where seen.insert(release.uri).inserted { found.append(release) }
                if !found.isEmpty { releasesFeed = sortedReleases(found) }
            }
            releasesFeed = sortedReleases(found)
        }
    }

    private func sortedReleases(_ list: [MusicList]) -> [MusicList] {
        list.sorted { ($0.releaseDate ?? "") > ($1.releaseDate ?? "") }
    }
}

/// New releases from the artists followed and belled, shown as a sheet.
struct ReleasesView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section {
                    if let feed = app.releasesFeed {
                        if feed.isEmpty {
                            Text("No releases from the artists you follow").foregroundStyle(p.muted)
                        }
                        ForEach(feed) { release in
                            HStack(spacing: 12) {
                                CollectionRow(collection: release)
                                if let date = release.releaseDate {
                                    Text(date).font(.caption).foregroundStyle(p.muted)
                                }
                            }
                            .contentShape(Rectangle())
                            .onTapGesture {
                                dismiss()
                                app.open(release)
                            }
                        }
                    } else {
                        ProgressView().frame(maxWidth: .infinity)
                    }
                }
                .listRowBackground(p.background)
                .listRowSeparator(.hidden)
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .background(p.background)
            .navigationTitle("New releases")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Done") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button { app.loadReleasesFeed(force: true) } label: { Image(systemName: "arrow.clockwise") }
                }
            }
            .onAppear { app.loadReleasesFeed() }
        }
    }
}

/// What the library's ⋮ menu opens from this file and SmartPlaylists.swift.
enum LibraryExtra: String, Identifiable {
    case smart, releases
    var id: String { rawValue }
}

extension View {
    /// The sheets for the library menu's Smart playlists and New releases.
    func libraryExtras(_ extra: Binding<LibraryExtra?>, app: AppModel, palette: Palette) -> some View {
        sheet(item: extra) { which in
            switch which {
            case .smart: SmartPlaylistsView().environmentObject(app).environment(\.palette, palette)
            case .releases: ReleasesView().environmentObject(app).environment(\.palette, palette)
            }
        }
    }
}

/// The bell and CSV export of a playlist, album or Liked Songs, for its toolbar.
struct CollectionExtrasMenu: View {
    @EnvironmentObject var app: AppModel
    let collection: MusicList

    var body: some View {
        if collection.kind == .playlist || app.songs[collection.uri] != nil {
            Menu {
                if collection.kind == .playlist {
                    Button {
                        app.togglePlaylistBell(collection)
                    } label: {
                        Label(app.hasPlaylistBell(collection) ? String(localized: "Stop telling me about new songs")
                                                              : String(localized: "Tell me when it gets new songs"),
                              systemImage: app.hasPlaylistBell(collection) ? "bell.slash" : "bell")
                    }
                }
                if app.songs[collection.uri] != nil {
                    Button { app.exportCSV(collection) } label: {
                        Label(String(localized: "Export as CSV"), systemImage: "square.and.arrow.up")
                    }
                }
            } label: {
                Image(systemName: app.hasPlaylistBell(collection) ? "bell.fill" : "square.and.arrow.up")
            }
        }
    }
}
