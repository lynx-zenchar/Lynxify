@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package music.grove

import android.content.SharedPreferences
import androidx.media3.common.*
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.*
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.*
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import kotlinx.coroutines.*

fun Entry.media(api: Api) =
    MediaItem.Builder()
        .setMediaId(id)
        .setUri(
            endpoint(api.account.scope, "stream", "id" to id)
                .newBuilder()
                .apply {
                    val rate = api.store?.prefs?.getInt("rate", 0) ?: 0
                    if (rate > 0) addQueryParameter("maxBitRate", rate.toString())
                }
                .build()
                .toString()
        )
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setTitle(title)
                .setArtist(sub)
                .setExtras(
                    android.os.Bundle().apply {
                        putString("art", art)
                        putBoolean("liked", liked)
                    }
                )
                .build()
        )
        .build()

fun MediaItem.entry() =
    with(mediaMetadata) {
        Entry(
            Kind.Song,
            mediaId,
            title.toString(),
            artist.toString(),
            extras?.getString("art").orEmpty(),
            extras?.getBoolean("liked") == true,
        )
    }

class Playback : MediaLibraryService(), Player.Listener {
    private lateinit var session: MediaLibrarySession
    private lateinit var cache: SimpleCache
    private lateinit var database: StandaloneDatabaseProvider
    private lateinit var player: ExoPlayer
    private lateinit var factory: DataSource.Factory
    private val jobs = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val car by lazy { Car(this) }
    private val vault by lazy { Vault(this) }
    @Volatile private var active: Api? = null
    private var other: ExoPlayer? = null
    private var fading = false
    private var fadeLength = 0L
    private var listened = 0L
    private var recorded = false
    private var switching = false
    private val accounts =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "data") switchAccount()
        }

    private fun buildPlayer(focus: Boolean) =
        ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .setAudioAttributes(AudioAttributes.DEFAULT, focus)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

    override fun onCreate() {
        super.onCreate()
        database = StandaloneDatabaseProvider(this)
        cache =
            SimpleCache(
                cacheDir.resolve("streams"),
                LeastRecentlyUsedCacheEvictor(512L * 1024 * 1024),
                database,
            )
        val stream =
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(transport { vault.read() }))
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val sources = DefaultDataSource.Factory(this, stream)
        factory =
            ResolvingDataSource.Factory(sources) { spec ->
                val uri = spec.uri
                val scope = uri.pathSegments.firstOrNull()
                val id = uri.getQueryParameter("id")
                if (scope == null || id == null || scope != active?.account?.scope)
                    throw java.io.IOException("Invalid account")
                val file = Store(this, scope).file(id)
                if (file.isFile) spec.withUri(android.net.Uri.fromFile(file)) else spec
            }
        player = buildPlayer(true)
        player.addListener(this)
        session = MediaLibrarySession.Builder(this, player, car).build()
        getSharedPreferences("session", 0).registerOnSharedPreferenceChangeListener(accounts)
        switchAccount()
        jobs.launch {
            var last = android.os.SystemClock.elapsedRealtime()
            var saved = last
            while (isActive) {
                delay(100)
                val now = android.os.SystemClock.elapsedRealtime()
                if (player.isPlaying) {
                    listened += (now - last).coerceAtMost(250)
                    if (
                        !recorded &&
                            player.duration > 0 &&
                            listened >= minOf(player.duration / 2, 240000L)
                    ) {
                        recorded = true
                        record()
                    }
                    if (now - saved >= 5000) {
                        save(false)
                        saved = now
                    }
                    fade()
                } else cancelOverlap()
                last = now
            }
        }
    }

    private fun record() {
        val api = active ?: return
        val e = player.currentMediaItem?.entry() ?: return
        jobs.launch(Dispatchers.IO) {
            runCatching {
                val store = api.store!!
                store.put("History", e.id, e.json().toString())
                if (store.prefs.getBoolean("report", false))
                    api.call("scrobble", "id" to e.id, "submission" to "true")
            }
        }
    }

    private fun switchAccount() {
        val a = vault.read()
        if (active?.account?.scope == a?.scope) return
        save(true)
        switching = true
        cancelOverlap()
        player.pause()
        player.stop()
        player.clearMediaItems()
        active = a?.let { Api(it, store = Store(this, it.scope)) }
        active?.let { api ->
            val prefs = api.store!!.prefs
            val rows =
                runCatching { decode(prefs.getString("queue", "[]")!!) }.getOrDefault(emptyList())
            if (rows.isNotEmpty()) {
                player.setMediaItems(
                    rows.map { it.media(api) },
                    prefs.getInt("index", 0).coerceIn(rows.indices),
                    prefs.getLong("position", 0L),
                )
                player.pause()
            }
        }
        switching = false
    }

    private fun save(full: Boolean) {
        if (switching) return
        val edit = active?.store?.prefs?.edit() ?: return
        if (full)
            edit.putString(
                "queue",
                List(player.mediaItemCount) { player.getMediaItemAt(it).entry() }.encode(),
            )
        edit
            .putInt("index", player.currentMediaItemIndex)
            .putLong("position", player.currentPosition)
            .apply()
    }

    override fun onEvents(p: Player, events: Player.Events) {
        if (p !== player || switching) return
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            listened = 0
            recorded = false
        }
        if (
            events.containsAny(
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED,
            ) || !p.isPlaying
        ) {
            cancelOverlap()
            save(events.contains(Player.EVENT_TIMELINE_CHANGED))
        }
    }

    private fun cancelOverlap() {
        other?.release()
        other = null
        if (fading) player.volume = 1f
        fading = false
    }

    private fun fade() {
        if (fading) {
            val fraction = fadeFraction(player.currentPosition, fadeLength)
            player.volume = fraction
            other?.volume = 1f - fraction
            if (fraction >= 1f || other?.isPlaying != true) cancelOverlap()
            return
        }
        val length = (active?.store?.prefs?.getInt("fade", 0) ?: 0) * 1000L
        val left = player.duration - player.currentPosition
        if (length == 0L) {
            cancelOverlap()
            return
        }
        if (
            player.shuffleModeEnabled ||
                player.repeatMode == Player.REPEAT_MODE_ONE ||
                player.nextMediaItemIndex == C.INDEX_UNSET ||
                player.duration <= length * 2 ||
                left !in 1..length + 4000L
        )
            return
        val next =
            other
                ?: buildPlayer(false).also { preload ->
                    preload.volume = 0f
                    preload.repeatMode = player.repeatMode
                    preload.setMediaItems(
                        List(player.mediaItemCount) { player.getMediaItemAt(it) },
                        player.nextMediaItemIndex,
                        0,
                    )
                    preload.prepare()
                    other = preload
                }
        if (left > length || next.playbackState != Player.STATE_READY || left < 300) return
        // Hand control to the incoming deck while the outgoing track finishes.
        val old = player
        old.removeListener(this)
        old.setPauseAtEndOfMediaItems(true)
        old.setAudioAttributes(AudioAttributes.DEFAULT, false)
        next.setAudioAttributes(AudioAttributes.DEFAULT, true)
        player = next
        other = old
        fading = true
        fadeLength = left
        listened = 0
        recorded = false
        session.setPlayer(next)
        next.play()
        next.addListener(this)
        save(false)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        if (
            controllerInfo.uid == android.os.Process.myUid() ||
                controllerInfo.isTrusted ||
                controllerInfo.packageName == "com.google.android.projection.gearhead"
        )
            session
        else null

    override fun onDestroy() {
        getSharedPreferences("session", 0).unregisterOnSharedPreferenceChangeListener(accounts)
        save(true)
        jobs.cancel()
        car.executor.shutdownNow()
        cancelOverlap()
        player.release()
        session.release()
        cache.release()
        database.close()
        super.onDestroy()
    }
}
