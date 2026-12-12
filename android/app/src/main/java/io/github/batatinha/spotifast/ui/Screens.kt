package io.github.batatinha.spotifast.ui

import androidx.compose.material.icons.filled.FilterList
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.FilterChip
import io.github.batatinha.spotifast.LengthFilter
import io.github.batatinha.spotifast.LibrarySort
import io.github.batatinha.spotifast.LibraryShow
import io.github.batatinha.spotifast.SongFilter
import io.github.batatinha.spotifast.songSorts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.batatinha.spotifast.Collection
import io.github.batatinha.spotifast.Song
import io.github.batatinha.spotifast.isLocal
import io.github.batatinha.spotifast.isOtherVersion
import io.github.batatinha.spotifast.longDuration
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsNone
import io.github.batatinha.spotifast.Tab
import io.github.batatinha.spotifast.StatsKind
import io.github.batatinha.spotifast.StatsPeriod
import io.github.batatinha.spotifast.ListeningStats
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult

const val REDIRECT_URI = "http://127.0.0.1:8989/login"

@Composable
fun SpotifastRoot(vm: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.error) {
        vm.error?.let {
            snackbar.showSnackbar(it)
            vm.error = null
        }
    }
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(vm.notice) {
        val notice = vm.notice ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(
            notice.text,
            actionLabel = if (notice.undo != null) undoLabel else null,
            duration = if (notice.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) vm.undo(notice)
        if (vm.notice?.id == notice.id) vm.notice = null
    }
    BackHandler(enabled = vm.showNowPlaying || vm.stack.isNotEmpty()) { vm.back() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      Box(Modifier.fillMaxSize()) {
        SpotifyAppSetupDialog(vm)
        CreditsDialog(vm)
        MarketDialogs(vm)
        when {
            !vm.status.webSignedIn -> SetupScreen(vm)
            vm.showNowPlaying -> NowPlayingScreen(vm)
            else -> MainScreen(vm, snackbar)
        }
        vm.busy?.let { BusyOverlay(it, onCancel = vm::cancelBusy) }
        if (!vm.status.webSignedIn || vm.showNowPlaying) {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
      }
    }
}

@Composable
private fun BusyOverlay(message: String, onCancel: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Scrim).clickable(enabled = true) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(message)
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}

// ----- Sign-in -----

