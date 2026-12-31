package music.grove

import android.content.Context
import android.database.sqlite.*
import androidx.work.*
import java.io.File
import java.util.UUID
import okhttp3.Request
import org.json.JSONArray

fun Entry.json() =
    JSONArray(
        listOf(
            kind.name,
            id,
            title,
            sub,
            art,
            liked,
            artistId,
            albumId,
            album,
            release,
            added,
            played,
            plays,
            sourceId,
            sourceTitle,
            sourceArt,
            genres,
            bpm,
            rating,
            automatic,
            durationMs,
        )
    )

fun JSONArray.track() =
    Entry(
        Kind.valueOf(getString(0)),
        getString(1),
        getString(2),
        getString(3),
        getString(4),
        getBoolean(5),
        optString(6),
        optString(7),
        optString(8),
        optString(9),
        optString(10),
        optString(11),
        optInt(12),
        optString(13),
        optString(14),
        optString(15),
        optString(16),
        optInt(17),
        optInt(18),
        optBoolean(19),
        optLong(20),
    )

fun List<Entry>.encode() = JSONArray(map { it.json() }).toString()

fun decode(text: String) = JSONArray(text).run { List(length()) { getJSONArray(it).track() } }

class Catalog private constructor(context: Context) :
    SQLiteOpenHelper(context, "library.db", null, 1) {
    companion object {
        private var instance: Catalog? = null

        @Synchronized
        fun get(c: Context) = instance ?: Catalog(c.applicationContext).also { instance = it }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE library(scope TEXT, section TEXT, item TEXT, data TEXT, PRIMARY KEY(scope,section,item))"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
}

class Store(val context: Context, val scope: String) {
    val prefs = context.getSharedPreferences(scope, 0)
    private val db
        get() = Catalog.get(context).writableDatabase

    private val directory = context.noBackupFilesDir.resolve(scope)

    fun file(id: String) = directory.resolve(UUID.nameUUIDFromBytes(id.toByteArray()).toString())

    fun put(section: String, id: String, data: String) =
        db.execSQL(
            "INSERT OR REPLACE INTO library VALUES(?,?,?,?)",
            arrayOf(scope, section, id, data),
        )

    fun get(section: String, id: String) =
        db.rawQuery(
                "SELECT data FROM library WHERE scope=? AND section=? AND item=?",
                arrayOf(scope, section, id),
            )
            .use { if (it.moveToNext()) it.getString(0) else null }

    fun entries(section: String) =
        db.rawQuery(
                "SELECT data FROM library WHERE scope=? AND section=? ORDER BY rowid DESC",
                arrayOf(scope, section),
            )
            .use { buildList { while (it.moveToNext()) add(JSONArray(it.getString(0)).track()) } }

    fun cancelPending() {
        WorkManager.getInstance(context).cancelAllWorkByTag(scope)
        db.delete("library", "scope=? AND section='pending'", arrayOf(scope))
    }

    fun forget() {
        cancelPending()
        db.delete("library", "scope=?", arrayOf(scope))
        directory.listFiles()?.forEach { it.delete() }
        prefs.edit().clear().apply()
    }

    fun remove(id: String) {
        val f = file(id)
        check(!f.exists() || f.delete())
        db.delete("library", "scope=? AND section='Downloads' AND item=?", arrayOf(scope, id))
    }

    fun enqueue(tracks: List<Entry>) {
        val wm = WorkManager.getInstance(context)
        tracks
            .distinctBy { it.id }
            .forEach {
                if (!file(it.id).exists()) {
                    put("pending", it.id, it.json().toString())
                    val task =
                        OneTimeWorkRequestBuilder<SaveTrack>()
                            .setInputData(workDataOf("scope" to scope, "id" to it.id))
                            .setConstraints(
                                Constraints.Builder()
                                    .setRequiredNetworkType(
                                        if (prefs.getBoolean("unmetered", false))
                                            NetworkType.UNMETERED
                                        else NetworkType.CONNECTED
                                    )
                                    .build()
                            )
                            .addTag(scope)
                            .build()
                    wm.enqueueUniqueWork(scope + ":" + it.id, ExistingWorkPolicy.KEEP, task)
                }
            }
    }

    fun download(api: Api, e: Entry) {
        check(api.account.scope == scope)
        directory.mkdirs()
        val file = file(e.id)
        val temp = File.createTempFile("track", ".part", directory)
        try {
            val req =
                Request.Builder()
                    .url(endpoint(scope, "download", "id" to e.id, "format" to "raw"))
                    .build()
            api.client.newCall(req).execute().use { res ->
                val body = checkNotNull(res.body)
                val type = body.contentType()
                check(
                    res.isSuccessful &&
                        type?.type != "text" &&
                        type?.subtype !in listOf("json", "xml")
                )
                val count =
                    body.byteStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                check(count > 0 && (body.contentLength() < 0 || body.contentLength() == count))
            }
            check(get("pending", e.id) != null)
            check(temp.renameTo(file))
            put("Downloads", e.id, e.json().toString())
            db.delete("library", "scope=? AND section='pending' AND item=?", arrayOf(scope, e.id))
        } finally {
            temp.delete()
        }
    }

    fun cached(key: String, fetch: () -> List<Entry>): List<Entry> {
        return try {
            fetch().also { put("pages", key, it.encode()) }
        } catch (ex: java.io.IOException) {
            get("pages", key)?.let(::decode) ?: throw ex
        }
    }
}

class SaveTrack(c: Context, params: WorkerParameters) : Worker(c, params) {
    override fun doWork(): Result {
        val scope = inputData.getString("scope") ?: return Result.failure()
        val id = inputData.getString("id") ?: return Result.failure()
        val store = Store(applicationContext, scope)
        val a = Vault(applicationContext).profile(scope) ?: return Result.failure()
        return try {
            val e = JSONArray(store.get("pending", id) ?: return Result.failure()).track()
            store.download(Api(a), e)
            Result.success()
        } catch (ex: java.io.IOException) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (ex: Exception) {
            Result.failure()
        }
    }
}

fun Store.localSearch(query: String, start: Int): List<Entry> {
    val seen = mutableSetOf<String>()
    return sequence {
            yieldAll(entries("Downloads"))
            var offset = 0
            while (true) {
                val page = get("pages", "Songs:$offset")?.let(::decode) ?: break
                if (page.isEmpty()) break
                yieldAll(page)
                if (page.size < 80) break
                offset += 80
            }
        }
        .filter {
            seen.add(it.id) && (it.title.contains(query, true) || it.sub.contains(query, true))
        }
        .drop(start)
        .take(80)
        .toList()
}

fun Api.syncLibrary() {
    val local = store!!
    for (section in listOf("Songs", "Albums")) {
        var offset = 0
        val firstIds = mutableSetOf<String>()
        while (true) {
            val page =
                if (section == "Songs") search("", offset, true)
                else albums("alphabeticalByName", offset)
            if (page.isNotEmpty()) check(firstIds.add(page.first().id))
            local.put("pages", "$section:$offset", page.encode())
            if (page.size < 80) break
            offset += 80
        }
    }
    local.put("pages", "Artists:0", artists().encode())
    local.put("pages", "Favorites:0", favorites().encode())
    local.put("pages", "Playlists:0", playlists().encode())
}
