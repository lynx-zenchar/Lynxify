@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package music.grove

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.*

@Composable
fun Settings(section: String, api: Api, p: Player, switch: (Account?) -> Unit, close: () -> Unit) {
    val store = api.store!!
    val prefs = store.prefs
    var fade by remember { mutableIntStateOf(prefs.getInt("fade", 0)) }
    var rate by remember { mutableIntStateOf(prefs.getInt("rate", 0)) }
    var report by remember { mutableStateOf(prefs.getBoolean("report", false)) }
    var status by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val jobs = rememberCoroutineScope()
    val accounts = remember {
        Vault(store.context).profiles().filter { it.scope != api.account.scope }
    }
    ModalBottomSheet(
        close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Label(section, size = 24)
            when (section) {
                "Autoplay & Discovery" -> {
                    for ((key, title) in
                        listOf(
                            "continuous" to "Continue when the queue ends",
                            "artistGap" to "Space artists by 3 tracks",
                            "albumGap" to "Space albums by 5 tracks",
                            "learn" to "Learn from skips",
                            "boost" to "Favor likes and ratings",
                            "offlinePicks" to "Use downloads offline",
                        )) {
                        var on by remember(key) { mutableStateOf(prefs.getBoolean(key, true)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f))
                            Switch(
                                on,
                                {
                                    on = it
                                    prefs
                                        .edit()
                                        .putBoolean(key, it)
                                        .putLong("refresh", System.nanoTime())
                                        .apply()
                                },
                            )
                        }
                    }
                    AudioEngineSettings(api)
                    var level by remember { mutableIntStateOf(prefs.getInt("explore", 15)) }
                    Text("Discovery · $level%")
                    Slider(
                        level.toFloat(),
                        { level = it.toInt() },
                        valueRange = 0f..100f,
                        onValueChangeFinished = {
                            prefs
                                .edit()
                                .putInt("explore", level)
                                .putLong("refresh", System.nanoTime())
                                .apply()
                        },
                    )
                    Text("Turn off repeat and shuffle for continuous play.", color = Grey)
                    TextButton({
                        val edit = prefs.edit()
                        prefs.all.keys
                            .filter { it.startsWith("taste.") }
                            .forEach { edit.remove(it) }
                        edit.remove("omit").putLong("refresh", System.nanoTime()).apply()
                        status = "Local recommendation feedback cleared"
                    }) {
                        Text("Reset local recommendation history")
                    }
                    if (status.isNotEmpty()) Text(status)
                }
                "Equalizer" -> EqualizerPanel(store)
                "Android Auto" -> {
                    var local by remember { mutableStateOf(prefs.getBoolean("autoLocal", false)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Show downloads only", Modifier.weight(1f))
                        Switch(
                            local,
                            {
                                local = it
                                prefs.edit().putBoolean("autoLocal", it).apply()
                            },
                        )
                    }
                    Text("Reconnect Android Auto to refresh the browse menu.", color = Grey)
                }
                "About Lynxify" -> {
                    Text(
                        "Lynxify " +
                            store.context.packageManager
                                .getPackageInfo(store.context.packageName, 0)
                                .versionName
                    )
                    Text("Connected to " + api.account.server, color = Grey)
                }
                "Playback" -> {
                    Label("Crossfade")
                    Choices(listOf(0, 2, 4, 6, 8), fade, { if (it == 0) "Off" else "${it}s" }) {
                        fade = it
                        prefs.edit().putInt("fade", it).apply()
                    }
                    Text(
                        "Applies in play order. Shuffle and repeat-one skip the fade.",
                        color = Grey,
                    )
                    Label("Stream limit · kbps")
                    Choices(
                        listOf(0, 96, 128, 192, 320),
                        rate,
                        { if (it == 0) "Server" else "$it" },
                    ) {
                        rate = it
                        prefs.edit().putInt("rate", it).apply()
                    }
                    Text(
                        "Applies to newly queued streams if the server supports transcoding.",
                        color = Grey,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Label("Report plays to Navidrome") }
                        Switch(
                            report,
                            {
                                report = it
                                prefs.edit().putBoolean("report", it).apply()
                            },
                        )
                    }
                }
                "Sync & servers" -> {
                    TextButton({
                        jobs.launch {
                            status = "Syncing catalog…"
                            status =
                                try {
                                    withContext(Dispatchers.IO) { api.syncLibrary() }
                                    "Catalog synced"
                                } catch (e: Exception) {
                                    "Sync failed"
                                }
                        }
                    }) {
                        Text("Sync catalog")
                    }
                    Label("Shared server queue", size = 20)
                    Text(
                        "Manual sync replaces the destination queue, including edits from other devices.",
                        color = Grey,
                    )
                    Row {
                        TextButton({ confirm = "Upload" }) { Text("Upload queue") }
                        TextButton({ confirm = "Restore" }) { Text("Restore queue") }
                    }
                    if (status.isNotEmpty()) Text(status)
                    Label("Accounts", size = 20)
                    Text(api.account.label(), color = Grey)
                    accounts.forEach { a ->
                        TextButton({ switch(a) }) { Text("Switch to " + a.label()) }
                    }
                    TextButton({ switch(null) }) { Text("Add account") }
                }
            }
        }
    }
    if (confirm != "")
        AlertDialog(
            onDismissRequest = { confirm = "" },
            title = {
                Text(
                    if (confirm == "Upload") "Replace server queue?"
                    else "Replace this device’s queue?"
                )
            },
            dismissButton = { TextButton({ confirm = "" }) { Text("Cancel") } },
            confirmButton = {
                TextButton({
                    val upload = confirm == "Upload"
                    confirm = ""
                    jobs.launch {
                        status = "Syncing…"
                        try {
                            if (upload) {
                                val rows = List(p.tailStart()) { p.getMediaItemAt(it).entry() }
                                val index = p.currentMediaItemIndex
                                val ms = p.currentPosition
                                if (rows.isEmpty()) {
                                    status = "Nothing to upload"
                                    return@launch
                                }
                                withContext(Dispatchers.IO) { api.saveQueue(rows, index, ms) }
                            } else {
                                val (rows, index, ms) = withContext(Dispatchers.IO) { api.queue() }
                                if (rows.isEmpty()) {
                                    status = "Server queue is empty"
                                    return@launch
                                }
                                p.pause()
                                p.setMediaItems(rows.map { it.media(api) }, index, ms)
                                p.prepare()
                            }
                            status = "Queue synced"
                        } catch (ex: Exception) {
                            status = "Could not sync the queue"
                        }
                    }
                }) {
                    Text(confirm)
                }
            },
        )
}