@Composable
private fun SetupScreen(vm: AppViewModel) {
    var clientId by rememberSaveable { mutableStateOf(vm.status.clientId ?: "") }
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val start = {
        // The keyboard would cover the waiting overlay and its Cancel button.
        focus.clearFocus()
        vm.signIn(clientId)
    }
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(Green),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(36.dp)) }
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(
            stringResource(R.string.setup_tagline),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(colors = CardDefaults.cardColors(containerColor = Surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.setup_register_title), fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.setup_register_help),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(REDIRECT_URI, color = Green, modifier = Modifier.weight(1f))
                    TextButton(onClick = { clipboard.setText(AnnotatedString(REDIRECT_URI)) }) { Text(stringResource(R.string.copy)) }
                }
                Text(
                    stringResource(R.string.setup_same_client_id),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Text(stringResource(R.string.setup_paste_title), fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = clientId,
            onValueChange = { clientId = it.trim() },
            label = { Text(stringResource(R.string.client_id)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (clientId.length == 32) start() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { start() },
            enabled = clientId.length == 32,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(stringResource(R.string.sign_in)) }
    }
}

// ----- Main -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(vm: AppViewModel, snackbar: SnackbarHostState) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                MiniPlayer(vm)
                NavigationBar(containerColor = Surface) {
                    NavigationBarItem(
                        selected = vm.tab == Tab.Home && vm.stack.isEmpty(),
                        onClick = { vm.stack.clear(); vm.tab = Tab.Home },
                        icon = { Icon(Icons.Default.Home, null) },
                        label = { Text(stringResource(R.string.tab_home)) },
                    )
                    NavigationBarItem(
                        selected = vm.tab == Tab.Search && vm.stack.isEmpty(),
                        onClick = { vm.stack.clear(); vm.tab = Tab.Search },
                        icon = { Icon(Icons.Default.Search, null) },
                        label = { Text(stringResource(R.string.tab_search)) },
                    )
                    NavigationBarItem(
                        selected = vm.tab == Tab.Library && vm.stack.isEmpty(),
                        onClick = { vm.stack.clear(); vm.tab = Tab.Library },
                        icon = { Icon(Icons.Default.LibraryMusic, null) },
                        label = { Text(stringResource(R.string.tab_library)) },
                    )
                    NavigationBarItem(
                        selected = vm.tab == Tab.Stats && vm.stack.isEmpty(),
                        onClick = { vm.stack.clear(); vm.tab = Tab.Stats },
                        icon = { Icon(Icons.Default.BarChart, null) },
                        label = { Text(stringResource(R.string.tab_stats)) },
                    )
                }
            }
        },
    ) { padding ->
        AddToPlaylistSheet(vm)
        ContainingDialog(vm)
        Box(Modifier.padding(padding)) {
            val open = vm.stack.lastOrNull()
            when {
                open?.kind == Collection.Kind.Artist -> ArtistScreen(vm, open)
                open?.kind == Collection.Kind.Profile -> ProfileScreen(vm)
                open?.kind == Collection.Kind.Folder -> FolderScreen(vm, open)
                open?.kind == Collection.Kind.Virtual && open.id == "smart" -> SmartScreen(vm)
                open?.kind == Collection.Kind.Virtual && open.id == "releases" -> ReleasesFeedScreen(vm)
                open != null -> CollectionScreen(vm, open)
                vm.tab == Tab.Home -> HomeScreen(vm)
                vm.tab == Tab.Library -> LibraryScreen(vm)
                vm.tab == Tab.Stats -> StatsScreen(vm)
                else -> SearchScreen(vm)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(vm: AppViewModel) {
    var menu by remember { mutableStateOf(false) }
    var themes by remember { mutableStateOf(false) }
    var marketplace by remember { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(vm.libraryText.isNotEmpty()) }
    var creating by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirming by remember { mutableStateOf(false) }
    val importContext = LocalContext.current
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = importContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: ""
            vm.importPlaylist(uri, name)
        }
    }
    val exportLibrary = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportLibrary(uri)
    }
    if (themes) ThemeDialog(vm) { themes = false }
    if (marketplace) MarketplaceDialog(vm) { marketplace = false }
    if (creating) {
        PlaylistFormDialog(
            title = stringResource(R.string.new_playlist),
            confirm = stringResource(R.string.create),
            onDismiss = { creating = false },
        ) { name, description, public ->
            creating = false
            vm.createPlaylist(name, description, public) { vm.open(it) }
        }
    }
    val chosen = (vm.playlists + vm.albums + vm.shows).filter { it.uri in selected }
    if (confirming) {
        ConfirmRemoveDialog(chosen.size, onDismiss = { confirming = false }) {
            vm.removeFromLibrary(chosen)
            selected = emptySet()
        }
    }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    var filing by remember { mutableStateOf<List<String>?>(null) }
    filing?.let { uris -> FolderPickDialog(vm, uris) { filing = null; selected = emptySet() } }
    val readAudio = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE
    val askAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.open(vm.local)
    }
    val libraryContext = LocalContext.current
    val openLocal = {
        if (androidx.core.content.ContextCompat.checkSelfPermission(libraryContext, readAudio) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            vm.open(vm.local)
        } else {
            askAudio.launch(readAudio)
        }
    }
    Column {
        if (selected.isNotEmpty()) {
            SelectionBar(
                count = selected.size,
                onClose = { selected = emptySet() },
                onSelectAll = { selected = vm.library.map { it.uri }.toSet() },
            ) {
                val picked = (vm.library + vm.folders.map { it.asCollection() }).filter { it.uri in selected }.distinctBy { it.uri }
                IconButton(onClick = { vm.shuffleTogether(vm.expandFolders(picked)); selected = emptySet() }) {
                    Icon(Icons.Default.Shuffle, stringResource(R.string.shuffle_together))
                }
                if (picked.isNotEmpty() && picked.all { it.kind == Collection.Kind.Playlist }) {
                    IconButton(onClick = { filing = picked.map { it.uri } }) {
                        Icon(Icons.Default.CreateNewFolder, stringResource(R.string.move_to_folder))
                    }
                }
                if (chosen.isNotEmpty()) {
                    IconButton(onClick = { confirming = true }) {
                        Icon(Icons.Default.Delete, stringResource(R.string.remove_from_library))
                    }
                }
            }
        } else TopAppBar(
            title = { Text(stringResource(R.string.your_library), fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = vm::openProfile) {
                    val picture = vm.userImage
                    if (picture != null) {
                        AsyncImage(
                            picture,
                            stringResource(R.string.your_profile),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(30.dp).clip(CircleShape),
                        )
                    } else {
                        Icon(Icons.Default.AccountCircle, stringResource(R.string.your_profile))
                    }
                }
                IconButton(onClick = { creating = true }) { Icon(Icons.Default.Add, stringResource(R.string.new_playlist)) }
                IconButton(onClick = {
                    filtering = !filtering
                    if (!filtering) vm.libraryText = ""
                }) { Icon(Icons.Default.Search, stringResource(R.string.filter_library)) }
                IconButton(onClick = { menu = true }) {
                    // A dot while a newer release waits in this menu.
                    BadgedBox(badge = { if (vm.update != null) Badge() }) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.more))
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    vm.update?.let { update ->
                        val progress = vm.updateProgress
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (progress != null) stringResource(R.string.downloading_update, (progress * 100).toInt())
                                    else stringResource(R.string.update_to, update.version),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary) },
                            enabled = progress == null,
                            onClick = { menu = false; vm.installUpdate() },
                        )
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.refresh)) }, onClick = { menu = false; vm.refreshLibrary() })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.transfer_here)) },
                        onClick = { menu = false; vm.transfer() },
                    )
                    DropdownMenuItem(text = { Text(stringResource(R.string.theme)) }, onClick = { menu = false; themes = true })
                    DropdownMenuItem(text = { Text(stringResource(R.string.marketplace)) }, onClick = { menu = false; marketplace = true })
                    ExtensionLibraryItems(vm) { menu = false }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shuffle_library)) },
                        onClick = { menu = false; vm.shuffleTogether(emptyList()) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.new_folder)) },
                        onClick = { menu = false; filing = emptyList() },
                    )
                    CheckItem(R.string.play_through_spotify_app, vm.spotifyAppMode) { menu = false; vm.chooseSpotifyAppMode(it) }
                    CheckItem(R.string.private_listening, vm.privateListening) { menu = false; vm.choosePrivateListening(it) }
                    CheckItem(R.string.hide_talk, vm.hideTalk) { menu = false; vm.chooseHideTalk(it) }
                    CheckItem(R.string.skip_explicit, vm.skipExplicit) { menu = false; vm.chooseSkipExplicit(it) }
                    CheckItem(R.string.only_explicit_edition, vm.onlyExplicitEdition) { menu = false; vm.chooseOnlyExplicitEdition(it) }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.import_playlist)) },
                        onClick = { menu = false; importFile.launch(arrayOf("*/*")) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.export_library)) },
                        onClick = { menu = false; exportLibrary.launch("spotifast-library.json") },
                    )
                    if (vm.update == null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.check_for_updates)) },
                            onClick = { menu = false; vm.checkForUpdate(manual = true) },
                        )
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.sign_out)) }, onClick = { menu = false; vm.signOut() })
                }
            },
        )
        if (filtering) {
            FilterField(vm.libraryText, stringResource(R.string.filter_library_hint)) { vm.libraryText = it }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Whose: one select, since only one applies at a time.
            val owners = listOf(LibraryShow.All, LibraryShow.Mine, LibraryShow.BySpotify)
            val owner = vm.libraryShow.takeIf { it in owners } ?: LibraryShow.All
            SelectChip(
                label = stringResource(owner.label),
                active = owner != LibraryShow.All,
                options = owners.map { stringResource(it.label) },
                selected = owners.indexOf(owner),
                footer = { CheckItem(R.string.special_playlists, vm.showSpecial) { vm.chooseShowSpecial(it) } },
            ) { vm.libraryShow = owners[it] }
            listOf(LibraryShow.Playlists, LibraryShow.Albums, LibraryShow.Podcasts)
                .filter { !(vm.hideTalk && it == LibraryShow.Podcasts) }
                .forEach { show ->
                    FilterChip(
                        selected = vm.libraryShow == show,
                        onClick = { vm.libraryShow = if (vm.libraryShow == show) LibraryShow.All else show },
                        label = { Text(stringResource(show.label)) },
                    )
                }
            if (vm.libraryShow == LibraryShow.Albums) AlbumFilters(vm)
        }
        if (vm.privateListening) {
            Text(
                stringResource(R.string.private_listening_on),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        SortRow(vm.librarySort, LibrarySort.entries, { it.label }, vm::sortLibrary)
        if (vm.libraryLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val shown = vm.library
        val likedName = stringResource(R.string.liked_songs)
        val showLiked = (vm.libraryShow == LibraryShow.All || vm.libraryShow == LibraryShow.Playlists) &&
            (vm.libraryText.isBlank() || likedName.lowercase().contains(vm.libraryText.trim().lowercase()))
        LazyColumn(Modifier.fillMaxSize()) {
            if (!vm.status.playbackSignedIn && !vm.spotifyAppMode) {
                item { PlaybackSetupCard(vm) }
            }
            if (showLiked) item { CollectionRow(vm.liked) { vm.open(vm.liked) } }
            // The lists the app makes on the phone, which the Tudo select can hide.
            val showSpecial = showLiked && vm.showSpecial
            if (showSpecial) item { CollectionRow(vm.local) { openLocal() } }
            if (showSpecial && vm.libraryText.isBlank()) {
                listOf(vm.smartPage, vm.releasesFeed, vm.orphans, vm.history).forEach { page ->
                    item(key = page.uri) { CollectionRow(page) { vm.open(page) } }
                }
            }
            itemsIndexed(shown, key = { i, _ -> "c$i" }) { _, it ->
                val on = it.uri in selected
                CollectionRow(
                    it,
                    selected = on,
                    onLongClick = { selected = if (on) selected - it.uri else selected + it.uri },
                ) {
                    if (selected.isNotEmpty()) {
                        selected = if (on) selected - it.uri else selected + it.uri
                    } else {
                        vm.open(it)
                    }
                }
            }
            if (shown.isEmpty() && !vm.libraryLoading) {
                item { EmptyNote(stringResource(R.string.nothing_matches)) }
            }
        }
    }
}

/** Also on Home: a note there said to approve playback in the browser, with nothing to tap. */
@Composable
internal fun PlaybackSetupCard(vm: AppViewModel) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Surface),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.playback_setup_title), fontWeight = FontWeight.SemiBold)
            // A Free account can't use this phone's player, so the Spotify app comes first.
            val free = vm.accountProduct != null && vm.accountProduct != "premium"
            Text(
                stringResource(if (free) R.string.playback_free_text else R.string.playback_setup_text),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (free) {
                Button(onClick = { vm.chooseSpotifyAppMode(true) }) { Text(stringResource(R.string.playback_free_button)) }
            } else {
                Button(onClick = vm::setUpPlayback) { Text(stringResource(R.string.playback_setup_button)) }
                TextButton(onClick = { vm.chooseSpotifyAppMode(true) }) { Text(stringResource(R.string.playback_free_button)) }
            }
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** A drawn cover: two colours and an icon, for the lists the app makes. */
internal class CoverArt(val from: Color, val to: Color, val icon: ImageVector)

private val likedArt = CoverArt(Color(0xFF4A2BD8), Color(0xFF9AC7C2), Icons.Default.Favorite)

/** The drawn cover of Liked Songs and the lists made on the phone; none for the rest. */
internal fun Collection.coverArt(): CoverArt? = when {
    kind == Collection.Kind.Liked -> likedArt
    kind == Collection.Kind.Local -> CoverArt(Color(0xFF0F7B6C), Color(0xFF7FD1AE), Icons.Default.PhoneAndroid)
    kind != Collection.Kind.Virtual -> null
    id == "history" -> CoverArt(Color(0xFF1E3A8A), Color(0xFF60A5FA), Icons.Default.History)
    id == "orphans" -> CoverArt(Color(0xFF9D174D), Color(0xFFF9A8D4), Icons.Default.HeartBroken)
    id == "releases" -> CoverArt(Color(0xFFB45309), Color(0xFFFCD34D), Icons.Default.NewReleases)
    id == "smart" -> CoverArt(Color(0xFF6D28D9), Color(0xFFC4B5FD), Icons.Default.AutoAwesome)
    else -> null
}

@Composable
internal fun Cover(
    url: String?,
    size: Dp,
    round: Boolean = false,
    liked: Boolean = false,
    art: CoverArt? = if (liked) likedArt else null,
    seed: String? = null,
) {
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    // A song with no picture of its own (most files on the phone) gets
    // colours and a letter from its album, the same for the whole album.
    val ownFile = url == null || url.startsWith("content:")
    val drawn = art ?: seed?.takeIf { ownFile && it.isNotBlank() }?.let(::seededArt)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(
                if (drawn != null) {
                    Brush.linearGradient(listOf(drawn.from, drawn.to), start = Offset.Zero, end = Offset.Infinite)
                } else {
                    Brush.linearGradient(listOf(Surface, Surface))
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            art != null && url == null -> {
                // The icon twice: large, tilted and faint in a corner for
                // depth, and sharp in the middle on a soft disc.
                Icon(
                    art.icon,
                    null,
                    tint = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier
                        .size(size * 0.7f)
                        .align(Alignment.BottomEnd)
                        .offset(x = size * 0.12f, y = size * 0.12f)
                        .rotate(-18f),
                )
                Box(
                    Modifier.size(size * 0.56f).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(art.icon, null, tint = Color.White, modifier = Modifier.size(size * 0.34f))
                }
            }
            drawn != null && art == null -> {
                val letter = seed!!.trim().first { it.isLetterOrDigit() || !it.isWhitespace() }.uppercase()
                Text(
                    letter,
                    color = Color.White.copy(alpha = 0.92f),
                    fontWeight = FontWeight.Bold,
                    fontSize = with(LocalDensity.current) { (size * 0.46f).toSp() },
                )
            }
            url == null -> Icon(Icons.Default.MusicNote, null, tint = Muted, modifier = Modifier.size(size * 0.45f))
        }
        // Over the drawn cover: a file's own picture hides it once loaded,
        // and leaves it showing when there is none.
        if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Two colours picked from [seed], so one album always gets the same. */
private fun seededArt(seed: String): CoverArt {
    val hue = ((seed.trim().lowercase().hashCode() % 360) + 360) % 360f
    return CoverArt(
        Color.hsv(hue, 0.55f, 0.45f),
        Color.hsv((hue + 40f) % 360f, 0.45f, 0.75f),
        Icons.Default.MusicNote,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CollectionRow(
    collection: Collection,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(
            collection.imageUrl,
            56.dp,
            round = collection.kind == Collection.Kind.Artist,
            art = collection.coverArt(),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(collection.title(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                collection.subtitleText(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** The bar shown instead of the title while rows are selected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    actions: @Composable () -> Unit,
) {
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.selected_count, count, count)) },
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.close)) } },
        actions = {
            IconButton(onClick = onSelectAll) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all)) }
            actions()
        },
    )
}

