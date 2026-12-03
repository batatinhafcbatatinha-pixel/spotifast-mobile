import SwiftUI
import UIKit

// What the Now Playing screen offers beyond the controls, as the Android
// app's does: lyrics, the queue, devices, the sleep timer (which fades the
// music out), full screen, Liked Songs, and its menu.

/// How long the sleep timer takes to fade the music out, in milliseconds.
let sleepFadeMs = 30_000

/// A length of time as "1 h 5 min" or "12 min".
func timeLeftText(_ ms: Int) -> String {
    let minutes = max(ms, 0) / 60_000
    return minutes >= 60
        ? String(localized: "\(minutes / 60) h \(minutes % 60) min")
        : String(localized: "\(minutes) min")
}

// ----- Sleep timer and queue -----

extension AppModel {
    /// Pauses after `minutes`, or after `count` songs end (1: at the end of
    /// this one), or never when both are nil. The volume fades out over the
    /// last 30 seconds and is put back once paused.
    func setSleep(minutes: Int? = nil, songs count: Int? = nil) {
        sleepTask?.cancel()
        sleepTask = nil
        sleepTrack = nil
        sleepAt = nil
        sleepSongsLeft = nil
        if let count {
            sleepAt = .distantFuture
            sleepSongsLeft = count
        } else if let minutes {
            sleepAt = Date().addingTimeInterval(TimeInterval(minutes * 60))
        } else {
            return
        }
        let counting = count != nil
        sleepTask = Task { [weak self] in await self?.runSleep(counting: counting) }
    }

    private func runSleep(counting: Bool) async {
        var song = player.track?.uri
        var volume: Int?
        var finished = false
        while !Task.isCancelled {
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard !Task.isCancelled, let text = try? await background({ try Core.playerState() }), !Task.isCancelled else { continue }
            let raw = parseJSON(text)
            let now = PlayerState(raw)
            if counting && now.track?.uri != song {
                song = now.track?.uri
                sleepSongsLeft = (sleepSongsLeft ?? 1) - 1
                if (sleepSongsLeft ?? 0) <= 0 {
                    finished = true
                    break
                }
            }
            let left: Int
            if counting {
                left = (sleepSongsLeft ?? 0) == 1 ? (now.track?.durationMs ?? 0) - now.positionNow() : Int.max
            } else {
                left = Int(((sleepAt ?? Date.distantPast).timeIntervalSinceNow) * 1000)
            }
            if left <= 0 {
                finished = true
                break
            }
            if left < sleepFadeMs && now.playing {
                let start: Int
                if let volume {
                    start = volume
                } else {
                    start = (raw["volume"] as? NSNumber)?.intValue ?? 65_535
                    volume = start
                }
                let level = min(max(start * left / sleepFadeMs, 0), 65_535)
                try? await background { try Core.command(["cmd": "volume", "value": level]) }
            }
        }
        if finished && !Task.isCancelled {
            sleepAt = nil
            sleepSongsLeft = nil
            sleepTask = nil
            try? await background { try Core.command(["cmd": "pause"]) }
        }
        // The volume goes back once paused, or when the timer is turned off.
        if let start = volume {
            if finished { try? await Task.sleep(nanoseconds: 500_000_000) }
            try? await background { try Core.command(["cmd": "volume", "value": start]) }
        }
    }

    /// What the sleep timer will do, or nil when it is off.
    var sleepStatus: String? {
        guard let at = sleepAt else { return nil }
        if let left = sleepSongsLeft, left > 1 {
            return String(localized: "Stops after \(left) more songs")
        }
        if at == .distantFuture { return String(localized: "Pauses at the end of this song") }
        let minutes = max(Int(at.timeIntervalSinceNow / 60) + 1, 1)
        return String(localized: "Pauses in \(minutes) min")
    }

    /// Makes a playlist of the songs queued.
    func saveQueue(_ queued: [Song]) {
        let uris = queued.map(\.uri).filter { $0.hasPrefix("spotify:") }
        guard !uris.isEmpty else { return }
        let stamp = DateFormatter.localizedString(from: Date(), dateStyle: .short, timeStyle: .short)
        createPlaylist(name: String(localized: "Queue \(stamp)"), uris: uris) { [weak self] made in
            self?.showNotice(String(localized: "Made \(made.name)"))
        }
    }
}

// ----- Now Playing's parts -----

/// A sheet over Now Playing.
enum PlayerSheet: String, Identifiable {
    case lyrics, queue, devices
    var id: String { rawValue }
}

