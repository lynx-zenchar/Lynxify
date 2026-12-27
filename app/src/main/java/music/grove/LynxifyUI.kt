package music.grove

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons.Filled
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.request.ImageRequest
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledSlider
import kotlinx.coroutines.*

@Composable
fun LynxifyLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.lynxify_icon_foreground),
        contentDescription = "Lynxify",
        modifier = modifier.background(colorResource(R.color.lynxify_icon_background), CircleShape),
    )
}

@Composable
fun LynxifyButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fill: Color = Green,
    ink: Color = Black,
    shape: Shape = CircleShape,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .94f else 1f, label = "Press")
    UnstyledButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = source,
        modifier =
            modifier.scale(scale).alpha(if (enabled) 1f else .45f).clip(shape).background(fill),
        contentPadding = padding,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            ProvideTextStyle(TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold)) {
                content()
            }
        }
    }
}

@Composable
fun LynxifyIcon(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    LynxifyButton(
        onClick,
        Modifier.size(48.dp),
        enabled,
        Color.Transparent,
        LocalContentColor.current,
        padding = PaddingValues(0.dp),
        content = content,
    )
}

@Composable
fun LynxifyField(
    value: String,
    change: (String) -> Unit,
    label: String,
    hint: String = "",
    secret: Boolean = false,
    search: Boolean = false,
) {
    val ink = if (search) Black else Color.White
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (!search) Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        BasicTextField(
            value,
            change,
            modifier =
                Modifier.fillMaxWidth()
                    .semantics { contentDescription = label }
                    .clip(RoundedCornerShape(7.dp))
                    .background(
                        if (search) Color.White else if (focused) Color(0xff393939) else CardColor
                    )
                    .heightIn(min = 52.dp),
            interactionSource = source,
            cursorBrush = SolidColor(if (search) Black else Green),
            singleLine = true,
            textStyle =
                TextStyle(
                    color = ink,
                    fontSize = 16.sp,
                    fontWeight = if (search) FontWeight.Bold else FontWeight.Normal,
                ),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType =
                        when {
                            secret -> KeyboardType.Password
                            label == "Server URL" -> KeyboardType.Uri
                            else -> KeyboardType.Text
                        }
                ),
            visualTransformation =
                if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { input ->
                Row(
                    Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (search)
                        Icon(Filled.Search, null, Modifier.padding(end = 10.dp), tint = Black)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty())
                            Text(hint, color = ink.copy(alpha = .65f), maxLines = 1)
                        input()
                    }
                    if (search && value.isNotEmpty())
                        LynxifyIcon({ change("") }) {
                            Icon(Filled.Close, "Clear search", tint = Black)
                        }
                }
            },
        )
    }
}

@Composable
fun LynxifySeek(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChangeFinished: () -> Unit,
) {
    UnstyledSlider(
        value.coerceIn(valueRange),
        onValueChange,
        modifier =
            Modifier.fillMaxWidth().height(48.dp).semantics {
                contentDescription = "Playback position"
            },
        valueRange = valueRange,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        track = { state ->
            Box(
                Modifier.fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = .25f))
            ) {
                Box(Modifier.fillMaxWidth(state.fraction).fillMaxHeight().background(Color.White))
            }
        },
        thumb = { Box(Modifier.size(13.dp).background(Color.White, CircleShape)) },
    )
}

// Limit sampling to a small software bitmap. A missing cover never blocks playback.
@Composable
fun coverColor(api: Api, entry: Entry?): Color {
    val context = LocalContext.current
    val loader = LocalArtworkLoader.current
    val fallback = Color(0xff294940)
    val art = entry?.art.orEmpty()
    val target by
        produceState(fallback, art) {
            if (art.isBlank()) {
                value = fallback
                return@produceState
            }
            val request =
                ImageRequest.Builder(context)
                    .data(api.art(art))
                    .allowHardware(false)
                    .size(96)
                    .build()
            val drawable = loader.execute(request).drawable
            value =
                if (drawable == null) fallback
                else
                    withContext(Dispatchers.Default) {
                        val palette = Palette.from(drawable.toBitmap(96, 96)).generate()
                        val swatch = palette.vibrantSwatch ?: palette.dominantSwatch
                        if (swatch == null) fallback
                        else {
                            val hsl = swatch.hsl
                            Color.hsl(hsl[0].coerceIn(0f, 360f), hsl[1].coerceIn(.12f, .62f), .29f)
                        }
                    }
        }
    return animateColorAsState(target, tween(450), label = "Cover color").value
}

