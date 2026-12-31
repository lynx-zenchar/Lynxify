package music.grove

import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import music.grove.Kind.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

fun endpoint(scope: String, method: String, vararg args: Pair<String, String>) =
    "https://grove.invalid/"
        .toHttpUrl()
        .newBuilder()
        .addPathSegment(scope)
        .addPathSegment(method)
        .apply { args.forEach { (k, v) -> addQueryParameter(k, v) } }
        .build()

// Only the network transport sees credentials. Caches and the media session use scoped aliases.
fun transport(account: () -> Account?) =
    OkHttpClient.Builder()
        .followRedirects(false)
        .addInterceptor { chain ->
            val req = chain.request()
            val url = req.url
            val a = account() ?: throw IOException("Signed out")
            if (url.host != "grove.invalid" || url.pathSegments.first() != a.scope)
                throw IOException("Invalid session")
            val target =
                a.base()
                    .newBuilder()
                    .addPathSegment(url.pathSegments.last() + ".view")
                    .encodedQuery(url.encodedQuery)
                    .addQueryParameter("v", "1.16.1")
                    .addQueryParameter("c", "Lynxify")
                    .addQueryParameter("f", "json")
            if (a.user.isBlank()) target.addQueryParameter("apiKey", a.secret)
            else {
                val salt = UUID.randomUUID().toString().replace("-", "")
                val token =
                    MessageDigest.getInstance("MD5")
                        .digest((a.secret + salt).toByteArray())
                        .joinToString("") { "%02x".format(it) }
                target
                    .addQueryParameter("u", a.user)
                    .addQueryParameter("s", salt)
                    .addQueryParameter("t", token)
            }
            chain
                .proceed(req.newBuilder().url(target.build()).build())
                .newBuilder()
                .request(req)
                .build()
        }
        .build()

private fun JSONObject.rows(name: String): List<JSONObject> {
    val a = optJSONArray(name) ?: return emptyList()
    return List(a.length()) { a.getJSONObject(it) }
}

fun JSONObject.entries(kind: Kind, key: String = kind.name.lowercase()) =
    rows(key).map {
        Entry(
            kind,
            it.getString("id"),
            it.optString("title", it.optString("name")),
            when (kind) {
                Artist -> "${it.optInt("albumCount")} albums"
                Playlist -> "${it.optInt("songCount")} tracks"
                else -> it.optString("artist")
            },
            it.optString("coverArt"),
            it.has("starred"),
            it.optString("artistId").ifBlank {
                it.optJSONArray("artists")?.optJSONObject(0)?.optString("id").orEmpty()
            },
            it.optString("albumId"),
            it.optString("album"),
            it.releaseDate(),
            it.optString("created"),
            it.optString("played"),
            it.optInt("playCount"),
            genres =
                (it.rows("genres").map { g -> g.optString("name") } + it.optString("genre"))
                    .joinToString(";"),
            bpm = it.optInt("bpm"),
            rating = it.optInt("userRating"),
            durationMs = it.optInt("duration").coerceAtLeast(0) * 1000L,
        )
    }

