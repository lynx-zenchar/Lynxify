package music.grove

enum class Kind {
    Song,
    Album,
    Artist,
    Playlist,
}

data class Entry(
    val kind: Kind,
    val id: String,
    val title: String,
    val sub: String = "",
    val art: String = "",
    val liked: Boolean = false,
    val artistId: String = "",
    val albumId: String = "",
    val album: String = "",
    val release: String = "",
    val added: String = "",
    val played: String = "",
    val plays: Int = 0,
    val sourceId: String = "",
    val sourceTitle: String = "",
    val sourceArt: String = "",
    val genres: String = "",
    val bpm: Int = 0,
    val rating: Int = 0,
    val automatic: Boolean = false,
    val durationMs: Long = 0,
)

data class Line(val time: Long, val words: String)

fun activeLine(lines: List<Line>, ms: Long) = lines.indexOfLast { it.time in 0..ms }

fun clock(ms: Long) =
    "%d:%02d"
        .format(java.util.Locale.ROOT, ms.coerceAtLeast(0) / 60000, ms.coerceAtLeast(0) / 1000 % 60)

fun fadeFraction(elapsed: Long, duration: Long) =
    (elapsed.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)

fun dismissPlayer(progress: Float, velocityDp: Float) =
    when {
        velocityDp > 700f -> true
        velocityDp < -700f -> false
        else -> progress >= .45f
    }