/** The collection's name; Liked Songs is named in the phone's language. */
@Composable
private fun Collection.title(): String =
    if (kind == Collection.Kind.Liked) stringResource(R.string.liked_songs) else name

/** The line under a collection's name; artists and Liked Songs are described in the phone's language. */
@Composable
private fun Collection.subtitleText(): String = when (kind) {
    Collection.Kind.Liked -> stringResource(R.string.liked_songs_subtitle)
    Collection.Kind.Artist -> stringResource(R.string.artist)
    Collection.Kind.Profile -> ""
    Collection.Kind.Show -> subtitle
    Collection.Kind.Local -> stringResource(R.string.on_this_phone_subtitle)
    Collection.Kind.Folder -> pluralStringResource(R.plurals.playlist_count, total, total)
    Collection.Kind.Virtual -> stringResource(
        when (id) {
            "smart" -> R.string.smart_subtitle
            "releases" -> R.string.new_releases_subtitle
            "orphans" -> R.string.liked_not_in_playlists_subtitle
            else -> R.string.history_subtitle
        },
    )
    else -> subtitle
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongRow(
    song: Song,
    current: Boolean,
    onClick: () -> Unit,
    onQueue: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    removeLabel: Int = R.string.remove_from_playlist,
    selected: Boolean = false,
    selecting: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    blocked: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    moreItems: @Composable (close: () -> Unit) -> Unit = {},
    detail: String? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
            .combinedClickable(enabled = song.playable || selecting, onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(song.imageUrl, 48.dp, seed = song.album.ifBlank { song.name })
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.name,
                color = when {
                    current -> Green
                    !song.playable || blocked -> Muted
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(song.artists.ifEmpty { null }, detail).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onMoveUp != null || onMoveDown != null) {
            IconButton(onClick = { onMoveUp?.invoke() }, enabled = onMoveUp != null) {
                Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.move_up))
            }
            IconButton(onClick = { onMoveDown?.invoke() }, enabled = onMoveDown != null) {
                Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.move_down))
            }
        } else if (selecting) {
            Icon(
                if (selected) Icons.Default.CheckCircle else Icons.Default.Add,
                null,
                tint = if (selected) MaterialTheme.colorScheme.primary else Muted,
                modifier = Modifier.padding(12.dp),
            )
        } else Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more), tint = Muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.add_to_queue)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                    onClick = { menu = false; onQueue() },
                )
                if (onAddToPlaylist != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.add_to_playlist)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                        onClick = { menu = false; onAddToPlaylist() },
                    )
                }
                if (onRemove != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(removeLabel)) },
                        leadingIcon = { Icon(Icons.Default.Delete, null) },
                        onClick = { menu = false; onRemove() },
                    )
                }
                moreItems { menu = false }
            }
        }
    }
}

