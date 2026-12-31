package music.grove

import android.content.SharedPreferences
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

data class ListenEvent(
    val song: String, val kind: String, val id: String = UUID.randomUUID().toString(),
) {
    fun json(): JSONObject = JSONObject().put("song_id", song).put("kind", kind).put("event_id", id)
}

internal fun playbackOutcome(elapsed: Long, duration: Long, allowSkip: Boolean): String? = when {
    duration <= 0 || elapsed <= 0 -> null
    elapsed >= duration * 0.9 -> "complete"
    allowSkip && elapsed < minOf(30000L, duration / 4) -> "skip"
    else -> null
}

internal fun pendingEvents(raw: String?): List<ListenEvent> = runCatching {
    val array = JSONArray(raw ?: "[]")
    List(array.length()) {
        val item = array.getJSONObject(it)
        ListenEvent(item.getString("song_id"), item.getString("kind"), item.getString("event_id"))
    }
}.getOrDefault(emptyList())

// Playback and preference changes run on the main dispatcher. Network I/O is asynchronous.
internal class Feedback(
    private val engine: AudioEngine,
    private val endpoint: () -> String?,
    private val read: () -> String?,
    private val write: (String?) -> Unit,
) {
    constructor(prefs: SharedPreferences, engine: AudioEngine) : this(
        engine,
        { if (prefs.getBoolean("personalized", false)) prefs.getString("audioEngine", null) else null },
        { prefs.getString("pendingFeedback", null) },
        { prefs.edit().putString("pendingFeedback", it).apply() },
    )

    private var sync: Job? = null
    private var retryAt = 0L

    private fun pending() = pendingEvents(read())

    private fun save(events: List<ListenEvent>) {
        val raw = if (events.isEmpty()) null else JSONArray(events.takeLast(250).map { it.json() }).toString()
        write(raw)
    }

    fun add(song: Entry, kind: String) {
        if (endpoint() != null && song.id.length in 1..128) {
            save(pending() + ListenEvent(song.id, kind))
        }
    }

    fun cancel() { sync?.cancel() }

    fun update(scope: CoroutineScope, now: Long, online: Boolean) {
        val origin = endpoint()
        if (origin == null) {
            cancel()
            return
        }
        if (!online || now < retryAt || sync?.isActive == true || read() == null) return
        val batch = pending().take(25)
        if (batch.isEmpty()) return
        retryAt = now + 30000
        sync = scope.launch {
            if (engine.sendFeedback(origin, batch)) {
                ensureActive()
                val sent = batch.map { it.id }.toSet()
                save(pending().filterNot { it.id in sent })
                retryAt = now + 5000
            }
        }
    }
}
