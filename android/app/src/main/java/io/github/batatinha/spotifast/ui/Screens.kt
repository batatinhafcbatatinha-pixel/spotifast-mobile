package io.github.batatinha.spotifast.ui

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
import io.github.batatinha.spotifast.Collection
import io.github.batatinha.spotifast.Song
import io.github.batatinha.spotifast.Tab
import io.github.batatinha.spotifast.StatsKind
import io.github.batatinha.spotifast.StatsPeriod
import io.github.batatinha.spotifast.ListeningStats
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AssistChip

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
    BackHandler(enabled = vm.showNowPlaying || vm.stack.isNotEmpty()) { vm.back() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      Box(Modifier.fillMaxSize()) {
        when {
            !vm.status.webSignedIn -> SetupScreen(vm)
            vm.showNowPlaying -> NowPlayingScreen(vm)
            else -> MainScreen(vm, snackbar)
        }
        vm.busy?.let { BusyOverlay(it, onCancel = vm::cancelLogin) }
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
            TextButton(onClick = onCancel) { Text("Cancel") }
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
        Text("Spotifast", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(
            "Spotify, light and fast. Playback needs Spotify Premium.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(colors = CardDefaults.cardColors(containerColor = Surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Register Spotifast with Spotify", fontWeight = FontWeight.SemiBold)
                Text(
                    "In the Spotify developer dashboard (developer.spotify.com/dashboard), " +
                        "choose Create app, tick Web API, and add this redirect URI:",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(REDIRECT_URI, color = Green, modifier = Modifier.weight(1f))
                    TextButton(onClick = { clipboard.setText(AnnotatedString(REDIRECT_URI)) }) { Text("Copy") }
                }
                Text(
                    "Already use Spotifast on a computer? The same Client ID works here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Text("2. Paste the Client ID", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = clientId,
            onValueChange = { clientId = it.trim() },
            label = { Text("Client ID") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (clientId.length == 32) start() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { start() },
            enabled = clientId.length == 32,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Sign in with Spotify") }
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
                        selected = vm.tab == Tab.Library && vm.stack.isEmpty(),
                        onClick = { vm.stack.clear(); vm.tab = Tab.Library },
                        icon = { Icon(Icons.Default.LibraryMusic, null) },
                        label = { Text("Library") },
                    )
                    NavigationBarItem(
                        selected = vm.tab == Tab.Search && vm.stack.isEmpty(),
                        onClick = { vm.stack.clear(); vm.tab = Tab.Search },
                        icon = { Icon(Icons.Default.Search, null) },
                        label = { Text("Search") },
                    )
                    NavigationBarItem(
                        selected = vm.tab == Tab.Stats && vm.stack.isEmpty(),
                        onClick = { vm.stack.clear(); vm.tab = Tab.Stats },
                        icon = { Icon(Icons.Default.BarChart, null) },
                        label = { Text("Stats") },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val open = vm.stack.lastOrNull()
            when {
                open != null -> CollectionScreen(vm, open)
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
    var filtering by rememberSaveable { mutableStateOf(vm.libraryText.isNotEmpty()) }
    if (themes) ThemeDialog(vm) { themes = false }
    Column {
        TopAppBar(
            title = { Text("Your Library", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = {
                    filtering = !filtering
                    if (!filtering) vm.libraryText = ""
                }) { Icon(Icons.Default.Search, "Filter the library") }
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Refresh") }, onClick = { menu = false; vm.loadLibrary() })
                    DropdownMenuItem(
                        text = { Text("Play what's on my other device here") },
                        onClick = { menu = false; vm.transfer() },
                    )
                    DropdownMenuItem(text = { Text("Theme") }, onClick = { menu = false; themes = true })
                    DropdownMenuItem(text = { Text("Sign out") }, onClick = { menu = false; vm.signOut() })
                }
            },
        )
        if (filtering) {
            FilterField(vm.libraryText, "Filter playlists and albums") { vm.libraryText = it }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryShow.entries.forEach { show ->
                FilterChip(
                    selected = vm.libraryShow == show,
                    onClick = { vm.libraryShow = if (vm.libraryShow == show) LibraryShow.All else show },
                    label = { Text(show.label) },
                )
            }
        }
        SortRow(vm.librarySort.label, LibrarySort.entries, { it.label }, vm::sortLibrary)
        if (vm.libraryLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val shown = vm.library
        val showLiked = vm.libraryShow != LibraryShow.Albums && vm.libraryShow != LibraryShow.Mine &&
            (vm.libraryText.isBlank() || "liked songs".contains(vm.libraryText.trim().lowercase()))
        LazyColumn(Modifier.fillMaxSize()) {
            if (!vm.status.playbackSignedIn) {
                item { PlaybackSetupCard(vm) }
            }
            if (showLiked) item { CollectionRow(vm.liked) { vm.open(vm.liked) } }
            itemsIndexed(shown, key = { i, _ -> "c$i" }) { _, it -> CollectionRow(it) { vm.open(it) } }
            if (shown.isEmpty() && !vm.libraryLoading) {
                item { EmptyNote("Nothing matches.") }
            }
        }
    }
}

@Composable
private fun PlaybackSetupCard(vm: AppViewModel) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Surface),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Play music on this phone", fontWeight = FontWeight.SemiBold)
            Text(
                "Approve playback once in the browser. This phone then shows up in " +
                    "Spotify Connect as Spotifast.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = vm::setUpPlayback) { Text("Set up playback here") }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun Cover(url: String?, size: Dp, round: Boolean = false, liked: Boolean = false) {
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(
                if (liked) {
                    Brush.linearGradient(listOf(Color(0xFF4A2BD8), Color(0xFF9AC7C2)))
                } else {
                    Brush.linearGradient(listOf(Surface, Surface))
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                if (liked) Icons.Default.Favorite else Icons.Default.MusicNote,
                null,
                tint = if (liked) Color.White else Muted,
            )
        }
    }
}

@Composable
private fun CollectionRow(collection: Collection, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(
            collection.imageUrl,
            56.dp,
            round = collection.kind == Collection.Kind.Artist,
            liked = collection.kind == Collection.Kind.Liked,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(collection.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                collection.subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SongRow(song: Song, current: Boolean, onClick: () -> Unit, onQueue: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = song.playable, onClick = onClick)
            .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(song.imageUrl, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.name,
                color = when {
                    current -> Green
                    !song.playable -> Muted
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song.artists,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                    onClick = { menu = false; onQueue() },
                )
            }
        }
    }
}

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
    Column {
        TopAppBar(
            title = { Text(collection.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            },
            actions = {
                IconButton(onClick = {
                    filtering = !filtering
                    if (!filtering) vm.songFilter = vm.songFilter.copy(text = "")
                }) { Icon(Icons.Default.Search, "Filter the songs") }
            },
        )
        if (filtering) {
            FilterField(vm.songFilter.text, "Filter by title, artist or album") {
                vm.songFilter = vm.songFilter.copy(text = it)
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Cover(
                        collection.imageUrl,
                        180.dp,
                        round = collection.kind == Collection.Kind.Artist,
                        liked = collection.kind == Collection.Kind.Liked,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(collection.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(collection.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { vm.playShown(collection, songs.orEmpty(), null) }, enabled = !songs.isNullOrEmpty()) {
                            Icon(Icons.Default.PlayArrow, null)
                            Text("Play")
                        }
                        OutlinedButton(
                            onClick = { vm.playShown(collection, songs.orEmpty(), null, shuffle = true) },
                            enabled = !songs.isNullOrEmpty(),
                        ) {
                            Icon(Icons.Default.Shuffle, null)
                            Text(" Shuffle")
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
                    SongRow(
                        song,
                        current = song.uri == playing,
                        onClick = { vm.playShown(collection, songs, index) },
                        onQueue = { vm.queue(song) },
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
            placeholder = { Text("What do you want to listen to?") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) {
                    IconButton(onClick = { vm.search("") }) { Icon(Icons.Default.Close, "Clear") }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        val r = vm.results
        LazyColumn(Modifier.fillMaxSize()) {
            if (r.songs.isNotEmpty()) {
                item { SectionTitle("Songs") }
                itemsIndexed(r.songs, key = { i, _ -> "s$i" }) { _, song ->
                    SongRow(song, song.uri == playing, onClick = { vm.play(null, song) }, onQueue = { vm.queue(song) })
                }
            }
            if (r.artists.isNotEmpty()) {
                item { SectionTitle("Artists") }
                itemsIndexed(r.artists, key = { i, _ -> "r$i" }) { _, it -> CollectionRow(it) { vm.open(it) } }
            }
            if (r.albums.isNotEmpty()) {
                item { SectionTitle("Albums") }
                itemsIndexed(r.albums, key = { i, _ -> "a$i" }) { _, it -> CollectionRow(it) { vm.open(it) } }
            }
            if (r.playlists.isNotEmpty()) {
                item { SectionTitle("Playlists") }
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
            title = { Text("Your stats", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { vm.loadStats(force = true) }) { Icon(Icons.Default.Refresh, "Refresh") }
            },
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PeriodSelect(period, vm::showStats)
            StatsKind.entries.forEach { kind ->
                FilterChip(selected = kind == vm.statsKind, onClick = { vm.statsKind = kind }, label = { Text(kind.label) })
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
                        subtitle = playCount(ranked.plays) ?: "Artist",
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
                        ?: if (ranked.songs == 1) "1 of your top songs" else "${ranked.songs} of your top songs"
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
            if (empty && !vm.statsLoading) item { EmptyNote("Nothing played in this period yet.") }
        }
    }
}

private fun playCount(plays: Int?): String? = when (plays) {
    null -> null
    1 -> "1 play"
    else -> "$plays plays"
}

/** The period picked from a menu, so the kinds of ranking keep the row. */
@Composable
private fun PeriodSelect(selected: StatsPeriod, onPick: (StatsPeriod) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            label = { Text(selected.label) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, "Choose a period") },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            StatsPeriod.entries.forEach { period ->
                DropdownMenuItem(
                    text = { Text(period.label) },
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
                "${playCount(plays) ?: ""} · ${if (minutes >= 120) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"}",
                fontWeight = FontWeight.SemiBold,
            )
        }
        val source = when {
            period == StatsPeriod.Week ->
                "Counted from songs played in Spotifast on this phone, and the plays Spotify reports from your other devices. " +
                    "Spotify shows apps only its last 50, so open Spotifast now and then to keep them all."
            kind == StatsKind.Albums ->
                "Ranked from your top 50 songs: Spotify has no album ranking."
            else -> "Ranked by Spotify from your listening on all your devices."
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
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Add to queue") },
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
            Cover(track.artUrl, 40.dp)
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
                    Icon(if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause")
                }
            }
            IconButton(onClick = vm::next) { Icon(Icons.Default.SkipNext, "Next") }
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
                IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Close, "Clear") }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** The current sort, with a menu of [options]. */
@Composable
private fun <T> SortRow(current: String, options: List<T>, label: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp))
            Text("  " + current)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            label(option),
                            color = if (label(option) == current) Green else MaterialTheme.colorScheme.onSurface,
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
            SortRow(vm.songSort.label, songSorts(all), { it.label }, vm::sortSongs)
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    loading != null -> "Loading ${loading.first} of ${loading.second}…"
                    filter.active -> "$shownCount of ${all.size}"
                    else -> "${all.size} songs"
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
                    label = { Text(filter.length.label) },
                )
                DropdownMenu(expanded = lengthMenu, onDismissRequest = { lengthMenu = false }) {
                    LengthFilter.entries.forEach { length ->
                        DropdownMenuItem(
                            text = { Text(length.label) },
                            onClick = { lengthMenu = false; vm.songFilter = filter.copy(length = length) },
                        )
                    }
                }
            }
            if (all.any { it.explicit }) {
                FilterChip(
                    selected = filter.hideExplicit,
                    onClick = { vm.songFilter = filter.copy(hideExplicit = !filter.hideExplicit) },
                    label = { Text("Hide explicit") },
                )
            }
            if (filter.active) {
                TextButton(onClick = { vm.songFilter = SongFilter() }) { Text("Clear filters") }
            }
        }
        if (loading != null) {
            LinearProgressIndicator(
                progress = { loading.first.toFloat() / loading.second.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                trackColor = Track,
            )
        }
        if (shownCount == 0 && all.isNotEmpty()) EmptyNote("No songs match these filters.")
    }
}

@Composable
private fun EmptyNote(text: String) {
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
            message = if (text == null) "Could not read that file." else vm.importTheme(text) ?: "Theme added."
        }
    }
    val current = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Theme") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Appearance.entries.filter { it != Appearance.Custom }.forEach { appearance ->
                    ThemeChoice(appearance.label, vm.appearance == appearance, onClick = { vm.setTheme(appearance, vm.accent) })
                }
                if (vm.customThemes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Your themes", fontWeight = FontWeight.SemiBold)
                    vm.customThemes.forEach { theme ->
                        ThemeChoice(theme.name, vm.customTheme == theme, onClick = { vm.useCustomTheme(theme) }) {
                            IconButton(onClick = { vm.removeTheme(theme) }) {
                                Icon(Icons.Default.Delete, "Remove ${theme.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (vm.appearance.takesAccent) {
                Spacer(Modifier.height(12.dp))
                Text("Accent colour", fontWeight = FontWeight.SemiBold)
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
                                Icon(Icons.Default.Check, accent.label, tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
                }
                Spacer(Modifier.height(12.dp))
                Text("Make your own", fontWeight = FontWeight.SemiBold)
                Text(
                    "Import a theme file, paste one you copied, or copy this theme to start from it. THEMES.md on GitHub explains the format.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) {
                        Text("Import file")
                    }
                    OutlinedButton(onClick = {
                        val text = clipboard.getText()?.text
                        message = if (text.isNullOrBlank()) "The clipboard is empty." else vm.importTheme(text) ?: "Theme added."
                    }) { Text("Paste") }
                    OutlinedButton(onClick = {
                        val name = vm.customTheme?.name ?: "My ${vm.appearance.label}"
                        clipboard.setText(AnnotatedString(current.toJson(name).toString(2)))
                        message = "Copied this theme as JSON."
                    }) { Text("Copy") }
                }
                message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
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
