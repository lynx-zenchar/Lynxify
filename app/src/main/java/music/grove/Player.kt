@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package music.grove

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.media3.common.*
import kotlinx.coroutines.*
import music.grove.Kind.*

@Composable
fun PlayButton(p: Player, version: Int, large: Boolean = false) {
    val playing =
        remember(version) {
            p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playerError == null
        }
    LynxifyIcon({
        if (playing) p.pause()
        else {
            if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition(0)
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }) {
        Icon(
            if (playing) Filled.Pause else Filled.PlayArrow,
            if (playing) "Pause" else "Play",
            Modifier.size(if (large) 44.dp else 31.dp),
        )
    }
}

@Composable
fun FullPlayer(
    p: Player,
    version: Int,
    api: Api,
    now: Entry,
    liked: Boolean,
    toggle: () -> Unit,
    close: () -> Unit,
    cover: Modifier,
) {
    val tint = coverColor(api, now)
    var panel by remember { mutableIntStateOf(0) }
    var position by remember(now) { mutableLongStateOf(0L) }
    var drag by remember(now) { mutableStateOf<Float?>(null) }
    LaunchedEffect(now) {
        while (true) {
            position = p.currentPosition
            delay(250)
        }
    }
    BackHandler { if (panel != 0) panel = 0 else close() }
    Column(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .background(Brush.verticalGradient(listOf(tint, Black)))
            .padding(horizontal = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LynxifyIcon(close) { Icon(Filled.KeyboardArrowDown, "Collapse") }
            Box(Modifier.weight(1f)) { Label(listOf("Now playing", "Queue", "Lyrics")[panel]) }
            LynxifyIcon({ panel = if (panel == 1) 0 else 1 }) {
                Icon(
                    Icons.AutoMirrored.Filled.QueueMusic,
                    "Queue",
                    tint = if (panel == 1) Green else Grey,
                )
            }
            LynxifyIcon({ panel = if (panel == 2) 0 else 2 }) {
                Icon(Filled.Lyrics, "Lyrics", tint = if (panel == 2) Green else Grey)
            }
        }
        val artPanel: @Composable (Modifier) -> Unit = { mod ->
            Box(mod, contentAlignment = Alignment.Center) {
                when (panel) {
                    0 ->
                        Crossfade(
                            now,
                            modifier =
                                cover.pointerInput(p, now) {
                                    var dragDistance = Offset.Zero
                                    val threshold = 52.dp.toPx()
                                    detectDragGestures(
                                        onDragStart = { dragDistance = Offset.Zero },
                                        onDragEnd = {
                                            val (x, y) = dragDistance
                                            if (y > threshold && y > kotlin.math.abs(x)) close()
                                            else if (
                                                kotlin.math.abs(x) > threshold &&
                                                    kotlin.math.abs(x) > kotlin.math.abs(y)
                                            ) {
                                                if (x < 0) p.seekToNextMediaItem()
                                                else p.seekToPreviousMediaItem()
                                            }
                                        },
                                    ) { _, amount ->
                                        dragDistance += amount
                                    }
                                },
                            label = "Cover",
                        ) {
                            Art(api, it, Modifier.fillMaxSize().wrapContentSize().fillMaxWidth())
                        }
                    1 -> Queue(p, version)
                    else -> Lyrics(api, now, position, p)
                }
            }
        }
        val controls: @Composable () -> Unit = {
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label(now.title, size = 23)
                    Label(now.sub, Grey)
                }
                Favorite(liked, toggle)
            }
            val duration = p.duration.coerceAtLeast(1)
            LynxifySeek(
                drag ?: position.toFloat(),
                { drag = it },
                valueRange = 0f..duration.toFloat(),
                enabled = duration > 1,
                onValueChangeFinished = {
                    drag?.let {
                        position = it.toLong()
                        p.seekTo(position)
                    }
                    drag = null
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Label(clock(drag?.toLong() ?: position), Grey, 13)
                if (p.playerError != null) Label("Tap play to retry", Green, 13)
                Label(clock(duration), Grey, 13)
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LynxifyIcon({ p.shuffleModeEnabled = !p.shuffleModeEnabled }) {
                    Icon(
                        Filled.Shuffle,
                        "Shuffle",
                        tint = if (p.shuffleModeEnabled) Green else Grey,
                    )
                }
                LynxifyIcon({ p.seekToPrevious() }) {
                    Icon(Filled.SkipPrevious, "Previous", Modifier.size(34.dp))
                }
                Surface(shape = CircleShape, color = Color.White, contentColor = Black) {
                    Box(Modifier.size(66.dp), contentAlignment = Alignment.Center) {
                        PlayButton(p, version, true)
                    }
                }
                LynxifyIcon({ p.seekToNextMediaItem() }) {
                    Icon(Filled.SkipNext, "Next", Modifier.size(34.dp))
                }
                LynxifyIcon({ p.repeatMode = (p.repeatMode + 1) % 3 }) {
                    Icon(
                        if (p.repeatMode == 1) Filled.RepeatOne else Filled.Repeat,
                        "Repeat",
                        tint = if (p.repeatMode != 0) Green else Grey,
                    )
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth > maxHeight && maxWidth >= 560.dp) {
                Row(
                    Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    artPanel(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.weight(1.2f).verticalScroll(rememberScrollState())) {
                        controls()
                    }
                }
            } else
                Column(Modifier.fillMaxSize()) {
                    artPanel(Modifier.weight(1f).fillMaxWidth())
                    controls()
                }
        }
    }
}

@Composable
private fun Queue(p: Player, version: Int) {
    val tracks = remember(version) { List(p.mediaItemCount) { p.getMediaItemAt(it).entry() } }
    val state = rememberLazyListState()
    LaunchedEffect(p.currentMediaItemIndex) {
        state.scrollToItem(p.currentMediaItemIndex.coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        itemsIndexed(tracks) { index, e ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f).clickable {
                        p.seekToDefaultPosition(index)
                        p.play()
                    }
                ) {
                    Label(e.title, if (p.currentMediaItemIndex == index) Green else Color.White)
                    Label(e.sub, Grey, 13)
                }
                LynxifyIcon({ p.moveMediaItem(index, index - 1) }, enabled = index > 0) {
                    Icon(Filled.ArrowUpward, "Move up")
                }
                LynxifyIcon(
                    { p.moveMediaItem(index, index + 1) },
                    enabled = index < tracks.lastIndex,
                ) {
                    Icon(Filled.ArrowDownward, "Move down")
                }
                LynxifyIcon({ p.removeMediaItem(index) }) { Icon(Filled.Close, "Remove") }
            }
        }
    }
}

@Composable
private fun Lyrics(api: Api, e: Entry, ms: Long, p: Player) {
    var lines by remember(e) { mutableStateOf(listOf<Line>()) }
    var message by remember(e) { mutableStateOf("Loading lyrics…") }
    val state = rememberLazyListState()
    LaunchedEffect(e) {
        try {
            lines = withContext(Dispatchers.IO) { api.lyrics(e) }
            message = "No lyrics for this song"
        } catch (ex: Exception) {
            message = "Lyrics unavailable"
        }
    }
    val current = activeLine(lines, ms)
    LaunchedEffect(e, current) {
        if (current >= 0) state.animateScrollToItem((current - 1).coerceAtLeast(0))
    }
    if (lines.isEmpty()) Text(message)
    else
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            itemsIndexed(lines) { i, l ->
                Text(
                    l.words,
                    Modifier.fillMaxWidth()
                        .clickable(enabled = l.time >= 0) { p.seekTo(l.time) }
                        .padding(vertical = 10.dp),
                    fontSize = 23.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (current == i) Green else Color.White,
                )
            }
        }
}
