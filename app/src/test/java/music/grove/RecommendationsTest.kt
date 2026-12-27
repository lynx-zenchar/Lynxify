package music.grove

import org.junit.Assert.*
import org.junit.Test

class RecommendationsTest {
    private fun song(i: Int) =
        Entry(
            Kind.Song,
            "$i",
            "song $i",
            "artist ${i%150}",
            artistId = "${i%150}",
            albumId = "${i%600}",
            genres = "g${i%20}",
            bpm = 90 + i % 70,
            release = "${1970+i%50}",
        )

    @Test
    fun restrictPopularity() {
        val artist = Entry(Kind.Artist, "0", "artist 0")
        val items = (0..14).map { song(it * 150).copy(plays = it) }
        assertTrue(topTracks(artist, listOf(song(0), song(1)), emptyMap(), items).isEmpty())
        assertEquals(10, topTracks(artist, items, emptyMap(), items).size)
        assertEquals(listOf(song(0)), topTracks(artist, listOf(song(0)), mapOf("0" to 1), items))
        val remaster = song(0).copy(id = "edition", title = "song 0 - Remastered", plays = 2)
        assertEquals(
            listOf(remaster),
            topTracks(artist, listOf(song(0), remaster), mapOf("0" to 1), items),
        )
    }

    @Test
    fun metadataRoundTrip() {
        val e = song(1).copy(automatic = true, rating = 5)
        assertEquals(e, decode(listOf(e).encode()).single())
    }

    @Test
    fun tinyCatalog() {
        val songs = listOf(song(1), song(2))
        val p = MetadataProvider(songs)
        assertEquals(
            listOf("2", "1", "2", "1", "2"),
            p.suggest(songs.take(1), emptySet(), emptyMap(), Preferences()).map { it.id },
        )
        assertTrue(p.suggest(songs, setOf("1"), emptyMap(), Preferences()).isEmpty())
    }

    @Test
    fun recentGenresOutweighOld() {
        val history = listOf(song(1), song(2), song(22))
        val engine = MetadataProvider(listOf(song(21), song(42)))
        assertEquals(
            "42",
            engine.suggest(history, emptySet(), emptyMap(), Preferences(explore = 0)).first().id,
        )
    }

    @Test
    fun libraryScale() {
        val songs = List(6056) { song(it) }
        val start = System.nanoTime()
        val engine = MetadataProvider(songs)
        val indexed = System.nanoTime()
        val results = engine.suggest(songs.take(50), setOf("50"), emptyMap(), Preferences())
        println(
            "6056 songs index ${(indexed-start)/1000000}ms, rank ${(System.nanoTime()-indexed)/1000000}ms"
        )
        assertEquals(5, results.distinct().size)
        assertTrue(results.all { it.automatic && it.id.toInt() > 50 })
    }
}