/// The ⋯ menu of Now Playing.
struct NowPlayingMenu: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Binding var fullScreen: Bool

    var body: some View {
        let track = app.player.track
        Menu {
            SleepTimerMenu()
            Button { fullScreen = true } label: {
                Label("Full screen", systemImage: "arrow.up.left.and.arrow.down.right")
            }
            if let track, track.uri.hasPrefix("spotify:track:") {
                Section {
                    Button { app.startRadio(track.uri) } label: {
                        Label("Start radio", systemImage: "dot.radiowaves.left.and.right")
                    }
                    Button {
                        app.showNowPlaying = false
                        app.pickPlaylists(for: [track.song])
                    } label: {
                        Label("Add to playlist", systemImage: "text.badge.plus")
                    }
                    if let link = spotifyLink(track.uri) {
                        ShareLink(item: link) { Label("Share", systemImage: "square.and.arrow.up") }
                    }
                }
                Section {
                    let artists = artistLinks(track.song)
                    ForEach(artists, id: \.self) { artist in
                        Button {
                            app.showNowPlaying = false
                            app.openUri(artist.uri)
                        } label: {
                            Label(artists.count == 1 ? String(localized: "Go to artist") : artist.name, systemImage: "person")
                        }
                    }
                    Button {
                        app.showNowPlaying = false
                        app.openAlbum(of: track.uri, albumUri: nil)
                    } label: {
                        Label("Go to album", systemImage: "square.stack")
                    }
                }
                Section {
                    Button { app.songSheet = .rate(track.song) } label: { Label("Stars and tags", systemImage: "star") }
                    Button { app.songSheet = .credits(uri: track.uri, title: track.title) } label: {
                        Label("Credits", systemImage: "info.circle")
                    }
                }
            }
        } label: {
            Image(systemName: "ellipsis.circle").font(.title3).foregroundStyle(p.text)
        }
        .accessibilityLabel("More")
    }
}

/// The sleep timer's choices, as a submenu.
struct SleepTimerMenu: View {
    @EnvironmentObject var app: AppModel

    var body: some View {
        Menu {
            Section(app.sleepStatus ?? String(localized: "The music fades out over the last 30 seconds.")) {
                ForEach([15, 30, 45, 60], id: \.self) { minutes in
                    Button(String(localized: "\(minutes) min")) { app.setSleep(minutes: minutes) }
                }
                Button("End of this song") { app.setSleep(songs: 1) }
                ForEach([3, 5, 10], id: \.self) { count in
                    Button(String(localized: "After \(count) songs")) { app.setSleep(songs: count) }
                }
            }
            if app.sleepAt != nil {
                Button("Turn off", role: .destructive) { app.setSleep() }
            }
        } label: {
            Label(app.sleepAt == nil ? String(localized: "Sleep timer") : String(localized: "Sleep timer (on)"),
                  systemImage: "moon")
        }
    }
}

/// Devices, lyrics, the queue and Liked Songs, under the controls.
struct NowPlayingTools: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Binding var sheet: PlayerSheet?

    var body: some View {
        let track = app.player.track
        let liked = track.flatMap { app.isLiked($0.uri) }
        VStack(spacing: 8) {
            HStack {
                Button { sheet = .devices } label: { Image(systemName: "hifispeaker.2").font(.title3) }
                    .accessibilityLabel("Devices")
                Spacer()
                Button { sheet = .lyrics } label: { Image(systemName: "quote.bubble").font(.title3) }
                    .disabled(track?.uri.hasPrefix("spotify:track:") != true)
                    .accessibilityLabel("Lyrics")
                Spacer()
                Button { sheet = .queue } label: { Image(systemName: "list.bullet").font(.title3) }
                    .accessibilityLabel("Queue")
                Spacer()
                Button {
                    if let uri = track?.uri { app.setLiked(uri, liked != true) }
                } label: {
                    Image(systemName: liked == true ? "heart.fill" : "heart").font(.title3)
                        .foregroundStyle(liked == true ? p.accent : p.muted)
                }
                .disabled(liked == nil)
                .accessibilityLabel(liked == true ? String(localized: "Remove from Liked Songs") : String(localized: "Add to Liked Songs"))
            }
            .foregroundStyle(p.muted)
            if app.sleepAt != nil {
                // Read again every few seconds, so the minutes count down.
                TimelineView(.periodic(from: .now, by: 5)) { _ in
                    Label(app.sleepStatus ?? "", systemImage: "moon.fill")
                        .font(.footnote)
                        .foregroundStyle(p.accent)
                }
            }
        }
        .task(id: track?.uri) {
            if let uri = track?.uri { app.checkLiked(uri) }
        }
    }
}

/// Lyrics, the queue or the devices, over Now Playing.
struct PlayerSheetView: View {
    let sheet: PlayerSheet

    var body: some View {
        switch sheet {
        case .lyrics: LyricsSheet()
        case .queue: QueueSheet()
        case .devices: DevicesSheet()
        }
    }
}