@Composable
fun Shortcut(api: Api, entry: Entry?, name: String, modifier: Modifier, click: () -> Unit) {
    val favorite = name == "Favorites"
    LynxifyButton(
        click,
        modifier.height(56.dp),
        fill = Color.White.copy(alpha = .11f),
        ink = Color.White,
        shape = RoundedCornerShape(6.dp),
        padding = PaddingValues(0.dp),
    ) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (entry != null) Art(api, entry, Modifier.size(56.dp))
            else
                Box(
                    Modifier.size(56.dp)
                        .background(
                            Brush.linearGradient(
                                if (favorite) listOf(Color(0xff5036e5), Color(0xffb5e2d6))
                                else listOf(Color(0xff006e59), Color(0xff1cac76))
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when (name) {
                            "Favorites" -> Filled.Favorite
                            "Search" -> Filled.Search
                            "Albums" -> Filled.Album
                            "Artists" -> Filled.Person
                            "Downloads" -> Filled.Download
                            "History" -> Filled.History
                            "Songs" -> Filled.MusicNote
                            else -> Filled.LibraryMusic
                        },
                        null,
                    )
                }
            Spacer(Modifier.width(9.dp))
            Text(
                name,
                Modifier.padding(end = 6.dp),
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun MiniProgress(player: androidx.media3.common.Player, entry: Entry) {
    var progress by remember(entry) { mutableFloatStateOf(0f) }
    LaunchedEffect(entry) {
        while (true) {
            progress =
                if (player.duration > 0)
                    (player.currentPosition.toFloat() / player.duration).coerceIn(0f, 1f)
                else 0f
            delay(500)
        }
    }
    Box(
        Modifier.padding(horizontal = 7.dp)
            .fillMaxWidth()
            .height(2.dp)
            .background(Color.White.copy(.22f))
    ) {
        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White))
    }
}

@Composable
fun SheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    click: () -> Unit,
    content: @Composable () -> Unit,
) {
    LynxifyButton(
        click,
        Modifier.fillMaxWidth(),
        fill = Color.Transparent,
        ink = Color.White,
        shape = RoundedCornerShape(6.dp),
        padding = PaddingValues(vertical = 15.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Grey)
            Spacer(Modifier.width(18.dp))
            ProvideTextStyle(TextStyle(fontSize = 16.sp)) { content() }
        }
    }
}

@Composable
fun BrowseTiles(select: (String) -> Unit) {
    val categories =
        listOf(
            Triple("Albums", Filled.Album, Color(0xff9e3260)),
            Triple("Artists", Filled.Mic, Color(0xff186a69)),
            Triple("Playlists", Filled.LibraryMusic, Color(0xff5b43ac)),
            Triple("Songs", Filled.MusicNote, Color(0xffaa471e)),
        )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label("Browse your library", size = 21)
        categories.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { (name, icon, color) ->
                    LynxifyButton(
                        { select(name) },
                        Modifier.weight(1f).height(106.dp),
                        fill = color,
                        ink = Color.White,
                        shape = RoundedCornerShape(8.dp),
                        padding = PaddingValues(0.dp),
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Box(
                                Modifier.align(Alignment.BottomEnd)
                                    .offset(12.dp, 9.dp)
                                    .rotate(22f)
                                    .size(76.dp)
                                    .background(Color.Black.copy(.22f), RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    icon,
                                    null,
                                    Modifier.size(46.dp),
                                    tint = Color.White.copy(.82f),
                                )
                            }
                            Text(
                                name,
                                Modifier.padding(12.dp),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistLink(e: Entry, size: Int = 14, click: () -> Unit) {
    Box(
        Modifier.clickable(onClickLabel = "Open artist", onClick = click).padding(vertical = 5.dp)
    ) {
        Label(e.sub, Grey, size)
    }
}

@Composable
fun ChoiceStrip(names: List<String>, value: String, choose: (String) -> Unit) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(value) {
        val i = names.indexOf(value)
        if (i >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == i })
            state.scrollToItem(i)
    }
    androidx.compose.foundation.lazy.LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(names.size) { i ->
            val selected = value == names[i]
            LynxifyButton(
                { choose(names[i]) },
                fill = if (selected) Green else CardColor,
                ink = if (selected) Black else Color.White,
                padding = PaddingValues(15.dp, 9.dp),
            ) {
                Text(names[i], fontSize = 14.sp)
            }
        }
    }
}

@Composable
fun SortMenu(value: String, onChange: (String) -> Unit) {
    var showing by remember { mutableStateOf(false) }
    Box {
        TextButton({ showing = true }) {
            Icon(Filled.SwapVert, null)
            Text("Sort · $value")
        }
        DropdownMenu(showing, { showing = false }) {
            sortModes.forEach { mode ->
                DropdownMenuItem(
                    { Text(mode) },
                    onClick = {
                        showing = false
                        onChange(mode)
                    },
                )
            }
        }
    }
}
