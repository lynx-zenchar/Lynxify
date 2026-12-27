package music.grove

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons.Filled
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*

@Composable
fun Avatar(api: Api, revision: Int, size: Dp, click: () -> Unit) {
    val a = api.account
    val local = remember(revision) { api.store!!.avatar.takeIf { it.isFile } }
    val url =
        if (a.user.isNotBlank()) endpoint(a.scope, "getAvatar", "username" to a.user).toString()
        else null
    Box(
        Modifier.size(size)
            .clip(CircleShape)
            .background(Color(0xffb1d7ff))
            .clickable(onClickLabel = "Account", onClick = click),
        contentAlignment = Alignment.Center,
    ) {
        Label(a.user.ifBlank { "L" }.take(2).uppercase(), Black, 16)
        val model =
            if (local == null) url
            else
                coil.request.ImageRequest.Builder(api.store!!.context)
                    .data(local)
                    .memoryCacheKey("avatar:${a.scope}:${local.lastModified()}")
                    .build()
        if (model != null)
            AsyncImage(
                model,
                "Account avatar",
                LocalArtworkLoader.current,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
    }
}

val Store.avatar
    get() = context.noBackupFilesDir.resolve(scope).resolve("profile.jpg")

@Composable
fun Profile(api: Api, revision: Int, refresh: () -> Unit, choose: (String) -> Unit) {
    val store = api.store!!
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null)
                scope.launch {
                    val success =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                    val loader = coil.Coil.imageLoader(store.context)
                                    val request =
                                        coil.request.ImageRequest.Builder(store.context)
                                            .data(uri)
                                            .size(512)
                                            .allowHardware(false)
                                            .build()
                                    val bitmap =
                                        (loader.execute(request).drawable
                                                as android.graphics.drawable.BitmapDrawable)
                                            .bitmap
                                    store.avatar.parentFile!!.mkdirs()
                                    val tmp = store.avatar.resolveSibling("profile.tmp")
                                    tmp.outputStream().use {
                                        check(
                                            bitmap.compress(
                                                android.graphics.Bitmap.CompressFormat.JPEG,
                                                92,
                                                it,
                                            )
                                        )
                                    }
                                    check(tmp.renameTo(store.avatar))
                                }
                                .isSuccess
                        }
                    error = !success
                    if (success) refresh()
                }
        }
    Column(
        Modifier.fillMaxSize()
            .background(Color(0xff1d1d1d))
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(api, revision, 56.dp) { picker.launch("image/*") }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Label(api.account.user.ifBlank { "API account" }, size = 21)
                Label(api.account.base().host, Grey, 13)
            }
        }
        Row {
            TextButton({ picker.launch("image/*") }) { Text("Choose photo") }
            if (store.avatar.exists())
                TextButton({
                    store.avatar.delete()
                    refresh()
                }) {
                    Text("Reset")
                }
        }
        if (error) Text("Could not load this image", color = MaterialTheme.colorScheme.error)
        HorizontalDivider(color = CardColor)
        listOf(
                "Playback" to Filled.PlayCircle,
                "Autoplay & Discovery" to Filled.PlayCircle,
                "Equalizer" to Filled.Equalizer,
                "Downloads" to Filled.Download,
                "Android Auto" to Filled.DirectionsCar,
                "Sync & servers" to Filled.Sync,
                "Listening history" to Filled.History,
                "About Lynxify" to Filled.Info,
                "Log out" to Filled.ExitToApp,
            )
            .forEach { (text, icon) ->
                if (text == "Log out") HorizontalDivider(color = CardColor)
                SheetAction(icon, { choose(text) }) { Text(text) }
            }
    }
}