/** A song's place in its list, which tells repeated copies apart. */
private fun Song.key() = "$order:$uri"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionScreen(vm: AppViewModel, collection: Collection) {
    val all = vm.songs[collection.uri]
    // Sorting thousands of songs is kept for when the songs, the sort or
    // the filter change, not redone on every recomposition.
    val arranged = remember(collection.uri) { derivedStateOf { vm.shownSongs(collection) } }
    val songs = arranged.value
    // Only a change of song redraws the list, not every player update.
    val playing by remember { derivedStateOf { vm.player.track?.uri } }
    var filtering by rememberSaveable(collection.uri) { mutableStateOf(false) }
    var selected by remember(collection.uri) { mutableStateOf(setOf<String>()) }
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var reordering by remember(collection.uri) { mutableStateOf(false) }
    var savingOrder by remember { mutableStateOf(false) }
    var editingLocal by remember { mutableStateOf<Song?>(null) }
    var rating by remember { mutableStateOf(false) }
    if (rating) RateDialog(vm, collection.uri, collection.name) { rating = false }
    editingLocal?.let { song -> LocalSongDialog(vm, song) { editingLocal = null } }
    val context = LocalContext.current
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportCsv(collection, uri)
    }
    val owned = collection.ownedBy(vm.me)
    val editable = collection.editableBy(vm.me)
    val removeLabel = if (collection.kind == Collection.Kind.Liked) R.string.remove_from_liked else R.string.remove_from_playlist
    val inLibrary = collection.kind == Collection.Kind.Playlist && vm.playlists.any { it.uri == collection.uri } ||
        collection.kind == Collection.Kind.Album && vm.albums.any { it.uri == collection.uri } ||
        collection.kind == Collection.Kind.Show && vm.shows.any { it.uri == collection.uri }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setCover(collection, uri)
    }
    if (editing) {
        PlaylistFormDialog(
            title = stringResource(R.string.edit_playlist),
            confirm = stringResource(R.string.save),
            name = collection.name,
            description = collection.description,
            public = collection.public == true,
            onCover = {
                editing = false
                pickCover.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDismiss = { editing = false },
        ) { name, description, public ->
            editing = false
            vm.editPlaylist(collection, name, description, public)
        }
    }
    if (confirming) {
        ConfirmRemoveDialog(1, onDismiss = { confirming = false }) { vm.removeFromLibrary(listOf(collection)) }
    }
    if (savingOrder) {
        AlertDialog(
            onDismissRequest = { savingOrder = false },
            title = { Text(stringResource(R.string.save_order)) },
            text = { Text(stringResource(R.string.save_order_text)) },
            confirmButton = {
                TextButton(onClick = { savingOrder = false; vm.saveOrder(collection, songs.orEmpty()) }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { savingOrder = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    BackHandler(enabled = reordering) { reordering = false }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    val chosen = all.orEmpty().filter { it.key() in selected }
    Column {
        if (selected.isNotEmpty()) {
            SelectionBar(
                count = selected.size,
                onClose = { selected = emptySet() },
                onSelectAll = { selected = songs.orEmpty().map { it.key() }.toSet() },
            ) {
                if (collection.kind != Collection.Kind.Local) {
                    IconButton(onClick = { vm.adding = chosen.map { it.uri }; selected = emptySet() }) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.add_to_playlist))
                    }
                    IconButton(onClick = { chosen.forEach(vm::queue); selected = emptySet() }) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.add_to_queue))
                    }
                }
                if (editable) {
                    IconButton(onClick = { vm.removeSongs(collection, chosen); selected = emptySet() }) {
                        Icon(Icons.Default.Delete, stringResource(removeLabel))
                    }
                }
            }
        } else if (reordering) {
            TopAppBar(
                title = { Text(stringResource(R.string.reorder)) },
                navigationIcon = {
                    IconButton(onClick = { reordering = false }) { Icon(Icons.Default.Check, stringResource(R.string.done)) }
                },
            )
        } else TopAppBar(
            title = { Text(collection.title(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            },
            actions = {
                IconButton(onClick = {
                    filtering = !filtering
                    if (!filtering) vm.songFilter = vm.songFilter.copy(text = "")
                }) { Icon(Icons.Default.Search, stringResource(R.string.filter_songs)) }
                if (collection.kind != Collection.Kind.Artist && collection.kind != Collection.Kind.Local) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.add_to_other_playlist)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                                enabled = !all.isNullOrEmpty() && collection.uri !in vm.songsLoading,
                                onClick = { menu = false; vm.adding = all.orEmpty().map { it.uri } },
                            )
                            val ordered = vm.songSort == io.github.batatinha.spotifast.SongSort.Default && !vm.songFilter.active
                            if (editable && collection.kind == Collection.Kind.Playlist && ordered) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.reorder)) },
                                    leadingIcon = { Icon(Icons.Default.SwapVert, null) },
                                    enabled = !all.isNullOrEmpty() && collection.uri !in vm.songsLoading,
                                    onClick = { menu = false; reordering = true },
                                )
                            }
                            if (editable && collection.kind == Collection.Kind.Playlist &&
                                vm.songSort != io.github.batatinha.spotifast.SongSort.Default && !vm.songFilter.active
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.save_order)) },
                                    leadingIcon = { Icon(Icons.Default.Save, null) },
                                    enabled = collection.uri !in vm.songsLoading,
                                    onClick = { menu = false; savingOrder = true },
                                )
                            }
                            if (collection.kind == Collection.Kind.Playlist || collection.kind == Collection.Kind.Album) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.start_radio)) },
                                    leadingIcon = { Icon(Icons.Default.Radio, null) },
                                    onClick = { menu = false; vm.startRadio(collection.uri) },
                                )
                            }
                            if (collection.kind == Collection.Kind.Album && !inLibrary) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.save_to_library)) },
                                    leadingIcon = { Icon(Icons.Default.LibraryAdd, null) },
                                    onClick = { menu = false; vm.saveAlbum(collection, true) },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.shuffle_by_genre)) },
                                leadingIcon = { Icon(Icons.Default.Shuffle, null) },
                                enabled = !songs.isNullOrEmpty(),
                                onClick = { menu = false; vm.playByGenre(songs.orEmpty()) },
                            )
                            if (collection.uri !in vm.songsLoading) ExtensionPlaylistItems(vm, collection, all.orEmpty()) { menu = false }
                            if (collection.kind == Collection.Kind.Playlist && !owned) {
                                val ringing = collection.id in vm.watchedPlaylists
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (ringing) R.string.playlist_bell_off else R.string.playlist_bell_on)) },
                                    leadingIcon = { Icon(if (ringing) Icons.Default.Notifications else Icons.Default.NotificationsNone, null) },
                                    onClick = { menu = false; vm.watchPlaylist(collection, !ringing) },
                                )
                            }
                            if (editable && collection.kind == Collection.Kind.Playlist) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.remove_duplicates)) },
                                    leadingIcon = { Icon(Icons.Default.FilterList, null) },
                                    enabled = !all.isNullOrEmpty() && collection.uri !in vm.songsLoading,
                                    onClick = { menu = false; vm.removeDuplicates(collection) },
                                )
                            }
                            if (collection.canLikeAll()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.like_all)) },
                                    leadingIcon = { Icon(Icons.Default.Favorite, null) },
                                    enabled = collection.uri !in vm.songsLoading,
                                    onClick = { menu = false; vm.likeAll(collection) },
                                )
                            }
                            if (collection.kind == Collection.Kind.Album) {
                                val later = vm.listenLater.any { it.uri == collection.uri }
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (later) R.string.remove_listen_later else R.string.add_listen_later)) },
                                    leadingIcon = { Icon(Icons.Default.Schedule, null) },
                                    onClick = { menu = false; vm.setListenLater(collection, !later) },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.rate_and_tag)) },
                                    leadingIcon = { Icon(Icons.Default.Star, null) },
                                    onClick = { menu = false; rating = true },
                                )
                            }
                            if (spotifyLink(collection.uri) != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.share)) },
                                    leadingIcon = { Icon(Icons.Default.Share, null) },
                                    onClick = { menu = false; share(context, collection.uri, collection.name) },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_csv)) },
                                leadingIcon = { Icon(Icons.Default.FileDownload, null) },
                                enabled = !all.isNullOrEmpty() && collection.uri !in vm.songsLoading,
                                onClick = { menu = false; exportCsv.launch("${collection.name.ifBlank { "songs" }}.csv") },
                            )
                            if (owned) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.edit_playlist)) },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = { menu = false; editing = true },
                                )
                            }
                            if (inLibrary) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (owned) R.string.delete_playlist else R.string.remove_from_library)) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    onClick = { menu = false; confirming = true },
                                )
                            }
                        }
                    }
                }
            },
        )
        if (filtering) {
            FilterField(vm.songFilter.text, stringResource(R.string.filter_songs_hint)) {
                vm.songFilter = vm.songFilter.copy(text = it)
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.clickable(enabled = owned) { editing = true }) {
                        Cover(
                            collection.imageUrl,
                            180.dp,
                            round = collection.kind == Collection.Kind.Artist,
                            art = collection.coverArt(),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(collection.title(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (collection.description.isNotBlank()) {
                        Text(
                            collection.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val visibility = when {
                        collection.kind != Collection.Kind.Playlist -> null
                        collection.collaborative -> stringResource(R.string.collaborative_playlist)
                        collection.public == true -> stringResource(R.string.public_playlist)
                        collection.public == false -> stringResource(R.string.private_playlist)
                        else -> null
                    }
                    Text(
                        listOfNotNull(collection.subtitleText().ifEmpty { null }, visibility).joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!all.isNullOrEmpty() && collection.uri !in vm.songsLoading) {
                        val total = all.sumOf { it.durationMs }
                        val at = all.indexOfFirst { it.uri == playing }
                        val left = if (at >= 0) all.drop(at).sumOf { it.durationMs } - vm.player.positionNow() else null
                        Text(
                            listOfNotNull(
                                durationText(total),
                                left?.takeIf { it > 0 }?.let { stringResource(R.string.time_left, durationText(it)) },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { vm.playShown(collection, songs.orEmpty(), null) }, enabled = !songs.isNullOrEmpty()) {
                            Icon(Icons.Default.PlayArrow, null)
                            Text(stringResource(R.string.play))
                        }
                        OutlinedButton(
                            onClick = { vm.playShuffled(songs.orEmpty()) },
                            enabled = !songs.isNullOrEmpty(),
                        ) {
                            Icon(Icons.Default.Shuffle, null)
                            Text(" " + stringResource(R.string.shuffle))
                        }
                    }
                }
            }
            if (all != null) {
                item { SongControls(vm, all, songs.orEmpty().size, vm.songsLoading[collection.uri]) }
            }
            if (songs == null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                itemsIndexed(songs, key = { i, _ -> "t$i" }) { index, song ->
                    val key = song.key()
                    val on = key in selected
                    val toggle = { selected = if (on) selected - key else selected + key }
                    SongRow(
                        song,
                        current = song.uri == playing,
                        onClick = { if (selected.isNotEmpty()) toggle() else vm.playShown(collection, songs, index) },
                        onQueue = { vm.queue(song) },
                        onAddToPlaylist = if (song.isLocal()) null else ({ vm.adding = listOf(song.uri) }),
                        onRemove = if (editable) ({ vm.removeSongs(collection, listOf(song)) }) else null,
                        removeLabel = removeLabel,
                        selected = on,
                        selecting = selected.isNotEmpty(),
                        onLongClick = toggle,
                        blocked = vm.blocklist.blocks(song),
                        onMoveUp = if (reordering && index > 0) ({ vm.moveSong(collection, index, index - 1) }) else null,
                        onMoveDown = if (reordering && index < songs.lastIndex) ({ vm.moveSong(collection, index, index + 1) }) else null,
                        moreItems = { close ->
                            if (collection.kind == Collection.Kind.Virtual && collection.id == "history") {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.remove_from_history)) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    onClick = { close(); vm.removeFromHistory(song) },
                                )
                            }
                            if (song.isLocal()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.edit_song_info)) },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = { close(); editingLocal = song },
                                )
                            }
                            SongMenuItems(vm, song, close)
                        },
                        detail = songDetail(vm, song),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(vm: AppViewModel) {
    val playing by remember { derivedStateOf { vm.player.track?.uri } }
    Column(Modifier.statusBarsPadding()) {
        OutlinedTextField(
            value = vm.query,
            onValueChange = vm::search,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) {
                    IconButton(onClick = { vm.search("") }) { Icon(Icons.Default.Close, stringResource(R.string.clear)) }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        SearchOptions(vm)
        if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        val r = vm.results.let { found ->
            if (!vm.searchHideVersions) found else found.copy(
                songs = found.songs.filterNot { isOtherVersion(it.name) || isOtherVersion(it.album) },
                albums = found.albums.filterNot { isOtherVersion(it.name) || it.group == "compilation" },
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (r.songs.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.songs)) }
                itemsIndexed(r.songs, key = { i, _ -> "s$i" }) { _, song ->
                    SongRow(
                        song,
                        song.uri == playing,
                        onClick = { vm.play(null, song) },
                        onQueue = { vm.queue(song) },
                        onAddToPlaylist = { vm.adding = listOf(song.uri) },
                        blocked = vm.blocklist.blocks(song),
                        moreItems = { close -> SongMenuItems(vm, song, close) },
                    )
                }
            }
            if (r.artists.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.artists)) }
                itemsIndexed(r.artists, key = { i, _ -> "r$i" }) { _, it -> CollectionRow(vm.look(it)) { vm.open(it) } }
            }
            if (r.albums.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.albums)) }
                itemsIndexed(r.albums, key = { i, _ -> "a$i" }) { _, it -> CollectionRow(it) { vm.open(it) } }
            }
            if (r.playlists.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.playlists)) }
                itemsIndexed(r.playlists, key = { i, _ -> "p$i" }) { _, it -> CollectionRow(it) { vm.open(it) } }
            }
        }
    }
}