/// The song's lyrics, the line being sung lit and kept in view when Spotify
/// times them; a timed line tapped plays from there.
struct LyricsSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let uri = app.player.track?.uri
        NavigationStack {
            Group {
                if let uri, let held = app.lyrics, held.uri == uri, let lines = held.lines {
                    if lines.isEmpty {
                        Text("Spotify has no lyrics for this song.").foregroundStyle(p.muted).padding()
                    } else {
                        PositionReader { position in
                            LyricsLines(lines: lines, current: lines.lastIndex { ($0.startMs ?? Int.max) <= position })
                        }
                    }
                } else {
                    ProgressView()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(p.background)
            .navigationTitle("Lyrics")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                }
            }
        }
        .task(id: uri) {
            if let uri { app.loadLyrics(uri) }
        }
    }
}

private struct LyricsLines: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    let lines: [LyricLine]
    let current: Int?

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 14) {
                    ForEach(Array(lines.enumerated()), id: \.offset) { i, line in
                        Text(verbatim: line.words.isEmpty ? "♪" : line.words)
                            .font(.title3.bold())
                            .foregroundStyle(line.startMs == nil || i == current ? p.text : p.muted)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                            .onTapGesture {
                                if let ms = line.startMs { app.seek(ms) }
                            }
                            .id(i)
                    }
                }
                .padding()
            }
            .onAppear {
                if let current { proxy.scrollTo(current, anchor: .center) }
            }
            .onChange(of: current) { _, line in
                guard let line else { return }
                withAnimation { proxy.scrollTo(line, anchor: .center) }
            }
        }
    }
}

/// What Spotify has queued after the song playing; a song tapped plays the
/// queue from there.
struct QueueSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if let queued = app.queueSongs {
                    if queued.isEmpty {
                        Text("Nothing queued.").foregroundStyle(p.muted)
                    } else {
                        Section {
                            PositionReader { position in
                                let left = queued.reduce(0) { $0 + $1.durationMs }
                                    + max(0, (app.player.track?.durationMs ?? 0) - position)
                                Text(String(localized: "\(timeLeftText(left)) left"))
                                    .font(.footnote).foregroundStyle(p.muted)
                            }
                            Button("Save as playlist") { app.saveQueue(queued) }
                        }
                        Section("Next up") {
                            ForEach(Array(queued.enumerated()), id: \.offset) { i, song in
                                HStack(spacing: 12) {
                                    Cover(url: song.imageUrl, size: 44)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(verbatim: song.name).lineLimit(1)
                                        Text(verbatim: song.artists).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
                                    }
                                    Spacer()
                                }
                                .contentShape(Rectangle())
                                .onTapGesture {
                                    app.playList(queued, from: i)
                                    dismiss()
                                }
                            }
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .navigationTitle("Queue")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                }
            }
        }
        .task { app.loadQueue() }
    }
}

/// The account's Spotify Connect devices; one tapped plays there.
struct DevicesSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if let devices = app.devices {
                    if devices.isEmpty {
                        Text("No other devices found. Open Spotify on one first.").foregroundStyle(p.muted)
                    } else {
                        ForEach(Array(devices.enumerated()), id: \.offset) { _, device in
                            let active = device.bool("is_active")
                            let id = device.text("id")
                            Button {
                                app.playOn(id)
                                dismiss()
                            } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: deviceIcon(device.text("type")))
                                        .foregroundStyle(active ? p.accent : p.muted)
                                        .frame(width: 28)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(verbatim: device.text("name")).foregroundStyle(active ? p.accent : p.text)
                                        Text(verbatim: device.text("type")).font(.footnote).foregroundStyle(p.muted)
                                    }
                                }
                            }
                            .disabled(active || id.isEmpty)
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .navigationTitle("Devices")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                }
            }
        }
        .task { app.loadDevices() }
    }

    private func deviceIcon(_ type: String) -> String {
        switch type.lowercased() {
        case "smartphone": "iphone"
        case "computer": "laptopcomputer"
        case "tablet": "ipad"
        case "tv": "tv"
        default: "hifispeaker"
        }
    }
}

/// The cover large over a blurred copy of itself, with the song; the screen
/// stays on, and a tap closes it.
struct AmbientView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let track = app.player.track
        ZStack {
            Color.black.ignoresSafeArea()
            if let link = track?.artUrl.flatMap({ URL(string: $0) }) {
                Color.clear
                    .overlay {
                        AsyncImage(url: link) { image in
                            image.resizable().scaledToFill()
                        } placeholder: {
                            Color.black
                        }
                    }
                    .clipped()
                    .blur(radius: 48)
                    .opacity(0.55)
                    .ignoresSafeArea()
            }
            VStack(spacing: 16) {
                Cover(url: track?.artUrl, size: min(UIScreen.main.bounds.width - 64, 320))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                Text(verbatim: track?.title ?? "")
                    .font(.title2.bold())
                    .foregroundStyle(Color.white)
                    .multilineTextAlignment(.center)
                Text(verbatim: track?.artists ?? "")
                    .foregroundStyle(Color.white.opacity(0.8))
                    .multilineTextAlignment(.center)
            }
            .padding(32)
        }
        .contentShape(Rectangle())
        .onTapGesture { dismiss() }
        .statusBarHidden()
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }
}
