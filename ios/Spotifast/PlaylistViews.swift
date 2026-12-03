import PhotosUI
import SwiftUI

// ----- Drawn covers -----

/// A drawn cover: the symbol twice, large, tilted and faint in a corner for
/// depth, and sharp in the middle on a soft disc.
struct DrawnCover: View {
    let art: CoverArt
    let size: CGFloat

    var body: some View {
        ZStack {
            LinearGradient(colors: [art.from, art.to], startPoint: .topLeading, endPoint: .bottomTrailing)
            Image(systemName: art.symbol)
                .resizable().scaledToFit()
                .foregroundStyle(Color.white.opacity(0.14))
                .frame(width: size * 0.7, height: size * 0.7)
                .rotationEffect(.degrees(-18))
                .offset(x: size * 0.27, y: size * 0.27)
            Circle().fill(Color.white.opacity(0.18)).frame(width: size * 0.56, height: size * 0.56)
            Image(systemName: art.symbol)
                .resizable().scaledToFit()
                .foregroundStyle(Color.white)
                .frame(width: size * 0.3, height: size * 0.3)
        }
    }
}

/// A song without a picture: colours and the first letter of its album.
struct LetterCover: View {
    let seed: String
    let size: CGFloat

    var body: some View {
        let art = CoverArt.seeded(seed)
        let letter = seed.trimmingCharacters(in: .whitespaces).first.map { String($0).uppercased() } ?? ""
        ZStack {
            LinearGradient(colors: [art.from, art.to], startPoint: .topLeading, endPoint: .bottomTrailing)
            Text(verbatim: letter)
                .font(.system(size: size * 0.46, weight: .bold))
                .foregroundStyle(Color.white.opacity(0.92))
        }
    }
}

// ----- Small parts -----

/// A field to narrow a list by name.
struct FindField: View {
    @Environment(\.palette) private var p
    let hint: LocalizedStringKey
    @Binding var text: String

    var body: some View {
        HStack {
            Image(systemName: "magnifyingglass").foregroundStyle(p.muted)
            TextField(hint, text: $text).autocorrectionDisabled()
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(p.muted) }
                    .buttonStyle(.plain)
            }
        }
        .padding(10)
        .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
    }
}

/// A song while songs are being chosen: a tick shows whether it is.
struct SelectableSongRow: View {
    @Environment(\.palette) private var p
    let song: Song
    let selected: Bool

    var body: some View {
        HStack(spacing: 12) {
            Cover(url: song.imageUrl, size: 48, seed: song.album.isEmpty ? song.name : song.album)
            VStack(alignment: .leading, spacing: 2) {
                Text(song.name).lineLimit(1)
                Text(song.artists).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
            }
            Spacer()
            Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                .font(.title3)
                .foregroundStyle(selected ? p.accent : p.muted)
        }
        .contentShape(Rectangle())
    }
}

/// A song while the playlist is put in order: buttons move it up and down.
struct ReorderRow: View {
    @Environment(\.palette) private var p
    let song: Song
    let canMoveUp: Bool
    let canMoveDown: Bool
    /// Moves the song by -1 (up) or 1 (down).
    let onMove: (Int) -> Void

    var body: some View {
        HStack(spacing: 12) {
            Cover(url: song.imageUrl, size: 48, seed: song.album.isEmpty ? song.name : song.album)
            VStack(alignment: .leading, spacing: 2) {
                Text(song.name).lineLimit(1)
                Text(song.artists).font(.footnote).foregroundStyle(p.muted).lineLimit(1)
            }
            Spacer()
            Button { onMove(-1) } label: { Image(systemName: "chevron.up").padding(8) }
                .buttonStyle(.borderless)
                .disabled(!canMoveUp)
                .accessibilityLabel("Move up")
            Button { onMove(1) } label: { Image(systemName: "chevron.down").padding(8) }
                .buttonStyle(.borderless)
                .disabled(!canMoveDown)
                .accessibilityLabel("Move down")
        }
    }
}

/// The message with an Undo button, over the bottom of the screen.
struct UndoBar: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p

    var body: some View {
        if let shown = app.undoNotice {
            VStack {
                Spacer()
                HStack(spacing: 16) {
                    Text(shown.text).lineLimit(2)
                    Spacer(minLength: 0)
                    Button("Undo") { app.runUndo() }
                        .fontWeight(.semibold)
                        .foregroundStyle(p.accent)
                }
                .padding(.horizontal, 18).padding(.vertical, 12)
                .background(p.raised, in: Capsule())
                .padding(.horizontal, 16)
                .padding(.bottom, 120)
            }
            .transition(.opacity)
        }
    }
}

// ----- New and edited playlists -----

