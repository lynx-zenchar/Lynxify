@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package music.grove

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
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
    artist: () -> Unit,
    mini: Rect,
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
    var origin by remember { mutableStateOf(Offset.Zero) }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val travel = (mini.top - origin.y).coerceAtLeast(1f)
    var fraction by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    var settleJob by remember { mutableStateOf<Job?>(null) }
    fun settle(dismiss: Boolean, velocity: Float = 0f) {
        settleJob?.cancel()
        settleJob =
            scope.launch {
                animate(
                    fraction,
                    if (dismiss) 1f else 0f,
                    initialVelocity = velocity / travel,
                    animationSpec = spring(dampingRatio = 1f, stiffness = 420f),
                ) { v, _ ->
                    fraction = v.coerceIn(0f, 1f)
                }
                if (dismiss) close()
            }
    }
    LaunchedEffect(Unit) { settle(false) }
    BackHandler { if (panel != 0) panel = 0 else settle(true) }
    var controlsBounds by remember { mutableStateOf(Rect.Zero) }
    var tracking by remember { mutableStateOf(false) }
    val slide = rememberDraggableState { dy ->
        if (tracking) fraction = (fraction + dy / travel).coerceIn(0f, 1f)
    }
    val fade = (1f - fraction * 2.4f).coerceIn(0f, 1f)
    val down = travel * fraction
    val inset = (mini.left - origin.x).coerceAtLeast(0f) * fraction
    val target = mini.topLeft - origin
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned {
                origin = it.positionInRoot()
                screen = it.size
            }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .draggable(
                slide,
                Orientation.Vertical,
                enabled = panel == 0 && drag == null,
                onDragStarted = { at ->
                    tracking = !controlsBounds.contains(at + origin)
                    if (tracking) settleJob?.cancel()
                },
                onDragStopped = { v ->
                    if (tracking) settle(dismissPlayer(fraction, v / density.density), v)
                    tracking = false
                },
            )
    ) {
        val bottom = ((screen.height - (target.y + mini.height)) * fraction).coerceAtLeast(0f)
        Box(
            Modifier.fillMaxSize()
                .padding(horizontal = with(density) { inset.toDp() })
                .padding(
                    top = with(density) { down.toDp() },
                    bottom = with(density) { bottom.toDp() },
                )
                .clip(RoundedCornerShape((fraction * 32f).coerceAtMost(14f).dp))
                .background(Brush.verticalGradient(listOf(tint, lerp(Black, tint, fraction))))
        )
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Row(
                Modifier.graphicsLayer {
                    translationY = down
                    alpha = fade
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LynxifyIcon({
                    panel = 0
                    settle(true)
                }) {
                    Icon(Filled.KeyboardArrowDown, "Collapse")
                }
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
                        0 -> {
                            var box by remember { mutableStateOf(Rect.Zero) }
                            Box(
                                Modifier.aspectRatio(1f).onGloballyPositioned {
                                    box = it.boundsInRoot()
                                }
                            ) {
                                Crossfade(
                                    now,
                                    modifier =
                                        Modifier.fillMaxSize()
                                            .graphicsLayer {
                                                transformOrigin = TransformOrigin(0f, 0f)
                                                val ratio =
                                                    42.dp.toPx() / box.width.coerceAtLeast(1f)
                                                scaleX = 1 + (ratio - 1) * fraction
                                                scaleY = scaleX
                                                translationX =
                                                    (mini.left + 8.dp.toPx() - box.left) * fraction
                                                translationY =
                                                    (mini.top + 7.dp.toPx() - box.top) * fraction
                                            }
                                            .pointerInput(p, now) {
                                                var distance = 0f
                                                detectHorizontalDragGestures(
                                                    onDragStart = { distance = 0f },
                                                    onDragEnd = {
                                                        if (distance < -52.dp.toPx())
                                                            p.seekToNextMediaItem()
                                                        else if (distance > 52.dp.toPx())
                                                            p.seekToPreviousMediaItem()
                                                    },
                                                ) { _, amount ->
                                                    distance += amount
                                                }
                                            },
                                    label = "Cover",
                                ) {
                                    Art(api, it, Modifier.fillMaxSize())
                                }
                            }
                        }
                        1 -> Queue(p, version, api.store!!)
                        else -> Lyrics(api, now, position, p)
                    }
                }
            }
            val controls: @Composable () -> Unit = {
                Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    var titleBox by remember { mutableStateOf(Rect.Zero) }
                    Box(Modifier.weight(1f).onGloballyPositioned { titleBox = it.boundsInRoot() }) {
                        Column(
                            Modifier.graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = 1 - .34f * fraction
                                    scaleY = scaleX
                                    translationX =
                                        (mini.left + 60.dp.toPx() - titleBox.left) * fraction
                                    translationY =
                                        (mini.top + 8.dp.toPx() - titleBox.top) * fraction
                                }
                                .widthIn(
                                    max =
                                        with(density) {
                                            (screen.width.coerceAtLeast(1) * (1f - .31f * fraction))
                                                .toDp()
                                        }
                                )
                                .clipToBounds()
                        ) {
                            Label(now.title, size = 23)
                            ArtistLink(now, 16, artist)
                        }
                    }
                    Box(
                        Modifier.graphicsLayer {
                            alpha = fade
                            translationY = down
                        }
                    ) {
                        Favorite(liked, toggle)
                    }
                }
                Column(
                    Modifier.onGloballyPositioned { controlsBounds = it.boundsInRoot() }
                        .graphicsLayer {
                            alpha = fade
                            translationY = down
                        }
                ) {
                    val duration = p.duration.takeIf { it > 0 } ?: now.durationMs.coerceAtLeast(1)
                    val canSeek =
                        duration > 1 && p.isCurrentMediaItemSeekable &&
                            p.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    LynxifySeek(
                        drag ?: position.toFloat(),
                        { drag = it },
                        valueRange = 0f..duration.toFloat(),
                        enabled = canSeek,
                        onValueChangeFinished = {
                            drag?.let {
                                if (canSeek) p.seekTo(it.toLong())
                                position = p.currentPosition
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
        if (fraction > .4f)
            Row(
                Modifier.offset {
                        IntOffset(
                            (mini.right - origin.x - with(density) { 148.dp.toPx() }).toInt(),
                            (down + with(density) { 4.dp.toPx() }).toInt(),
                        )
                    }
                    .graphicsLayer { alpha = ((fraction - .4f) / .6f).coerceIn(0f, 1f) }
            ) {
                Favorite(liked, toggle)
                PlayButton(p, version)
                LynxifyIcon({ p.seekToNextMediaItem() }) { Icon(Filled.SkipNext, "Next") }
            }
    }
}

@Composable
private fun Queue(p: Player, version: Int, store: Store) {
    val tracks = remember(version) { List(p.mediaItemCount) { p.getMediaItemAt(it).entry() } }
    val state = rememberLazyListState()
    LaunchedEffect(p.currentMediaItemIndex) {
        state.scrollToItem(p.currentMediaItemIndex.coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        val start = p.tailStart()
        itemsIndexed(tracks) { index, e ->
            if (index == start)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Label("∞ Autoplay", Green, 18) }
                    TextButton({
                        store.prefs
                            .edit()
                            .putStringSet("omit", tracks.drop(start).map { it.id }.toSet())
                            .putLong("refresh", System.nanoTime())
                            .apply()
                    }) {
                        Text("Refresh")
                    }
                }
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
                LynxifyIcon(
                    { p.moveMediaItem(index, index - 1) },
                    enabled = index > 0 && index < start,
                ) {
                    Icon(Filled.ArrowUpward, "Move up")
                }
                LynxifyIcon({ p.moveMediaItem(index, index + 1) }, enabled = index < start - 1) {
                    Icon(Filled.ArrowDownward, "Move down")
                }
                LynxifyIcon({
                    if (index >= start)
                        store.prefs
                            .edit()
                            .putStringSet(
                                "omit",
                                store.prefs.getStringSet("omit", emptySet()).orEmpty() + e.id,
                            )
                            .apply()
                    p.removeMediaItem(index)
                }) {
                    Icon(Filled.Close, "Remove")
                }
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
