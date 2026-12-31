package music.grove

import kotlin.math.abs
import kotlin.random.Random

private val edition =
    Regex("""\s*[-(\[]\s*(?:\d{4} )?(?:remaster(?:ed)?|radio edit|album version).*""")

private fun Entry.recording() = sub.key() + "|" + title.key().replace(edition, "")

fun topTracks(
    artist: Entry,
    library: List<Entry>,
    local: Map<String, Int>,
    popular: List<Entry>,
): List<Entry> {
    val ranks =
        popular.map { it.recording() }.distinct().withIndex().associate { it.value to it.index }
    val eligible =
        library.filter {
            it.kind == Kind.Song &&
                (if (it.artistId.isBlank()) it.sub.key() == artist.title.key()
                else it.artistId == artist.id) &&
                (it.plays > 0 || local.getOrDefault(it.id, 0) > 0)
        }
    fun plays(e: Entry) = maxOf(e.plays, local[e.id] ?: 0)
    return eligible
        .sortedByDescending(::plays)
        .distinctBy { it.recording() }
        .withIndex()
        .sortedByDescending {
            0.65 / (1 + it.index) + 0.35 / (1 + (ranks[it.value.recording()] ?: 1000))
        }
        .take(10)
        .map { it.value }
}

data class Preferences(
    val artistGap: Int = 3,
    val albumGap: Int = 5,
    val explore: Int = 15,
    val favorites: Boolean = true,
)

fun interface RecommendationProvider {
    fun suggest(
        history: List<Entry>,
        excluded: Set<String>,
        feedback: Map<String, Int>,
        options: Preferences,
    ): List<Entry>
}

private class Features(val song: Entry) {
    val artist = song.artistId.ifBlank { song.sub.key() }
    val album = song.albumId.ifBlank { song.album.key() }
    val key = song.recording()
    val genres =
        song.genres
            .lowercase()
            .split(';', ',', '/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    val year = song.release.take(4).toIntOrNull()
}

class MetadataProvider(songs: List<Entry>, private val random: Random = Random.Default) :
    RecommendationProvider {
    private val pool = songs.distinctBy { it.id }.map(::Features)
    private val byId = pool.associateBy { it.song.id }
    private val profiles =
        pool.groupBy { it.artist }.mapValues { (_, tracks) -> tracks.flatMap { it.genres }.toSet() }

    private fun overlap(a: Set<String>, b: Set<String>): Double {
        val n = a.count { it in b }
        return n.toDouble() / (a.size + b.size - n)
    }

    private fun similarity(a: Features, b: Features, feedback: Int, favorites: Boolean): Double {
        var sum = 0.0
        var weight = 0
        fun add(w: Int, value: Double) {
            sum += w * value
            weight += w
        }
        if (a.genres.isNotEmpty() && b.genres.isNotEmpty()) add(30, overlap(a.genres, b.genres))
        if (a.artist != "" && b.artist != "") {
            val x = profiles[a.artist].orEmpty()
            val y = profiles[b.artist].orEmpty()
            if (x.isNotEmpty() && y.isNotEmpty()) add(20, overlap(x, y))
            add(10, if (a.artist == b.artist) 1.0 else 0.0)
        }
        if (a.song.bpm > 0 && b.song.bpm > 0)
            add(15, (1 - abs(a.song.bpm - b.song.bpm) / 60.0).coerceAtLeast(0.0))
        if (a.year != null && b.year != null)
            add(10, (1 - abs(a.year - b.year) / 30.0).coerceAtLeast(0.0))
        add(10, (feedback.coerceIn(-5, 5) + 5) / 10.0)
        if (favorites) add(5, if (b.song.liked) 1.0 else b.song.rating / 5.0)
        return sum / weight
    }

    fun withAudioRanking(ids: List<String>): RecommendationProvider {
        if (ids.isEmpty()) return this
        val positions = ids.withIndex().associate { it.value to it.index }
        return RecommendationProvider { history, excluded, feedback, options ->
            select(history, excluded, feedback, options, positions)
        }
    }

    override fun suggest(
        history: List<Entry>,
        excluded: Set<String>,
        feedback: Map<String, Int>,
        options: Preferences,
    ) = select(history, excluded, feedback, options, emptyMap())

    private fun select(
        history: List<Entry>,
        excluded: Set<String>,
        feedback: Map<String, Int>,
        options: Preferences,
        positions: Map<String, Int>,
    ): List<Entry> {
        val recent = history.takeLast(50).map { byId[it.id] ?: Features(it) }.toMutableList()
        val seeds = recent.takeLast(3).reversed()
        val weights = doubleArrayOf(.5, .3, .2)
        val total = weights.take(seeds.size).sum().coerceAtLeast(.5)
        val ranked =
            pool
                .filter { it.song.id !in excluded }
                .sortedByDescendingWithScores { candidate ->
                    val f = feedback[candidate.song.id] ?: 0
                    seeds.indices.sumOf { i ->
                        weights[i] * similarity(seeds[i], candidate, f, options.favorites)
                    } / total - .08 * maxOf(0, -f)
                }
                .let { local ->
                    if (positions.isEmpty()) local
                    else local.sortedBy { positions[it.song.id] ?: Int.MAX_VALUE }
                }
        val result = mutableListOf<Entry>()
        repeat(5) {
            val artists = recent.takeLast(options.artistGap).map { it.artist }.toSet()
            val albums = recent.takeLast(options.albumGap).map { it.album }.toSet()
            val played = recent.takeLast(50).map { it.key }.toSet()
            val candidates = ranked.filter { it.key !in played }
            val strict =
                candidates.filter {
                    (it.artist.isBlank() || it.artist !in artists) &&
                        (it.album.isBlank() || it.album !in albums)
                }
            val choices =
                strict.ifEmpty {
                    candidates.ifEmpty {
                        ranked
                            .filter { it.key != recent.lastOrNull()?.key }
                            .sortedBy { c -> recent.indexOfLast { it.key == c.key } }
                            .take(1)
                    }
                }
            if (choices.isEmpty()) return result
            val pick =
                if (random.nextInt(100) < options.explore) choices.take(20).random(random)
                else choices.first()
            recent += pick
            result += pick.song.copy(automatic = true)
        }
        return result
    }

    private fun List<Features>.sortedByDescendingWithScores(score: (Features) -> Double) =
        map { it to score(it) }.sortedByDescending { it.second }.map { it.first }
}