/// The name, description and visibility of a playlist being made or
/// edited; with `allowsCover`, a new cover picked from the photos.
struct PlaylistFormSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let title: String
    let confirm: String
    var allowsCover = false
    let onSave: (_ name: String, _ description: String, _ isPublic: Bool, _ cover: Data?) -> Void

    @State private var name: String
    @State private var description: String
    @State private var isPublic: Bool
    @State private var photo: PhotosPickerItem?
    @State private var cover: Data?
    @State private var preparing = false

    init(title: String, confirm: String, name: String = "", description: String = "", isPublic: Bool = false,
         allowsCover: Bool = false, onSave: @escaping (_ name: String, _ description: String, _ isPublic: Bool, _ cover: Data?) -> Void) {
        self.title = title
        self.confirm = confirm
        self.allowsCover = allowsCover
        self.onSave = onSave
        _name = State(initialValue: name)
        _description = State(initialValue: description)
        _isPublic = State(initialValue: isPublic)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Name", text: $name)
                        .onChange(of: name) { _, value in
                            if value.count > 100 { name = String(value.prefix(100)) }
                        }
                    TextField("Description (optional)", text: $description, axis: .vertical)
                        .lineLimit(1...3)
                        .onChange(of: description) { _, value in
                            if value.count > 300 { description = String(value.prefix(300)) }
                        }
                }
                Section {
                    Toggle(isOn: $isPublic) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Public")
                            Text("Others can find it and see it on your profile.").font(.footnote).foregroundStyle(p.muted)
                        }
                    }
                }
                if allowsCover {
                    Section {
                        PhotosPicker(selection: $photo, matching: .images) {
                            Label("Change cover", systemImage: "photo")
                        }
                        if preparing {
                            ProgressView().frame(maxWidth: .infinity)
                        } else if let cover, let image = UIImage(data: cover) {
                            Image(uiImage: image)
                                .resizable().scaledToFill()
                                .frame(width: 120, height: 120)
                                .clipShape(RoundedRectangle(cornerRadius: 8))
                                .frame(maxWidth: .infinity)
                        }
                    }
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(confirm) {
                        onSave(name, description.replacingOccurrences(of: "\n", with: " "), isPublic, cover)
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || preparing)
                }
            }
            .onChange(of: photo) { _, item in
                guard let item else { return }
                preparing = true
                Task {
                    let data = try? await item.loadTransferable(type: Data.self)
                    let jpeg = await Task.detached { data.flatMap(playlistCoverJpeg) }.value
                    if jpeg == nil { app.error = String(localized: "That picture could not be read.") }
                    cover = jpeg
                    preparing = false
                }
            }
        }
    }
}

// ----- Adding songs to playlists -----

/// Presents the sheet that adds `app.adding` to playlists: over the main
/// screens when `inPlayer` is false, over Now Playing when it is true.
struct AddToPlaylistPresenter: ViewModifier {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    let inPlayer: Bool

    func body(content: Content) -> some View {
        content.sheet(item: Binding(
            get: { app.showNowPlaying == inPlayer ? app.adding : nil },
            set: { app.adding = $0 }
        )) { adding in
            AddToPlaylistSheet(songs: adding.songs)
                .environmentObject(app)
                .environment(\.palette, p)
                .tint(p.accent)
        }
    }
}

