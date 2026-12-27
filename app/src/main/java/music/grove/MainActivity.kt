package music.grove

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons.Filled
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.session.*
import coil.ImageLoader
import kotlinx.coroutines.*

val LocalArtworkLoader = staticCompositionLocalOf<ImageLoader> { error("Missing artwork loader") }
val Green = Color(0xFF42E593)
val Black = Color(0xFF121212)
val Grey = Color(0xFFB1B9B6)
val CardColor = Color(0xFF282828)

class MainActivity : ComponentActivity() {
    private val controller by lazy {
        MediaController.Builder(this, SessionToken(this, ComponentName(this, Playback::class.java)))
            .buildAsync()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vault = Vault(this)
        controller.addListener(
            {
                if (savedInstanceState == null) playSearch(intent)
                setContent {
                    MaterialTheme(
                        colorScheme =
                            darkColorScheme(primary = Green, background = Black, surface = Black)
                    ) {
                        Surface(Modifier.fillMaxSize()) {
                            Box(Modifier.safeDrawingPadding()) {
                                var account by remember { mutableStateOf(vault.read()) }
                                var adding by remember { mutableStateOf(false) }
                                val a = account
                                if (a == null || adding) {
                                    if (adding) BackHandler { adding = false }
                                    Login(if (a == null) vault.profiles() else emptyList()) {
                                        if (a != null) vault.archive()
                                        adding = false
                                        vault.save(it)
                                        account = it
                                    }
                                } else
                                    key(a.scope) {
                                        val api = remember {
                                            Api(a, store = Store(applicationContext, a.scope))
                                        }
                                        val loader = remember {
                                            ImageLoader.Builder(this@MainActivity)
                                                .okHttpClient(api.client)
                                                .crossfade(true)
                                                .build()
                                        }
                                        DisposableEffect(loader) { onDispose { loader.shutdown() } }
                                        CompositionLocalProvider(
                                            LocalArtworkLoader provides loader
                                        ) {
                                            Library(
                                                api,
                                                controller.get(),
                                                { next ->
                                                    if (next == null) adding = true
                                                    else {
                                                        vault.archive()
                                                        vault.save(next)
                                                        account = next
                                                    }
                                                },
                                            ) {
                                                vault.clear()
                                                account = null
                                            }
                                        }
                                    }
                            }
                        }
                    }
                }
            },
            androidx.core.content.ContextCompat.getMainExecutor(this),
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        controller.addListener(
            { playSearch(intent) },
            androidx.core.content.ContextCompat.getMainExecutor(this),
        )
    }

    private fun playSearch(request: Intent) {
        if (
            request.action != "android.media.action.MEDIA_PLAY_FROM_SEARCH" ||
                Vault(this).read() == null
        )
            return
        val query = request.getStringExtra(android.app.SearchManager.QUERY).orEmpty().take(256)
        val metadata = MediaItem.RequestMetadata.Builder().setSearchQuery(query).build()
        controller.get().apply {
            setMediaItem(MediaItem.Builder().setRequestMetadata(metadata).build())
            prepare()
            play()
        }
    }

    override fun onDestroy() {
        MediaController.releaseFuture(controller)
        super.onDestroy()
    }
}

@Composable
private fun Login(accounts: List<Account>, done: (Account) -> Unit) {
    var server by remember { mutableStateOf("") }
    var useKey by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xff19382d), Black, Black)))
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LynxifyLogo(Modifier.size(46.dp))
            Spacer(Modifier.width(10.dp))
            Label("Lynxify", size = 26)
        }
        Text(
            "Sign in to Navidrome",
            fontSize = 32.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Black,
        )
        accounts.forEach { a -> TextButton({ done(a) }) { Text(a.label()) } }
        LynxifyField(server, { server = it }, "Server URL", "http://192.168.1.20:4533")
        val http = server.trim().startsWith("http://", ignoreCase = true)
        if (http) {
            Text(
                if (useKey) "API keys require HTTPS. Switch to username and password for HTTP."
                else "HTTP is unencrypted. Use only on a trusted network.",
                color = Color(0xFFFFCA80),
            )
        }
        if (!useKey) LynxifyField(user, { user = it }, "Username")
        LynxifyField(secret, { secret = it }, if (useKey) "API key" else "Password", secret = true)
        LynxifyButton(
            enabled =
                !busy &&
                    server.isNotBlank() &&
                    secret.isNotEmpty() &&
                    (if (useKey) !http else user.isNotBlank()),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            onClick = {
                val a = Account(server.trim(), if (useKey) "" else user.trim(), secret)
                busy = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            a.base()
                            Api(a).call("ping")
                        }
                        done(a)
                    } catch (e: Exception) {
                        message =
                            "Check the server URL (including http:// or https://) and credentials."
                    } finally {
                        busy = false
                    }
                }
            },
        ) {
            Text(if (busy) "Connecting…" else "Sign in")
        }
        TextButton(
            enabled = !busy,
            onClick = {
                useKey = !useKey
                secret = ""
                message = ""
            },
        ) {
            Text(if (useKey) "Use username and password" else "Use API key (HTTPS only)")
        }
        Text(message, color = MaterialTheme.colorScheme.error)
    }
}