// ----- Stats -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsScreen(vm: AppViewModel) {
    LaunchedEffect(vm.statsPeriod) { vm.loadStats() }
    val playing by remember { derivedStateOf { vm.player.track?.uri } }
    val period = vm.statsPeriod
    val stats = vm.stats[period]
    Column {
        TopAppBar(
            title = { Text(stringResource(R.string.your_stats), fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { vm.loadStats(force = true) }) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
            },
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PeriodSelect(period, vm::showStats)
            if (vm.statsKind == StatsKind.Songs && !stats?.songs.isNullOrEmpty()) {
                TextButton(onClick = vm::saveTopAsPlaylist) { Text(stringResource(R.string.save_as_playlist)) }
            }
            StatsKind.entries.forEach { kind ->
                FilterChip(selected = kind == vm.statsKind, onClick = { vm.statsKind = kind }, label = { Text(stringResource(kind.label)) })
            }
        }
        if (vm.statsLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize()) {
            item { StatsNote(period, vm.statsKind, stats) }
            if (stats == null) return@LazyColumn
            when (vm.statsKind) {
                StatsKind.Artists -> itemsIndexed(stats.artists, key = { i, _ -> "a$i" }) { i, ranked ->
                    val artist = ranked.collection
                    RankedRow(
                        rank = i + 1,
                        imageUrl = artist.imageUrl,
                        round = true,
                        title = artist.name,
                        subtitle = playCount(ranked.plays) ?: stringResource(R.string.artist),
                        onClick = if (artist.id.isNotEmpty()) ({ vm.open(artist) }) else null,
                    )
                }
                StatsKind.Songs -> {
                    val songs = stats.songs.map { it.song }
                    itemsIndexed(stats.songs, key = { i, _ -> "s$i" }) { i, ranked ->
                        val song = ranked.song
                        RankedRow(
                            rank = i + 1,
                            imageUrl = song.imageUrl,
                            title = song.name,
                            subtitle = listOfNotNull(song.artists.ifEmpty { null }, playCount(ranked.plays)).joinToString(" · "),
                            current = song.uri == playing,
                            onClick = { vm.playRanked(songs, i) },
                            onQueue = { vm.queue(song) },
                        )
                    }
                }
                StatsKind.Albums -> itemsIndexed(stats.albums, key = { i, _ -> "l$i" }) { i, ranked ->
                    val album = ranked.collection
                    val detail = playCount(ranked.plays)
                        ?: pluralStringResource(R.plurals.top_songs_count, ranked.songs, ranked.songs)
                    RankedRow(
                        rank = i + 1,
                        imageUrl = album.imageUrl,
                        title = album.name,
                        subtitle = listOfNotNull(album.subtitle.ifEmpty { null }, detail).joinToString(" · "),
                        onClick = if (album.id.isNotEmpty()) ({ vm.open(album) }) else null,
                    )
                }
            }
            val empty = when (vm.statsKind) {
                StatsKind.Artists -> stats.artists.isEmpty()
                StatsKind.Songs -> stats.songs.isEmpty()
                StatsKind.Albums -> stats.albums.isEmpty()
            }
            if (empty && !vm.statsLoading) item { EmptyNote(stringResource(R.string.stats_empty)) }
        }
    }
}