/// Where to add songs: Liked Songs and every playlist the account may
/// edit, several at once, or a new playlist made with them.
struct AddToPlaylistSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let songs: [Song]
    @State private var chosen: Set<String> = []
    @State private var find = ""
    @State private var creating = false

    var body: some View {
        let targets = [app.liked] + app.editablePlaylists
        let text = find.trimmingCharacters(in: .whitespaces).lowercased()
        let shown = targets.filter { text.isEmpty || $0.name.lowercased().contains(text) }
        NavigationStack {
            List {
                Section {
                    FindField(hint: "Find playlist", text: $find)
                    Button { creating = true } label: {
                        Label("New playlist", systemImage: "plus")
                    }
                    ForEach(Array(shown.enumerated()), id: \.offset) { _, target in
                        let on = chosen.contains(target.uri)
                        Button {
                            if on { chosen.remove(target.uri) } else { chosen.insert(target.uri) }
                        } label: {
                            HStack(spacing: 12) {
                                Cover(url: target.imageUrl, size: 52, art: target.coverArt)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(target.name).lineLimit(1).foregroundStyle(p.text)
                                    if target.kind != .liked {
                                        Text(target.total == 1 ? String(localized: "1 song") : String(localized: "\(target.total) songs"))
                                            .font(.footnote).foregroundStyle(p.muted)
                                    }
                                }
                                Spacer()
                                Image(systemName: on ? "checkmark.circle.fill" : "plus.circle")
                                    .font(.title3)
                                    .foregroundStyle(on ? p.accent : p.muted)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .navigationTitle(songs.count == 1 ? String(localized: "Add 1 song to") : String(localized: "Add \(songs.count) songs to"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") {
                        app.addToPlaylists(targets.filter { chosen.contains($0.uri) }, songs: songs)
                        dismiss()
                    }
                    .disabled(chosen.isEmpty)
                }
            }
            .sheet(isPresented: $creating) {
                PlaylistFormSheet(title: String(localized: "New playlist"), confirm: String(localized: "Create")) { name, description, isPublic, _ in
                    app.createPlaylist(name: name, description: description, isPublic: isPublic, uris: songs.map(\.uri)) { created in
                        app.showNotice(String(localized: "Added to \(created.name)."))
                    }
                    dismiss()
                }
                .environmentObject(app)
                .environment(\.palette, p)
            }
        }
    }
}

// ----- Folders -----

/// Playlists on their way into a folder; none to just make one.
struct FolderFiling: Identifiable {
    let id = UUID()
    let uris: [String]
}

/// Chooses a folder for playlists, or makes a new one with them.
struct FolderPickSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss
    let uris: [String]
    var onDone: () -> Void = {}
    @State private var name = ""

    var body: some View {
        NavigationStack {
            List {
                if !uris.isEmpty && !app.folders.isEmpty {
                    Section {
                        ForEach(app.folders) { folder in
                            Button {
                                app.moveToFolder(folder, playlists: uris)
                                onDone()
                                dismiss()
                            } label: {
                                Label(folder.name, systemImage: "folder").foregroundStyle(p.text)
                            }
                        }
                    }
                }
                Section {
                    TextField("New folder name", text: $name)
                        .onChange(of: name) { _, value in
                            if value.count > 60 { name = String(value.prefix(60)) }
                        }
                    Button("Create") {
                        app.createFolder(name, playlists: uris)
                        onDone()
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .navigationTitle(uris.isEmpty ? String(localized: "New folder") : String(localized: "Move to folder"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// A folder made on this phone: its playlists, which can be shuffled together.
struct FolderView: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    let collection: MusicList
    @State private var renaming = false
    @State private var newName = ""

    var body: some View {
        let folder = app.folder(of: collection)
        let lists = folder.map { app.folderPlaylists($0) } ?? []
        List {
            Section {
                VStack(spacing: 10) {
                    Cover(url: nil, size: 160, art: .folder)
                    Text(folder?.name ?? collection.name).font(.title2.bold()).multilineTextAlignment(.center)
                    Text("A folder on this phone only: Spotify does not let apps edit its folders.")
                        .font(.footnote).foregroundStyle(p.muted).multilineTextAlignment(.center)
                    Button { app.shuffleTogether(lists) } label: {
                        Label("Shuffle together", systemImage: "shuffle")
                    }
                    .buttonStyle(.bordered)
                    .disabled(lists.isEmpty)
                }
                .frame(maxWidth: .infinity)
                if lists.isEmpty {
                    Text("No playlists here yet. Select playlists in the library to move them in.").foregroundStyle(p.muted)
                }
                ForEach(Array(lists.enumerated()), id: \.offset) { _, playlist in
                    CollectionRow(collection: playlist)
                        .onTapGesture { app.open(playlist) }
                        .swipeActions {
                            if let folder {
                                Button("Remove from folder") { app.removeFromFolder(folder, playlist: playlist.uri) }
                            }
                        }
                        .contextMenu {
                            if let folder {
                                Button { app.removeFromFolder(folder, playlist: playlist.uri) } label: {
                                    Label("Remove from folder", systemImage: "folder.badge.minus")
                                }
                            }
                        }
                }
            }
            .listRowBackground(p.background)
            .listRowSeparator(.hidden)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(p.background)
        .navigationTitle(folder?.name ?? collection.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.background, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if let folder {
                    Menu {
                        Button {
                            newName = folder.name
                            renaming = true
                        } label: { Label("Rename folder", systemImage: "pencil") }
                        Button(role: .destructive) { app.deleteFolder(folder) } label: {
                            Label("Delete folder", systemImage: "trash")
                        }
                    } label: { Image(systemName: "ellipsis.circle") }
                }
            }
        }
        .alert("Rename folder", isPresented: $renaming) {
            TextField("Name", text: $newName)
            Button("Save") { if let folder { app.renameFolder(folder, name: newName) } }
            Button("Cancel", role: .cancel) {}
        }
    }
}

// ----- Blocked songs and artists -----

private struct BlockedEntry: Identifiable {
    let uri: String
    let name: String
    var id: String { uri }
}

/// The songs and artists that never play, each with Unblock.
struct BlockedSheet: View {
    @EnvironmentObject var app: AppModel
    @Environment(\.palette) private var p
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let entries = app.blocked.map { BlockedEntry(uri: $0.key, name: $0.value) }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        NavigationStack {
            List {
                if entries.isEmpty {
                    Text("Nothing blocked.").foregroundStyle(p.muted)
                }
                ForEach(entries) { entry in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(entry.name).lineLimit(1)
                            Text(entry.uri.hasPrefix("spotify:artist:") ? String(localized: "Artist") : String(localized: "Song"))
                                .font(.footnote).foregroundStyle(p.muted)
                        }
                        Spacer()
                        Button("Unblock") { app.unblock(entry.uri) }
                            .buttonStyle(.bordered)
                    }
                }
            }
            .navigationTitle("Blocked")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}
