package music.grove

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.*
import org.json.JSONObject

private val curves =
    mapOf(
        "Flat" to listOf(0, 0, 0, 0, 0),
        "Bass" to listOf(5, 3, 0, 0, 0),
        "Vocals" to listOf(-3, -1, 3, 3, 0),
        "Rock" to listOf(4, 1, -2, 2, 4),
        "Treble" to listOf(0, 0, 0, 3, 5),
    )

@Composable
fun EqualizerPanel(store: Store) {
    val bands by audioBands.collectAsState()
    val prefs = store.prefs
    var enabled by remember { mutableStateOf(prefs.getBoolean("dsp.enabled", false)) }
    var presetName by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    val custom = remember(revision) { prefs.all.keys.filter { it.startsWith("curve:") }.sorted() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Label("Enable audio effects") }
        Switch(
            enabled,
            {
                enabled = it
                prefs.edit().putBoolean("dsp.enabled", it).apply()
            },
        )
    }
    if (!bands.attached) {
        Text("Start a track to detect the audio session and available effects.", color = Grey)
        return
    }
    if (bands.frequencies.isEmpty())
        Text("This audio session does not expose equalizer bands.", color = Grey)
    val keys = bands.frequencies.map { it.toString() } + listOf("pre", "bass", "loud")
    fun load(name: String) {
        val curve = curves[name]
        val saved = if (curve == null) JSONObject(prefs.getString(name, "{}")!!) else JSONObject()
        val edit = prefs.edit()
        keys.forEachIndexed { i, key ->
            val level =
                if (curve != null && i < bands.frequencies.size) {
                    val position = i * 4f / (bands.frequencies.size - 1).coerceAtLeast(1)
                    (curve[position.roundToInt()] * 100).coerceIn(bands.min, bands.max)
                } else saved.optInt(key)
            edit.putInt("dsp.$key", level)
        }
        edit.apply()
        revision++
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        curves.keys.forEach { TextButton({ load(it) }) { Text(it) } }
    }
    key(revision, bands) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            bands.frequencies.forEach { hz ->
                val name =
                    if (hz >= 1000) "${(hz/1000f).toString().removeSuffix(".0")} k" else "$hz"
                var level by remember {
                    mutableIntStateOf(prefs.getInt("dsp.$hz", 0).coerceIn(bands.min, bands.max))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("%+.1f".format(level / 100f), if (enabled) Green else Grey, 12)
                    BandSlider(name, level, bands.min, bands.max, enabled) {
                        level = it
                        prefs.edit().putInt("dsp.$hz", it).apply()
                    }
                    Label(if (hz >= 1000) name + "Hz" else name + " Hz", Grey, 12)
                }
            }
        }
        @Composable
        fun gain(name: String, key: String, min: Int, max: Int, suffix: String) {
            var value by remember {
                mutableIntStateOf(prefs.getInt("dsp.$key", 0).coerceIn(min, max))
            }
            Label("$name   $value$suffix", size = 15)
            Slider(
                value.toFloat(),
                {
                    value = it.roundToInt()
                    prefs.edit().putInt("dsp.$key", value).apply()
                },
                valueRange = min.toFloat()..max.toFloat(),
                enabled = enabled,
            )
        }
        gain("Preamp", "pre", -12, if (bands.loudness) 6 else 0, " dB")
        if (bands.bass) gain("Bass boost", "bass", 0, 1000, " / 1000")
        if (bands.loudness) gain("Loudness", "loud", 0, 6, " dB")
    }
    LynxifyField(presetName, { presetName = it.take(32) }, "Preset name")
    TextButton(
        {
            val obj = JSONObject()
            keys.forEach { obj.put(it, prefs.getInt("dsp.$it", 0)) }
            prefs.edit().putString("curve:" + presetName.trim(), obj.toString()).apply()
            presetName = ""
            revision++
        },
        enabled = presetName.isNotBlank(),
    ) {
        Text("Save current preset")
    }
    custom.forEach { name ->
        Row {
            TextButton({ load(name) }, Modifier.weight(1f)) { Text(name.removePrefix("curve:")) }
            TextButton({
                prefs.edit().remove(name).apply()
                revision++
            }) {
                Text("Delete")
            }
        }
    }
}

@Composable
private fun BandSlider(
    name: String,
    value: Int,
    min: Int,
    max: Int,
    enabled: Boolean,
    set: (Int) -> Unit,
) {
    val fraction = (value - min).toFloat() / (max - min).coerceAtLeast(1)
    fun adjust(y: Float, height: Int) {
        if (enabled)
            set(
                (min + (max - min) * (1 - (y - 16f) / (height - 32f)).coerceIn(0f, 1f)).roundToInt()
            )
    }
    Canvas(
        Modifier.size(52.dp, 150.dp)
            .semantics {
                contentDescription = "$name Hz"
                progressBarRangeInfo = ProgressBarRangeInfo(value / 100f, min / 100f..max / 100f)
                setProgress {
                    if (enabled) set((it * 100).roundToInt().coerceIn(min, max))
                    enabled
                }
            }
            .pointerInput(enabled, min, max) { detectTapGestures { adjust(it.y, size.height) } }
            .pointerInput(enabled, min, max) {
                detectVerticalDragGestures { event, _ -> adjust(event.position.y, size.height) }
            }
    ) {
        val center = size.width / 2
        val y = 16f + (size.height - 32f) * (1 - fraction)
        drawLine(
            Color.DarkGray,
            Offset(center, 16f),
            Offset(center, size.height - 16f),
            4.dp.toPx(),
        )
        drawLine(
            if (enabled) Green else Grey,
            Offset(center, size.height / 2),
            Offset(center, y),
            4.dp.toPx(),
        )
        drawCircle(if (enabled) Color.White else Grey, 7.dp.toPx(), Offset(center, y))
    }
}