class Api(
    val account: Account,
    val client: OkHttpClient = transport { account },
    val store: Store? = null,
) {
    fun art(id: String) =
        endpoint(account.scope, "getCoverArt", "id" to id, "size" to "800").toString()

    fun call(method: String, vararg args: Pair<String, String>): JSONObject {
        val req = Request.Builder().url(endpoint(account.scope, method, *args)).build()
        client.newCall(req).execute().use {
            if (!it.isSuccessful) error("HTTP ${it.code}")
            val data = JSONObject(it.body!!.string()).getJSONObject("subsonic-response")
            if (data.optString("status") != "ok")
                error(data.optJSONObject("error")?.optString("message") ?: "Request failed")
            return data
        }
    }

    fun albums(type: String, offset: Int = 0, size: Int = 80) =
        call("getAlbumList2", "type" to type, "offset" to "$offset", "size" to "$size")
            .getJSONObject("albumList2")
            .entries(Album)

    fun artists() =
        call("getArtists").getJSONObject("artists").rows("index").flatMap { it.entries(Artist) }

    fun search(
        q: String,
        offset: Int = 0,
        songsOnly: Boolean = false,
        limit: Int = 80,
    ): List<Entry> {
        val count = if (songsOnly) "0" else "80"
        val result =
            call(
                    "search3",
                    "query" to q,
                    "songCount" to limit.toString(),
                    "artistCount" to count,
                    "albumCount" to count,
                    "songOffset" to "$offset",
                    "artistOffset" to "$offset",
                    "albumOffset" to "$offset",
                )
                .getJSONObject("searchResult3")
        return result.entries(Song) + result.entries(Artist) + result.entries(Album)
    }

    fun favorites() =
        call("getStarred2").getJSONObject("starred2").run {
            entries(Song) + entries(Album) + entries(Artist)
        }

    fun playlists() = call("getPlaylists").getJSONObject("playlists").entries(Playlist)

    fun detail(e: Entry) =
        call("get" + e.kind.name, "id" to e.id).getJSONObject(e.kind.name.lowercase()).run {
            when (e.kind) {
                Artist -> entries(Album).ordered("Oldest release")
                Playlist -> entries(Song, "entry")
                else -> entries(Song)
            }
        }

    fun favorite(e: Entry, on: Boolean) {
        val key =
            when (e.kind) {
                Album -> "albumId"
                Artist -> "artistId"
                else -> "id"
            }
        call(if (on) "star" else "unstar", key to e.id)
    }

    fun lyrics(song: Entry): List<Line> {
        val synced =
            try {
                lyrics(song.id)
            } catch (e: IllegalStateException) {
                emptyList()
            } catch (e: org.json.JSONException) {
                emptyList()
            }
        if (synced.isNotEmpty()) return synced
        val plain =
            call("getLyrics", "artist" to song.sub, "title" to song.title)
                .optJSONObject("lyrics")
                ?.optString("value")
                .orEmpty()
        return plain.lines().filter { it.isNotBlank() }.map { Line(-1, it) }
    }

    fun lyrics(id: String): List<Line> {
        val sets =
            call("getLyricsBySongId", "id" to id)
                .getJSONObject("lyricsList")
                .rows("structuredLyrics")
        val set =
            sets.firstOrNull { it.optBoolean("synced") } ?: sets.firstOrNull() ?: return emptyList()
        return set.rows("line").map {
            Line(
                if (it.has("start")) it.getLong("start") + set.optLong("offset") else -1L,
                it.optString("value"),
            )
        }
    }
}

fun Api.queue(): Triple<List<Entry>, Int, Long> {
    val q = call("getPlayQueue").getJSONObject("playQueue")
    val tracks = q.entries(Kind.Song, "entry")
    return Triple(
        tracks,
        tracks.indexOfFirst { it.id == q.optString("current") }.coerceAtLeast(0),
        q.optLong("position"),
    )
}

fun Api.saveQueue(tracks: List<Entry>, index: Int, ms: Long) {
    // Form data keeps large queues out of the request URL.
    val form = FormBody.Builder()
    tracks.forEach { form.add("id", it.id) }
    form.add("current", tracks[index].id).add("position", ms.toString())
    post("savePlayQueue", form.build())
}

fun Api.reorder(playlist: Entry, original: List<Entry>, from: Int, to: Int) {
    require(detail(playlist).map { it.id } == original.map { it.id })
    val tracks = original.toMutableList()
    tracks.add(to, tracks.removeAt(from))
    val form = FormBody.Builder().add("playlistId", playlist.id).add("name", playlist.title)
    tracks.forEach { form.add("songId", it.id) }
    post("createPlaylist", form.build())
}

fun Api.post(method: String, form: FormBody) {
    val req = Request.Builder().url(endpoint(account.scope, method)).post(form).build()
    client.newCall(req).execute().use {
        check(
            it.isSuccessful &&
                JSONObject(it.body!!.string())
                    .getJSONObject("subsonic-response")
                    .getString("status") == "ok"
        )
    }
}