@Composable
private fun playCount(plays: Int?): String? = plays?.let { pluralStringResource(R.plurals.play_count, it, it) }

/** The period picked from a menu, so the kinds of ranking keep the row. */
@Composable
private fun PeriodSelect(selected: StatsPeriod, onPick: (StatsPeriod) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            label = { Text(stringResource(selected.label)) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, stringResource(R.string.choose_period)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            StatsPeriod.entries.forEach { period ->
                DropdownMenuItem(
                    text = { Text(stringResource(period.label)) },
                    onClick = { open = false; onPick(period) },
                    trailingIcon = if (period == selected) ({ Icon(Icons.Default.Check, null) }) else null,
                )
            }
        }
    }
}

/** Where the period's numbers come from, and its totals when they are counted. */
@Composable
private fun StatsNote(period: StatsPeriod, kind: StatsKind, stats: ListeningStats?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val plays = stats?.plays
        val minutes = stats?.minutes
        if (plays != null && minutes != null) {
            Text(
                "${playCount(plays) ?: ""} · " + if (minutes >= 120) {
                    stringResource(R.string.duration_hours_minutes, minutes / 60, minutes % 60)
                } else {
                    stringResource(R.string.duration_minutes, minutes)
                },
                fontWeight = FontWeight.SemiBold,
            )
        }
        val source = when {
            period == StatsPeriod.Week ->
                stringResource(R.string.stats_source_week)
            kind == StatsKind.Albums ->
                stringResource(R.string.stats_source_albums)
            else -> stringResource(R.string.stats_source_spotify)
        }
        Text(source, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RankedRow(
    rank: Int,
    imageUrl: String?,
    title: String,
    subtitle: String,
    round: Boolean = false,
    current: Boolean = false,
    onClick: (() -> Unit)?,
    onQueue: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(start = 8.dp, end = if (onQueue == null) 16.dp else 0.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$rank",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.width(28.dp),
        )
        Spacer(Modifier.width(12.dp))
        Cover(imageUrl, 48.dp, round = round)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (current) Green else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onQueue != null) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more), tint = Muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.add_to_queue)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                        onClick = { menu = false; onQueue() },
                    )
                }
            }
        }
    }
}

