package music.grove

import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import music.grove.Kind.Song

private val catalogLock = Mutex()
private var cachedScope = ""
private var expires = 0L
private var library = emptyList<Entry>()

suspend fun Api.discoverySongs() =
    withContext(Dispatchers.IO) {
        catalogLock.withLock {
            if (cachedScope != account.scope || expires < SystemClock.elapsedRealtime()) {
                val all = mutableListOf<Entry>()
                val starts = mutableSetOf<String>()
                while (true) {
                    ensureActive()
                    val page = search("", all.size, true, 500)
                    if (page.isEmpty() || !starts.add(page.first().id)) break
                    all += page
                    if (page.size < 80) break
                }
                cachedScope = account.scope
                expires = SystemClock.elapsedRealtime() + 600000
                library = all
            }
            library
        }
    }

suspend fun Api.topSongs(artist: Entry) =
    withContext(Dispatchers.IO) {
        val db = store!!
        val songs =
            runCatching { discoverySongs() }
                .getOrElse { db.entries("Downloads").filter { db.file(it.id).isFile } }
        ensureActive()
        val counts =
            db.entries("History").associate { it.id to db.prefs.getInt("plays." + it.id, 1) }
        val popular =
            runCatching {
                    call("getTopSongs", "artist" to artist.title, "count" to "50")
                        .getJSONObject("topSongs")
                        .entries(Song)
                }
                .getOrDefault(emptyList())
        topTracks(artist, songs, counts, popular)
    }

fun Player.tailStart(): Int {
    var i = mediaItemCount
    while (i > currentMediaItemIndex + 1 && getMediaItemAt(i - 1).entry().automatic) i--
    return i
}

internal fun canAutoplay(
    enabled: Boolean,
    repeatMode: Int,
    shuffle: Boolean,
    online: Boolean,
    downloads: Boolean,
    manualRemaining: Int,
) = enabled && repeatMode == Player.REPEAT_MODE_OFF && !shuffle &&
    (online || downloads) && manualRemaining == 0

class Autoplay(private val api: Api) {
    private val store = api.store!!
    private val prefs = store.prefs
    private val network = store.context.getSystemService(ConnectivityManager::class.java)
    private var job: Job? = null
    private var signature: List<Any?>? = null
    private var retry = 0L
    private val recent = mutableListOf<Entry>()
    private var lastDuration = 0L
    private var lastNetworkCheck = 0L
    private var online = true
    private val audio = AudioEngine(api.account)
    private val learning = Feedback(prefs, audio)
    private var completed = false
    private var pendingStart: String? = null
    private var index: Pair<List<Entry>, MetadataProvider>? = null

    @Synchronized
    private fun engineFor(songs: List<Entry>): MetadataProvider {
        index?.let { if (it.first === songs) return it.second }
        return MetadataProvider(songs).also { index = songs to it }
    }

    fun close() {
        job?.cancel()
        learning.cancel()
    }

    private fun learn(song: Entry, delta: Int) {
        val key = "taste." + song.id
        prefs.edit().putInt(key, (prefs.getInt(key, 0) + delta).coerceIn(-5, 5)).apply()
    }

    fun progress(p: Player, elapsed: Long) {
        val song = recent.lastOrNull() ?: return
        if (p.duration > 0) lastDuration = p.duration
        pendingStart?.let { learning.add(song, it) }
        pendingStart = null
        if (!completed && playbackOutcome(elapsed, lastDuration, false) == "complete") {
            learning.add(song, "complete")
            completed = true
        }
    }

    fun transition(p: Player, elapsed: Long, reason: Int? = null) {
        val song = p.currentMediaItem?.entry()
        val old = recent.lastOrNull()
        val selected = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
        if (old != null && song != null && elapsed > 0) {
            if (!completed) {
                playbackOutcome(elapsed, lastDuration, selected && prefs.getBoolean("learn", true))
                    ?.let { learning.add(old, it) }
            }
            when {
                lastDuration > 0 && elapsed >= lastDuration / 2 -> learn(old, 2)
                !prefs.getBoolean("learn", true) -> Unit
                elapsed < 10000 -> learn(old, -3)
                elapsed < lastDuration / 4 -> learn(old, -1)
            }
        }
        completed = false
        pendingStart = when {
            song == null || reason == null -> null
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "replay"
            selected && recent.any { it.id == song.id } -> "replay"
            selected && !song.automatic -> "select"
            else -> null
        }
        if (song != null) {
            prefs.edit().remove("omit").apply()
            if (!song.automatic && p.playWhenReady) learn(song, 1)
            recent += song
            if (recent.size > 50) recent.removeAt(0)
        }
        lastDuration = 0
        signature = null
    }

