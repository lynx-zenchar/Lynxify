package music.grove

import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.*
import music.grove.Kind.*
import org.json.JSONObject

private val accents = Regex("\\p{M}+")
private val spaces = Regex("\\s+")

fun String.key() =
    Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(accents, "")
        .trim()
        .replace(spaces, " ")

fun JSONObject.releaseDate(): String {
    for (field in listOf("originalReleaseDate", "originalReleaseYear", "releaseDate", "year")) {
        val obj = optJSONObject(field)
        val raw = optString(field)
        val year = obj?.optInt("year") ?: raw.take(4).toIntOrNull() ?: continue
        if (year !in 1000..9999) continue
        val month = obj?.optInt("month") ?: raw.substringAfter("-", "").take(2).toIntOrNull()
        val day = obj?.optInt("day") ?: raw.drop(8).take(2).toIntOrNull()
        return buildString {
            append(year)
            if (month != null && month in 1..12) {
                append("-" + month.toString().padStart(2, '0'))
                if (day != null && day in 1..31) append("-" + day.toString().padStart(2, '0'))
            }
        }
    }
    return ""
}

val sortModes =
    listOf(
        "Default",
        "A–Z",
        "Z–A",
        "Recently added",
        "Recently played",
        "Most played",
        "Oldest release",
        "Newest release",
    )

fun List<Entry>.ordered(mode: String): List<Entry> =
    when (mode) {
        "A–Z" -> sortedBy { it.title.key() }
        "Z–A" -> sortedByDescending { it.title.key() }
        "Recently added" -> sortedByDescending { it.added }
        "Recently played" -> sortedByDescending { it.played }
        "Most played" -> sortedByDescending { it.plays }
        "Oldest release" -> sortedBy { it.release.ifBlank { "~" } }
        "Newest release" -> sortedByDescending { it.release }
        else -> this
    }

// Bounded edit distance including adjacent transpositions. Avoid quadratic work on long queries.
private fun closeTo(a: String, b: String): Boolean {
    val limit = if (a.length >= 8) 2 else 1
    if (a.length !in 4..96 || kotlin.math.abs(a.length - b.length) > limit) return false
    var prev = IntArray(b.length + 1) { it }
    var older = prev
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1) { limit + 1 }
        current[0] = i
        var least = limit + 1
        for (j in maxOf(1, i - limit)..minOf(b.length, i + limit)) {
            current[j] =
                minOf(
                    prev[j] + 1,
                    current[j - 1] + 1,
                    prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
                )
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1])
                current[j] = minOf(current[j], older[j - 2] + 1)
            least = minOf(least, current[j])
        }
        if (least > limit) return false
        older = prev
        prev = current
    }
    return prev.last() <= limit
}

private fun match(q: String, name: String): Int =
    when {
        name == q -> 0
        name.startsWith(q) -> 1
        q in name -> 2
        closeTo(q, name) || (q.length >= 4 && name.split(' ').any { closeTo(q, it) }) -> 3
        else -> 9
    }

fun List<Entry>.ranked(
    input: String,
    global: Boolean = true,
    checkActive: () -> Unit = {},
): List<Entry> {
    val q = input.key()
    if (q.isEmpty()) return this
    val groups = Array(7) { mutableListOf<Entry>() }
    val related = mutableSetOf<String>()
    for ((i, e) in withIndex()) {
        if (i % 128 == 0) checkActive()
        val score = match(q, e.title.key())
        if (score < 4) {
            val slot =
                if (score == 0)
                    when (e.kind) {
                        Artist -> 0
                        Song -> 1
                        else -> 2
                    }
                else score + 2
            groups[slot].add(e)
            if (global && e.kind == Song && score == 0) related.add(e.artistId)
        } else if (e.kind in listOf(Song, Album) && match(q, e.sub.key()) < 4) groups[6].add(e)
    }
    groups[5].sortBy { kotlin.math.abs(it.title.length - q.length) }
    if (global && related.isNotEmpty()) {
        val artists = filter { it.kind == Artist && it.id.isNotBlank() && it.id in related }
        return (groups[0] + groups[1] + artists + groups.drop(2).flatten()).distinctBy {
            it.kind to it.id
        }
    }
    return groups.flatMap { it }
}

