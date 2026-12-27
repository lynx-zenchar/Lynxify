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
)

data class Line(val time: Long, val words: String)

fun activeLine(lines: List<Line>, ms: Long) = lines.indexOfLast { it.time in 0..ms }

fun clock(ms: Long) =
    "%d:%02d"
        .format(java.util.Locale.ROOT, ms.coerceAtLeast(0) / 60000, ms.coerceAtLeast(0) / 1000 % 60)

fun fadeFraction(elapsed: Long, duration: Long) =
    (elapsed.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