// ----- Player -----

@Composable
private fun MiniPlayer(vm: AppViewModel) {
    val state = vm.player
    val track = state.track ?: return
    // Read only where the bar is drawn, so the clock ticking does not
    // recompose the whole mini player four times a second.
    val position = rememberPositionState(vm)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Raised)
            .clickable { vm.showNowPlaying = true },
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(track.artUrl, 40.dp, seed = track.album.ifBlank { track.title })
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(
                    track.artists,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = vm::toggle) {
                    Icon(if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(R.string.play_or_pause))
                }
            }
            IconButton(onClick = vm::next) { Icon(Icons.Default.SkipNext, stringResource(R.string.next)) }
        }
        LinearProgressIndicator(
            progress = {
                if (track.durationMs > 0) (position.value.toFloat() / track.durationMs).coerceIn(0f, 1f) else 0f
            },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            trackColor = Track,
        )
    }
}

@Composable
fun rememberPosition(vm: AppViewModel): Long = rememberPositionState(vm).value

/** The playing position, ticking while the music plays and still while it is paused. */
@Composable
fun rememberPositionState(vm: AppViewModel): androidx.compose.runtime.State<Long> {
    val now = remember { mutableStateOf(vm.player.positionNow()) }
    val state = vm.player
    LaunchedEffect(state) {
        now.value = state.positionNow()
        while (state.playing) {
            kotlinx.coroutines.delay(250)
            now.value = state.positionNow()
        }
    }
    return now
}

// ----- Sorting and filtering -----