suspend fun Api.catalog(
    section: String,
    firstPage: (suspend (List<Entry>) -> Unit)? = null,
): List<Entry> =
    withContext(Dispatchers.IO) {
        val local = store!!
        if (section == "History" || section == "Downloads")
            return@withContext local.entries(section)
        val all = mutableListOf<Entry>()
        val visited = mutableSetOf<String>()
        do {
            ensureActive()
            val start = all.size
            val page =
                try {
                    local.cached("$section:$start") {
                        when (section) {
                            "Songs" -> search("", start, true)
                            "Albums" -> albums("alphabeticalByName", start)
                            "Artists" -> artists()
                            "Favorites" -> favorites()
                            else -> playlists()
                        }
                    }
                } catch (ex: java.io.IOException) {
                    if (all.isEmpty()) throw ex else break
                }
            if (page.isEmpty() || !visited.add(page.first().id)) break
            all.addAll(page)
            if (start == 0 && page.size >= 80 && section in listOf("Albums", "Songs"))
                firstPage?.invoke(page)
        } while (section in listOf("Albums", "Songs") && page.size >= 80)
        all
    }

fun Api.artistFor(e: Entry): Entry? {
    fun Entry.link() = Entry(Artist, artistId, sub)
    if (e.artistId.isNotBlank()) return e.link()
    val name = e.sub.key()
    if (name.isEmpty()) return null
    val cached = store?.get("pages", "Artists:0")?.let(::decode).orEmpty()
    cached
        .firstOrNull { it.title.key() == name }
        ?.let {
            return it
        }
    return search(e.sub).firstOrNull { it.kind == Artist && it.title.key() == name }
        ?: artists().firstOrNull { it.title.key() == name }
}

fun Entry.caption(): String =
    when (kind) {
        Album -> listOf(release, sub).filter { it.isNotBlank() }.joinToString(" · ")
        Song -> sub
        else -> "$kind · $sub"
    }

fun Entry.inPlaylist(page: Entry?) =
    if (page?.kind == Playlist)
        copy(sourceId = page.id, sourceTitle = page.title, sourceArt = page.art)
    else this

fun Entry.origins() = buildList {
    if (sourceId.isNotBlank()) add(Entry(Playlist, sourceId, sourceTitle, art = sourceArt))
    if (albumId.isNotBlank() && album.isNotBlank())
        add(Entry(Album, albumId, album, sub, art, artistId = artistId))
    if (artistId.isNotBlank() && sub.isNotBlank()) add(Entry(Artist, artistId, sub, art = art))
}

fun Entry.identity() = kind to id

fun shortcuts(
    plays: List<Entry>,
    recent: List<Entry>,
    frequent: List<Entry>,
    fallback: List<Entry>,
): List<Entry> {
    val scores = mutableMapOf<Pair<Kind, String>, Double>()
    fun score(list: List<Entry>, weight: Double) {
        list.forEachIndexed { i, e ->
            scores[e.identity()] = (scores[e.identity()] ?: 0.0) + weight / (1 + i * .28)
        }
    }
    score(plays, 12.0)
    score(recent, 2.0)
    score(frequent, 1.0)
    return (plays + recent + frequent + fallback)
        .distinctBy { it.identity() }
        .sortedByDescending { scores[it.identity()] ?: 0.0 }
        .take(6)
}

fun Store.recordOrigins(song: Entry) {
    val previous = decode(prefs.getString("origins", "[]")!!)
    val time = java.time.Instant.now().toString()
    val edit = prefs.edit()
    for (entry in song.origins() + song) {
        val key = "stats:${entry.kind}:${entry.id}"
        edit.putString(key, time).putInt(key + ":count", prefs.getInt(key + ":count", 0) + 1)
    }
    edit.putString("origins", (song.origins() + previous).take(150).encode()).apply()
}

fun Store.withStats(rows: List<Entry>, mode: String): List<Entry> {
    if (mode != "Recently played" && mode != "Most played") return rows
    return rows.map { entry ->
        val key = "stats:${entry.kind}:${entry.id}"
        if (!prefs.contains(key)) entry
        else
            entry.copy(
                played = maxOf(entry.played, prefs.getString(key, "").orEmpty()),
                plays = maxOf(entry.plays, prefs.getInt(key + ":count", 0)),
            )
    }
}
