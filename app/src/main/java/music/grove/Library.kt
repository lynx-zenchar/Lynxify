@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
)

package music.grove

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.Icons.Filled
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import music.grove.Kind.*

@Composable
fun Art(api: Api, e: Entry, modifier: Modifier) {
    Box(
        modifier
            .aspectRatio(1f)
            .clip(if (e.kind == Artist) CircleShape else RoundedCornerShape(5.dp))
            .background(CardColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Filled.MusicNote, null, tint = Grey)
        if (e.art.isNotBlank())
            AsyncImage(
                api.art(e.art),
                null,
                LocalArtworkLoader.current,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
    }
}

@Composable
fun Label(s: String, color: Color = Color.White, size: Int = 16) {
    Text(
        s,
        color = color,
        fontSize = size.sp,
        fontWeight =
            when {
                size >= 22 -> FontWeight.Black
                size >= 16 -> FontWeight.SemiBold
                else -> FontWeight.Normal
            },
        letterSpacing = if (size >= 22) (-.65).sp else 0.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun Library(api: Api, p: Player, switch: (Account?) -> Unit, logout: () -> Unit) {
    val store = api.store!!
    var settings by remember { mutableStateOf(false) }
    var editPlaylist by remember { mutableStateOf("") }
    var nameEdit by remember { mutableStateOf("") }
    var storage by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Home", "Search", "Library")
    val icons = listOf(Filled.Home, Filled.Search, Filled.LibraryMusic)
    val filters =
        listOf("Albums", "Downloads", "History", "Artists", "Songs", "Favorites", "Playlists")
    var filter by remember { mutableStateOf(filters.first()) }
    var query by remember { mutableStateOf("") }
    var path by remember { mutableStateOf(listOf<Entry>()) }
    val page = path.lastOrNull()
    var rows by remember { mutableStateOf(listOf<Entry>()) }
    var shelves by remember { mutableStateOf(listOf<Pair<String, List<Entry>>>()) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var offset by remember { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Entry?>(null) }
    var add by remember { mutableStateOf<Entry?>(null) }
    var create by remember { mutableStateOf(false) }
    var signOut by remember { mutableStateOf(false) }
    var changed by remember { mutableIntStateOf(0) }
    val likes = remember { mutableStateMapOf<Pair<Kind, String>, Boolean>() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val list = rememberLazyListState()
    fun toast(s: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(s)
        }
    }
    DisposableEffect(p) {
        val listener =
            object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    changed++
                }

                override fun onPlayerError(error: PlaybackException) {
                    toast("Playback failed · check connection or format")
                }
            }
        p.addListener(listener)
        onDispose { p.removeListener(listener) }
    }
    val now = remember(changed) { p.currentMediaItem?.entry() }
    fun liked(e: Entry) = likes[e.kind to e.id] ?: e.liked
    fun mutate(message: String, work: () -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                offset = 0
                revision++
                toast(message)
            } catch (e: Exception) {
                toast("Could not save changes")
            }
        }
    }
    fun toggle(e: Entry) {
        val on = !liked(e)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api.favorite(e, on) }
                likes[e.kind to e.id] = on
                if (filter == "Favorites") revision++
            } catch (e: Exception) {
                toast("Could not update favorites")
            }
        }
    }
    fun play(songs: List<Entry>, index: Int) {
        p.setMediaItems(songs.map { it.media(api) }, index, 0L)
        p.prepare()
        p.play()
    }
    fun open(e: Entry) {
        if (e.kind == Song) {
            val tracks = rows.filter { it.kind == Song }
            play(tracks, tracks.indexOfFirst { it === e }.coerceAtLeast(0))
        } else {
            path = path + e
            offset = 0
        }
    }
    val home = page == null && tab == 0
    LaunchedEffect(tab, filter, query, page, revision, offset) {
        val start = offset
        if (start == 0) {
            rows = emptyList()
            shelves = emptyList()
        }
        busy = true
        failed = false
        more = false
        try {
            if (home) {
                for ((type, label) in
                    listOf(
                        "newest" to "Recently added",
                        "recent" to "Recently played",
                        "frequent" to "Heavy rotation",
                        "random" to "Rediscover",
                    )) {
                    val items =
                        withContext(Dispatchers.IO) {
                            store.cached("home:" + type) { api.albums(type, 0, 12) }
                        }
                    if (items.isNotEmpty()) shelves = shelves + (label to items)
                }
            } else {
                if (tab == 1 && page == null) delay(300)
                val result =
                    withContext(Dispatchers.IO) {
                        when {
                            page != null ->
                                store.cached(page.kind.name + ":" + page.id) { api.detail(page) }
                            tab == 1 ->
                                if (query.isBlank()) emptyList()
                                else
                                    try {
                                        api.search(query.trim(), start)
                                    } catch (ex: java.io.IOException) {
                                        store.localSearch(query, start)
                                    }
                            filter == "Downloads" || filter == "History" -> store.entries(filter)
                            else ->
                                store.cached("$filter:$start") {
                                    when (filter) {
                                        "Artists" -> api.artists()
                                        "Albums" -> api.albums("alphabeticalByName", start)
                                        "Songs" -> api.search("", start, true)
                                        "Favorites" -> api.favorites()
                                        else -> api.playlists()
                                    }
                                }
                        }
                    }
                more =
                    page == null &&
                        (tab == 1 || filter in listOf("Albums", "Songs")) &&
                        result.size >= 80
                rows = if (start == 0) result else rows + result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        } finally {
            busy = false
        }
    }
    LaunchedEffect(tab, page, filter, query) { list.scrollToItem(0) }
    BackHandler(!expanded && (page != null || tab != 0)) {
        if (page != null) path = path.dropLast(1) else tab = 0
        offset = 0
    }
    val quick =
        shelves.firstOrNull { it.first == "Recently played" }?.second
            ?: shelves.firstOrNull()?.second.orEmpty()
    val downloads = page == null && tab == 2 && filter == "Downloads"
    LaunchedEffect(downloads) {
        if (downloads)
            while (true) {
                val (saved, waiting, size) =
                    withContext(Dispatchers.IO) {
                        val local = store.entries("Downloads")
                        Triple(
                            local,
                            store.entries("pending").size,
                            local.sumOf { store.file(it.id).length() },
                        )
                    }
                storage = "${saved.size} tracks · ${size/1048576} MB · $waiting pending"
                if (saved != rows) rows = saved
                delay(2000)
            }
    }
    fun download(entries: List<Entry>) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.enqueue(entries) }
                toast("See Library → Downloads")
            } catch (e: Exception) {
                toast("Could not queue downloads")
            }
        }
    }
    val header = coverColor(api, page ?: quick.firstOrNull())
    val mini = coverColor(api, now)
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        val transitions = this
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                Column {
                    if (now != null) {
                        Column(
                            Modifier.padding(horizontal = 8.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(mini)
                                .clickable { expanded = true }
                        ) {
                            Row(
                                Modifier.padding(
                                    start = 8.dp,
                                    end = 4.dp,
                                    top = 4.dp,
                                    bottom = 3.dp,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(42.dp)) {
                                    androidx.compose.animation.AnimatedVisibility(!expanded) {
                                        val visible = this
                                        with(transitions) {
                                            Art(
                                                api,
                                                now,
                                                Modifier.sharedElement(
                                                        rememberSharedContentState(
                                                            "cover:" + now.id
                                                        ),
                                                        visible,
                                                    )
                                                    .size(42.dp),
                                            )
                                        }
                                    }
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Label(now.title, size = 15)
                                    Label(now.sub, Color.White.copy(.77f), 13)
                                }
                                Favorite(liked(now)) { toggle(now) }
                                PlayButton(p, changed)
                                LynxifyIcon({ p.seekToNextMediaItem() }) {
                                    Icon(Filled.SkipNext, "Next")
                                }
                            }
                            MiniProgress(p, now)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        tabs.forEachIndexed { i, t ->
                            val c by
                                animateColorAsState(
                                    if (i == tab) Color.White else Grey,
                                    label = "Tab",
                                )
                            Column(
                                Modifier.weight(1f)
                                    .clickable {
                                        tab = i
                                        path = emptyList()
                                        offset = 0
                                    }
                                    .padding(5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    icons[i],
                                    null,
                                    Modifier.size(if (i == tab) 28.dp else 25.dp),
                                    tint = c,
                                )
                                Label(t, c, 11)
                            }
                        }
                    }
                }
            },
        ) { pad ->
            LazyColumn(
                Modifier.padding(pad)
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(if (page != null || home) header else Black, Black, Black, Black)
                        )
                    ),
                state = list,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (page != null)
                            LynxifyIcon({
                                path = path.dropLast(1)
                                offset = 0
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                            }
                        if (page == null) {
                            LynxifyLogo(Modifier.size(35.dp))
                            Spacer(Modifier.width(10.dp))
                        }
                        Box(Modifier.weight(1f)) {
                            Label(
                                page?.kind?.name
                                    ?: if (home) "Lynxify"
                                    else if (tab == 2) "Your Library" else tabs[tab],
                                size = if (page == null) 26 else 14,
                            )
                        }
                        if (page != null && page.kind != Playlist)
                            Favorite(liked(page)) { toggle(page) }
                        if (page == null && tab == 2)
                            LynxifyIcon({ create = true }) { Icon(Filled.Add, "New playlist") }
                        if (home)
                            LynxifyIcon({ settings = true }) { Icon(Filled.Settings, "Settings") }
                        if (page?.kind == Playlist) {
                            LynxifyIcon({
                                nameEdit = page.title
                                editPlaylist = "Rename"
                            }) {
                                Icon(Filled.Edit, "Rename playlist")
                            }
                            LynxifyIcon({ editPlaylist = "Delete" }) {
                                Icon(Filled.Delete, "Delete playlist")
                            }
                        }
                        if (home)
                            LynxifyIcon({ signOut = true }) {
                                Icon(Icons.AutoMirrored.Filled.Logout, "Sign out")
                            }
                    }
                }
                if (page != null)
                    item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Art(api, page, Modifier.fillMaxWidth(.64f))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            page.title,
                            fontWeight = FontWeight.Black,
                            fontSize = 27.sp,
                            lineHeight = 31.sp,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Label(page.sub, Color.White, 15)
                                if (rows.firstOrNull()?.kind == Song)
                                    Label("${rows.size} tracks", Grey, 13)
                            }
                            if (rows.firstOrNull()?.kind == Song)
                                LynxifyIcon({ download(rows) }) {
                                    Icon(Filled.Download, "Download all")
                                }
                            if (rows.firstOrNull()?.kind == Song)
                                LynxifyButton(
                                    { play(rows, 0) },
                                    Modifier.size(56.dp),
                                    padding = PaddingValues(0.dp),
                                ) {
                                    Icon(Filled.PlayArrow, "Play all", Modifier.size(35.dp))
                                }
                        }
                    }
                if (tab == 1 && page == null)
                    item {
                        LynxifyField(
                            query,
                            {
                                query = it
                                offset = 0
                            },
                            "Search",
                            "Songs, artists or albums",
                            search = true,
                        )
                    }
                if (tab == 1 && page == null && query.isBlank())
                    item {
                        BrowseTiles {
                            filter = it
                            tab = 2
                            offset = 0
                        }
                    }
                if (tab == 2 && page == null)
                    item {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            filters.forEach { name ->
                                val active = filter == name
                                val color by
                                    animateColorAsState(
                                        if (active) Green else CardColor,
                                        label = "Filter",
                                    )
                                LynxifyButton(
                                    {
                                        filter = name
                                        offset = 0
                                    },
                                    fill = color,
                                    ink = if (active) Black else Color.White,
                                    padding = PaddingValues(horizontal = 15.dp, vertical = 8.dp),
                                ) {
                                    Text(name, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                if (home) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Favorites", "Playlists").forEach { f ->
                                    Shortcut(api, null, f, Modifier.weight(1f)) {
                                        tab = 2
                                        filter = f
                                        offset = 0
                                    }
                                }
                            }
                            quick.take(4).chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { e ->
                                        Shortcut(api, e, e.title, Modifier.weight(1f)) { open(e) }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    items(shelves) { (label, entries) ->
                        Label(label, size = 22)
                        LazyRow(
                            Modifier.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(entries) { e ->
                                Column(Modifier.width(148.dp).clickable { open(e) }) {
                                    Art(api, e, Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(6.dp))
                                    Label(e.title)
                                    Label(e.sub, Grey, 14)
                                }
                            }
                        }
                    }
                }
                if (downloads)
                    item {
                        Label(storage, Grey, 14)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton({
                                scope.launch {
                                    download(
                                        withContext(Dispatchers.IO) { store.entries("pending") }
                                    )
                                }
                            }) {
                                Text("Retry pending")
                            }
                            TextButton({
                                mutate("Downloads cancelled") { store.cancelPending() }
                            }) {
                                Text("Cancel pending")
                            }
                            TextButton({
                                toast("Syncing catalog…")
                                mutate("Catalog synced") { api.syncLibrary() }
                            }) {
                                Text("Sync catalog")
                            }
                        }
                    }
                items(rows) { e ->
                    Row(
                        Modifier.fillMaxWidth().clickable { open(e) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Art(api, e, Modifier.size(52.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Label(
                                e.title,
                                if (e.kind == Song && e.id == now?.id) Green else Color.White,
                            )
                            Label("${e.kind} · ${e.sub}", Grey, 13)
                        }
                        if (e.kind != Playlist) Favorite(liked(e)) { toggle(e) }
                        if (e.kind == Song)
                            LynxifyIcon({ menu = e }) { Icon(Filled.MoreVert, "Track actions") }
                    }
                }
                item {
                    when {
                        tab == 1 && page == null && query.isBlank() -> Unit
                        busy -> CircularProgressIndicator()
                        failed -> LynxifyButton({ revision++ }) { Text("Couldn't load · Retry") }
                        more -> LynxifyButton({ offset += 80 }) { Text("Load more") }
                        rows.isEmpty() && shelves.isEmpty() ->
                            Text(
                                if (tab == 1 && query.isBlank()) "Search your library"
                                else "Nothing here yet",
                                color = Grey,
                            )
                    }
                }
            }
        }
        if (settings) Settings(api, p, switch) { settings = false }
        if (editPlaylist != "" && page != null) {
            val delete = editPlaylist == "Delete"
            AlertDialog(
                onDismissRequest = { editPlaylist = "" },
                title = { Text("$editPlaylist playlist?") },
                text = {
                    if (delete) Text(page.title)
                    else LynxifyField(nameEdit, { nameEdit = it }, "Playlist name")
                },
                dismissButton = { TextButton({ editPlaylist = "" }) { Text("Cancel") } },
                confirmButton = {
                    TextButton(
                        enabled = delete || nameEdit.isNotBlank(),
                        onClick = {
                            editPlaylist = ""
                            val name = nameEdit.trim()
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        if (delete) api.call("deletePlaylist", "id" to page.id)
                                        else
                                            api.call(
                                                "updatePlaylist",
                                                "playlistId" to page.id,
                                                "name" to name,
                                            )
                                    }
                                    if (path.lastOrNull() == page)
                                        path =
                                            if (delete) path.dropLast(1)
                                            else path.dropLast(1) + page.copy(title = name)
                                    revision++
                                } catch (e: Exception) {
                                    toast("Unable to change playlist")
                                }
                            }
                        },
                    ) {
                        Text(editPlaylist)
                    }
                },
            )
        }
        if (signOut)
            AlertDialog(
                onDismissRequest = { signOut = false },
                title = { Text("Sign out and remove local data?") },
                text = {
                    Text(
                        "Stops playback and removes this account’s downloads, pending transfers, saved queue and history from this phone. Use Settings to switch accounts and keep them."
                    )
                },
                confirmButton = {
                    TextButton({
                        p.stop()
                        p.clearMediaItems()
                        scope.launch {
                            withContext(Dispatchers.IO) { store.forget() }
                            logout()
                        }
                    }) {
                        Text("Sign out")
                    }
                },
                dismissButton = { TextButton({ signOut = false }) { Text("Cancel") } },
            )
        menu?.let { e ->
            ModalBottomSheet({ menu = null }) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Art(api, e, Modifier.size(54.dp))
                        Column(Modifier.padding(start = 14.dp)) {
                            Label(e.title)
                            Label(e.sub, Grey, 14)
                        }
                    }
                    HorizontalDivider(
                        Modifier.padding(vertical = 14.dp),
                        color = Color.White.copy(.12f),
                    )
                    val saved = remember(e) { store.file(e.id).isFile }
                    SheetAction(
                        if (saved) Filled.DeleteOutline else Filled.Download,
                        {
                            menu = null
                            if (saved) mutate("Download removed") { store.remove(e.id) }
                            else download(listOf(e))
                        },
                    ) {
                        Text(if (saved) "Remove download" else "Download original")
                    }
                    if (page?.kind == Playlist) {
                        val original = rows
                        val index = original.indexOfFirst { it === e }
                        for (delta in listOf(-1, 1)) {
                            if (index >= 0 && index + delta in original.indices)
                                SheetAction(
                                    if (delta < 0) Filled.ArrowUpward else Filled.ArrowDownward,
                                    {
                                        menu = null
                                        mutate("Playlist updated") {
                                            api.reorder(page, original, index, index + delta)
                                        }
                                    },
                                ) {
                                    Text(if (delta < 0) "Move up" else "Move down")
                                }
                        }
                    }
                    SheetAction(
                        Filled.AddToQueue,
                        {
                            p.addMediaItem(e.media(api))
                            if (p.playbackState == Player.STATE_IDLE) p.prepare()
                            menu = null
                            toast("Added to queue")
                        },
                    ) {
                        Text("Add to queue")
                    }
                    SheetAction(
                        Filled.LibraryAdd,
                        {
                            add = e
                            menu = null
                        },
                    ) {
                        Text("Add to playlist")
                    }
                    if (page?.kind == Playlist)
                        SheetAction(
                            Filled.RemoveCircleOutline,
                            {
                                val index = rows.indexOfFirst { it === e }
                                menu = null
                                if (index >= 0)
                                    mutate("Removed from playlist") {
                                        api.call(
                                            "updatePlaylist",
                                            "playlistId" to page.id,
                                            "songIndexToRemove" to "$index",
                                        )
                                    }
                            },
                        ) {
                            Text("Remove from this playlist")
                        }
                }
            }
        }
        add?.let { e ->
            var choices by remember { mutableStateOf<List<Entry>?>(null) }
            LaunchedEffect(e) {
                try {
                    choices = withContext(Dispatchers.IO) { api.playlists() }
                } catch (ex: Exception) {
                    add = null
                    toast("Unable to load playlists")
                }
            }
            ModalBottomSheet({ add = null }) {
                LazyColumn(Modifier.padding(20.dp)) {
                    item { TextButton({ create = true }) { Text("+ New playlist") } }
                    items(choices.orEmpty()) { pl ->
                        TextButton({
                            add = null
                            mutate("Added to playlist") {
                                api.call(
                                    "updatePlaylist",
                                    "playlistId" to pl.id,
                                    "songIdToAdd" to e.id,
                                )
                            }
                        }) {
                            Label(pl.title)
                        }
                    }
                }
            }
        }
        if (create) {
            var name by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { create = false },
                title = { Text("New playlist") },
                text = { LynxifyField(name, { name = it }, "Name") },
                confirmButton = {
                    TextButton(
                        {
                            val args = mutableListOf("name" to name.trim())
                            add?.let { args += "songId" to it.id }
                            create = false
                            add = null
                            mutate("Playlist created") {
                                api.call("createPlaylist", *args.toTypedArray())
                            }
                        },
                        enabled = name.isNotBlank(),
                    ) {
                        Text("Create")
                    }
                },
            )
        }
        LaunchedEffect(now) { if (now == null) expanded = false }
        androidx.compose.animation.AnimatedVisibility(
            expanded && now != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            val visible = this
            if (now != null)
                FullPlayer(
                    p,
                    changed,
                    api,
                    now,
                    liked(now),
                    { toggle(now) },
                    { expanded = false },
                    with(transitions) {
                        Modifier.sharedElement(
                            rememberSharedContentState("cover:" + now.id),
                            visible,
                        )
                    },
                )
        }
    }
}

@Composable
fun Favorite(on: Boolean, click: () -> Unit) {
    LynxifyIcon(click) {
        Icon(
            if (on) Filled.Favorite else Filled.FavoriteBorder,
            if (on) "Unfavorite" else "Favorite",
            tint = if (on) Green else Grey,
        )
    }
}
