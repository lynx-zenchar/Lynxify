@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package music.grove

import android.content.SharedPreferences
import android.media.audiofx.*
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.*
import kotlinx.coroutines.flow.MutableStateFlow

data class Bands(
    val frequencies: List<Int> = emptyList(),
    val min: Int = -1500,
    val max: Int = 1500,
    val bass: Boolean = false,
    val loudness: Boolean = false,
    val attached: Boolean = false,
)

val audioBands = MutableStateFlow(Bands())

// Each decoder has its own audio session, including both sides of an overlap.
class AudioDsp(private val deck: ExoPlayer, private val prefs: SharedPreferences) :
    Player.Listener, SharedPreferences.OnSharedPreferenceChangeListener {
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var loud: LoudnessEnhancer? = null
    private var bands = Bands()
    private var primary = false
    private var mix = 1f
    private var session = 0
    private var gain = 1f

    init {
        deck.addListener(this)
        prefs.registerOnSharedPreferenceChangeListener(this)
        onAudioSessionIdChanged(deck.audioSessionId)
    }

    fun primary(value: Boolean) {
        primary = value
        if (primary) audioBands.value = bands
    }

    fun volume(level: Float) {
        mix = level
        deck.volume = (level * gain).coerceIn(0f, 1f)
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        if (session == audioSessionId) return
        releaseEffects()
        session = audioSessionId
        if (session > 0) {
            eq = runCatching { Equalizer(0, session) }.getOrNull()
            bass = runCatching { BassBoost(0, session) }.getOrNull()
            loud = runCatching { LoudnessEnhancer(session) }.getOrNull()
            bands =
                runCatching {
                        val limits = eq?.bandLevelRange
                        Bands(
                            List(eq?.numberOfBands?.toInt() ?: 0) {
                                eq!!.getCenterFreq(it.toShort()) / 1000
                            },
                            limits?.first()?.toInt() ?: -1500,
                            limits?.last()?.toInt() ?: 1500,
                            bass?.strengthSupported == true,
                            loud != null,
                            true,
                        )
                    }
                    .getOrDefault(Bands(attached = true))
        } else bands = Bands()
        if (primary) audioBands.value = bands
        applyEffects()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
        if (key == null || key.startsWith("dsp.")) applyEffects()
    }

    private fun applyEffects() {
        val enabled = prefs.getBoolean("dsp.enabled", false)
        val pre = if (enabled) prefs.getInt("dsp.pre", 0) else 0
        gain = 10.0.pow(minOf(0, pre) / 20.0).toFloat()
        volume(mix)
        runCatching {
            eq?.let { effect ->
                if (enabled)
                    bands.frequencies.forEachIndexed { i, hz ->
                        effect.setBandLevel(
                            i.toShort(),
                            prefs.getInt("dsp.$hz", 0).coerceIn(bands.min, bands.max).toShort(),
                        )
                    }
                effect.enabled = enabled
            }
        }
        runCatching {
            val level = prefs.getInt("dsp.bass", 0)
            if (bands.bass) bass?.setStrength(level.toShort())
            bass?.enabled = enabled && bands.bass && level > 0
        }
        runCatching {
            val boost = (maxOf(0, pre) + prefs.getInt("dsp.loud", 0)).coerceAtMost(12) * 100
            loud?.setTargetGain(boost)
            loud?.enabled = enabled && boost > 0
        }
    }

    private fun releaseEffects() {
        listOfNotNull(eq, bass, loud).forEach { runCatching { it.release() } }
        eq = null
        bass = null
        loud = null
    }

    fun close() {
        deck.removeListener(this)
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        releaseEffects()
        deck.volume = 1f
        if (primary) audioBands.value = Bands()
    }
}