fun Account.label() = "${user.ifBlank{"API key"}} · $server"

@Composable
private fun Choices(
    items: List<Int>,
    selected: Int,
    label: (Int) -> String,
    change: (Int) -> Unit,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { value ->
            LynxifyButton(
                { change(value) },
                fill = if (value == selected) Green else CardColor,
                ink = if (value == selected) Black else androidx.compose.ui.graphics.Color.White,
                padding = PaddingValues(14.dp, 10.dp),
            ) {
                Text(label(value))
            }
        }
    }
}

@Composable
private fun AudioEngineSettings(api: Api) {
    val prefs = api.store!!.prefs
    var saved by remember(api.account.scope) { mutableStateOf(prefs.getString("audioEngine", null)) }
    var address by remember(api.account.scope) { mutableStateOf(saved ?: TAILSCALE_ENGINE) }
    val origin = engineOrigin(address)
    Label("Audio similarity", size = 18)
    if (api.account.user.isBlank()) {
        Text("Audio similarity requires a Navidrome username and password.")
        return
    }
    var personal by remember(api.account.scope) { mutableStateOf(prefs.getBoolean("personalized", false)) }
    var resetting by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val jobs = rememberCoroutineScope()
    fun personalize(value: Boolean) {
        personal = value
        prefs.edit().putBoolean("personalized", value).remove("pendingFeedback")
            .putLong("refresh", System.nanoTime()).apply()
    }
    fun save(value: String?) {
        if (value == null) personalize(false)
        prefs.edit().putString("audioEngine", value).putLong("refresh", System.nanoTime()).apply()
        saved = value
    }
    if (saved != null) {
        Text("Enabled · $saved\nUses local recommendations when unavailable.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Personalized learning", Modifier.weight(1f))
            Switch(personal, { personalize(it) }, enabled = !resetting)
        }
        Text("Send selections, replays, completions and enabled skips to this engine. Turning this off discards unsent events and stops using the server profile on this device.")
        TextButton(onClick = { confirmReset = true }, enabled = !resetting) {
            Text("Erase server listening history")
        }
        if (result.isNotBlank()) Text(result)
        if (confirmReset) AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Erase listening history?") },
            text = { Text("Deletes this account’s engine feedback across devices and turns off learning here. Navidrome favorites stay unchanged.") },
            dismissButton = { TextButton({ confirmReset = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton({
                    confirmReset = false
                    personalize(false)
                    resetting = true
                    val origin = saved!!
                    jobs.launch {
                        result = if (AudioEngine(api.account).resetFeedback(origin))
                            "Server history erased" else "Could not erase server history. Retry when connected."
                        resetting = false
                    }
                }) { Text("Erase") }
            },
        )
        OutlinedButton(onClick = { save(null) }, enabled = !resetting) { Text("Disable audio similarity") }
    } else {
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text("Engine URL") },
            singleLine = true,
            isError = origin == null,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Use the default address with Tailscale connected or a trusted HTTPS origin. Enabling sends your Navidrome username, password and recent song IDs to this server.")
        OutlinedButton(enabled = origin != null, onClick = { save(origin) }) {
            Text("Enable audio similarity")
        }
    }
}