@Composable
private fun FilterField(value: String, hint: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Close, stringResource(R.string.clear)) }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** The current sort, with a menu of [options]. */
@Composable
private fun <T> SortRow(current: T, options: List<T>, label: (T) -> Int, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp))
            Text("  " + stringResource(label(current)))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(label(option)),
                            color = if (option == current) Green else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = { open = false; onPick(option) },
                )
            }
        }
    }
}

@Composable
private fun SongControls(vm: AppViewModel, all: List<Song>, shownCount: Int, loading: Pair<Int, Int>?) {
    val filter = vm.songFilter
    var lengthMenu by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SortRow(vm.songSort, songSorts(all), { it.label }, vm::sortSongs)
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    loading != null -> stringResource(R.string.loading_songs, loading.first, loading.second)
                    filter.active -> stringResource(R.string.shown_of_total, shownCount, all.size)
                    else -> pluralStringResource(R.plurals.song_count, all.size, all.size)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 16.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box {
                FilterChip(
                    selected = filter.length != LengthFilter.Any,
                    onClick = { lengthMenu = true },
                    label = { Text(stringResource(filter.length.label)) },
                )
                DropdownMenu(expanded = lengthMenu, onDismissRequest = { lengthMenu = false }) {
                    LengthFilter.entries.forEach { length ->
                        DropdownMenuItem(
                            text = { Text(stringResource(length.label)) },
                            onClick = { lengthMenu = false; vm.songFilter = filter.copy(length = length) },
                        )
                    }
                }
            }
            if (all.any { it.explicit }) {
                FilterChip(
                    selected = filter.hideExplicit,
                    onClick = { vm.songFilter = filter.copy(hideExplicit = !filter.hideExplicit) },
                    label = { Text(stringResource(R.string.hide_explicit)) },
                )
            }
            FilterChip(
                selected = filter.neverHeard,
                onClick = { vm.refreshHeard(); vm.songFilter = filter.copy(neverHeard = !filter.neverHeard) },
                label = { Text(stringResource(R.string.never_heard)) },
            )
            Box {
                var starsMenu by remember { mutableStateOf(false) }
                FilterChip(
                    selected = filter.minStars > 0,
                    onClick = { starsMenu = true },
                    label = { Text(if (filter.minStars > 0) "★".repeat(filter.minStars) + "+" else stringResource(R.string.stars_filter)) },
                )
                DropdownMenu(expanded = starsMenu, onDismissRequest = { starsMenu = false }) {
                    (0..5).forEach { n ->
                        DropdownMenuItem(
                            text = { Text(if (n == 0) stringResource(R.string.any_stars) else "★".repeat(n) + "+") },
                            onClick = { starsMenu = false; vm.songFilter = filter.copy(minStars = n) },
                        )
                    }
                }
            }
            val tags = vm.allTags
            if (tags.isNotEmpty() || filter.tag.isNotBlank()) {
                Box {
                    var tagMenu by remember { mutableStateOf(false) }
                    FilterChip(
                        selected = filter.tag.isNotBlank(),
                        onClick = { tagMenu = true },
                        label = { Text(filter.tag.ifBlank { stringResource(R.string.tag) }) },
                    )
                    DropdownMenu(expanded = tagMenu, onDismissRequest = { tagMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.any_tag)) }, onClick = { tagMenu = false; vm.songFilter = filter.copy(tag = "") })
                        tags.forEach { tag ->
                            DropdownMenuItem(text = { Text(tag) }, onClick = { tagMenu = false; vm.songFilter = filter.copy(tag = tag) })
                        }
                    }
                }
            }
            if (filter.active) {
                TextButton(onClick = { vm.songFilter = SongFilter() }) { Text(stringResource(R.string.clear_filters)) }
            }
        }
        if (loading != null) {
            LinearProgressIndicator(
                progress = { loading.first.toFloat() / loading.second.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                trackColor = Track,
            )
        }
        if (shownCount == 0 && all.isNotEmpty()) EmptyNote(stringResource(R.string.no_songs_match))
    }
}

@Composable
internal fun EmptyNote(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

// ----- Theme -----

@Composable
private fun ThemeDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // The system file picker: no storage permission, and only the file chosen is read.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readNBytesCompat(CustomTheme.MAX_BYTES + 1)
                        String(bytes, Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            message = if (text == null) {
                context.getString(R.string.theme_unreadable_file)
            } else {
                vm.importTheme(text) ?: context.getString(R.string.theme_added)
            }
        }
    }
    val current = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.theme)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Appearance.entries.filter { it != Appearance.Custom }.forEach { appearance ->
                    ThemeChoice(stringResource(appearance.label), vm.appearance == appearance, onClick = { vm.setTheme(appearance, vm.accent) })
                }
                if (vm.customThemes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.your_themes), fontWeight = FontWeight.SemiBold)
                    vm.customThemes.forEach { theme ->
                        ThemeChoice(theme.name, vm.customTheme == theme, onClick = { vm.useCustomTheme(theme) }) {
                            IconButton(onClick = { vm.removeTheme(theme) }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.remove_theme, theme.name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (vm.appearance.takesAccent) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.accent_colour), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val dark = current.dark
                    Accent.entries.forEach { accent ->
                        val colour = if (dark) accent.dark else accent.light
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colour)
                                .clickable { vm.setTheme(vm.appearance, accent) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (vm.accent == accent) {
                                Icon(Icons.Default.Check, stringResource(accent.label), tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.make_your_own), fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.make_your_own_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) {
                        Text(stringResource(R.string.import_file))
                    }
                    OutlinedButton(onClick = {
                        val text = clipboard.getText()?.text
                        message = if (text.isNullOrBlank()) {
                            context.getString(R.string.clipboard_empty)
                        } else {
                            vm.importTheme(text) ?: context.getString(R.string.theme_added)
                        }
                    }) { Text(stringResource(R.string.paste)) }
                    OutlinedButton(onClick = {
                        val name = vm.customTheme?.name
                            ?: context.getString(R.string.my_theme_name, context.getString(vm.appearance.label))
                        clipboard.setText(AnnotatedString(current.toJson(name).toString(2)))
                        message = context.getString(R.string.theme_copied)
                    }) { Text(stringResource(R.string.copy)) }
                }
                message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun ThemeChoice(label: String, selected: Boolean, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

/** InputStream.readNBytes arrived in API 33; this caps the read the same way. */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