    fun update(p: Player, scope: CoroutineScope, now: Long) {
        if (now - lastNetworkCheck > 2000) {
            online = network?.activeNetwork != null
            lastNetworkCheck = now
        }
        learning.update(scope, now, online)
        if (p.mediaItemCount == 0) {
            signature = null
            job?.cancel()
            return
        }
        if (p.duration > 0) lastDuration = p.duration
        val stamp = prefs.getLong("refresh", 0)
        val state =
            listOf(
                p.mediaItemCount,
                p.currentMediaItemIndex,
                p.repeatMode,
                p.shuffleModeEnabled,
                stamp,
                online,
            )
        if (signature == state && (retry == 0L || now < retry)) return
        signature = state
        retry = 0
        job?.cancel()
        // Bound the played radio history without trimming explicit queue entries.
        val expired = p.currentMediaItemIndex - 51
        if (expired >= 0 && p.getMediaItemAt(expired).entry().automatic) {
            p.removeMediaItem(expired)
            return
        }
        val start = p.tailStart()
        val end = p.mediaItemCount
        if (!canAutoplay(
                prefs.getBoolean("continuous", true), p.repeatMode, p.shuffleModeEnabled,
                online, prefs.getBoolean("offlinePicks", true), start - p.currentMediaItemIndex - 1,
            )
        ) {
            if (start < end) p.removeMediaItems(start, end)
            return
        }
        val history = recent.toList().ifEmpty { listOf(p.currentMediaItem!!.entry()) }
        val connected = online
        job =
            scope.launch {
                try {
                    val picks =
                        withContext(Dispatchers.IO) {
                            val origin = prefs.getString("audioEngine", null)
                            val ranking = async {
                                audio.ranked(origin.takeIf { connected }, history,
                                    prefs.getBoolean("personalized", false))
                            }
                            val remote =
                                if (connected) runCatching { api.discoverySongs() }.getOrNull()
                                else null
                            ensureActive()
                            val songs =
                                remote
                                    ?: if (prefs.getBoolean("offlinePicks", true))
                                        store.entries("Downloads").filter {
                                            store.file(it.id).isFile
                                        }
                                    else emptyList()
                            if (remote == null) ranking.cancel()
                            val engine = engineFor(songs).withAudioRanking(
                                if (remote == null) emptyList() else ranking.await()
                            )
                            ensureActive()
                            val options =
                                Preferences(
                                    if (prefs.getBoolean("artistGap", true)) 3 else 0,
                                    if (prefs.getBoolean("albumGap", true)) 5 else 0,
                                    prefs.getInt("explore", 15),
                                    prefs.getBoolean("boost", true),
                                )
                            val feedback =
                                prefs.all
                                    .filterKeys { it.startsWith("taste.") }
                                    .mapKeys { it.key.removePrefix("taste.") }
                                    .mapValues { it.value as Int }
                            val excluded = prefs.getStringSet("omit", emptySet()).orEmpty()
                            engine.suggest(history, excluded, feedback, options).ifEmpty {
                                if (excluded.size > 1)
                                    engine.suggest(history, emptySet(), feedback, options)
                                else emptyList()
                            }
                        }
                    if (
                        signature != state ||
                            prefs.getLong("refresh", 0) != stamp ||
                            p.mediaItemCount != end ||
                            p.repeatMode != state[2] ||
                            p.shuffleModeEnabled != state[3] ||
                            p.tailStart() != start ||
                            p.currentMediaItemIndex != state[1]
                    )
                        return@launch
                    if (picks.isEmpty()) retry = SystemClock.elapsedRealtime() + 30000
                    if (
                        picks.map { it.id } !=
                            (start until end).map { p.getMediaItemAt(it).mediaId }
                    ) {
                        val ended = p.playbackState == Player.STATE_ENDED && p.playWhenReady
                        p.replaceMediaItems(start, end, picks.map { it.media(api) })
                        signature =
                            listOf(
                                p.mediaItemCount,
                                p.currentMediaItemIndex,
                                p.repeatMode,
                                p.shuffleModeEnabled,
                                stamp,
                                connected,
                            )
                        if (ended && picks.isNotEmpty()) p.seekToDefaultPosition(start)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    retry = SystemClock.elapsedRealtime() + 30000
                    android.util.Log.w("Autoplay", "Recommendations unavailable", e)
                }
            }
    }
}
