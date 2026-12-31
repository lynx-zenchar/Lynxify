@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package music.grove

import android.content.Context
import androidx.media3.common.*
import androidx.media3.session.*
import androidx.media3.session.MediaLibraryService.*
import androidx.media3.session.MediaSession.ControllerInfo
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.*
import java.util.concurrent.Executors

class Car(private val context: Context) : MediaLibrarySession.Callback {
    val executor = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2))
    private val folders = listOf("Downloads", "Favorites", "Playlists", "Recent", "Albums")

    override fun onConnect(
        session: MediaSession,
        controller: ControllerInfo,
    ): MediaSession.ConnectionResult {
        val allowed =
            controller.uid == android.os.Process.myUid() ||
                controller.isTrusted ||
                controller.packageName == "com.google.android.projection.gearhead"
        return if (allowed) super.onConnect(session, controller)
        else MediaSession.ConnectionResult.reject()
    }

    private fun folder(id: String, title: String) =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private fun api(): Api? {
        val a = Vault(context).read() ?: return null
        return Api(a, store = Store(context, a.scope))
    }

    private fun <T : Any> signedOut(): LibraryResult<T> =
        LibraryResult.ofError<T>(
            SessionError(
                SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED,
                "Sign in to Lynxify on your phone.",
            )
        )

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: ControllerInfo,
        params: LibraryParams?,
    ) = Futures.immediateFuture(LibraryResult.ofItem(folder("root", "Lynxify"), params))

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
        executor.submit<LibraryResult<ImmutableList<MediaItem>>> {
            try {
                val api = api() ?: return@submit signedOut()
                val items =
                    if (parentId == "root")
                        (if (api.store!!.prefs.getBoolean("autoLocal", false)) folders.take(1)
                            else folders)
                            .map { folder(it, it) }
                    else {
                        val entries =
                            when (parentId) {
                                "Downloads" -> api.store!!.entries("Downloads")
                                "Favorites" -> api.favorites()
                                "Playlists" -> api.playlists()
                                "Recent" -> api.albums("recent")
                                "Albums" -> api.albums("alphabeticalByName", 0, 500)
                                else ->
                                    api.detail(
                                        Entry(
                                            Kind.valueOf(parentId.substringBefore(":")),
                                            parentId.substringAfter(":"),
                                            "",
                                        )
                                    )
                            }
                        entries.map { e ->
                            if (e.kind == Kind.Song) e.media(api)
                            else folder("${e.kind}:${e.id}", e.title)
                        }
                    }
                LibraryResult.ofItemList(
                    items
                        .drop((page.toLong() * pageSize).coerceAtMost(items.size.toLong()).toInt())
                        .take(pageSize),
                    params,
                )
            } catch (e: Exception) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> =
        executor.submit<LibraryResult<MediaItem>> {
            try {
                val item =
                    if (
                        mediaId in folders ||
                            mediaId == "root" ||
                            mediaId.substringBefore(":") in listOf("Album", "Artist", "Playlist")
                    )
                        folder(mediaId, mediaId)
                    else resolve(api() ?: return@submit signedOut(), mediaId)
                LibraryResult.ofItem(item, null)
            } catch (e: Exception) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

    private fun resolve(api: Api, id: String): MediaItem {
        val e =
            api.store!!.get("Downloads", id)?.let { org.json.JSONArray(it).track() }
                ?: org.json
                    .JSONObject()
                    .put(
                        "song",
                        org.json
                            .JSONArray()
                            .put(api.call("getSong", "id" to id).getJSONObject("song")),
                    )
                    .entries(Kind.Song)
                    .single()
        return e.media(api)
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: ControllerInfo,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<List<MediaItem>> {
        if (
            controller.uid == android.os.Process.myUid() &&
                mediaItems.all { it.requestMetadata.searchQuery == null }
        )
            return Futures.immediateFuture(mediaItems)
        return executor.submit<List<MediaItem>> {
            val api = api() ?: return@submit emptyList()
            mediaItems.flatMap { item ->
                val query = item.requestMetadata.searchQuery
                if (query == null) listOf(resolve(api, item.mediaId))
                else {
                    val tracks =
                        try {
                            api.search(query, songsOnly = true)
                        } catch (ex: java.io.IOException) {
                            api.store!!.localSearch(query, 0)
                        }
                    tracks.map { it.media(api) }
                }
            }
        }
    }
}
