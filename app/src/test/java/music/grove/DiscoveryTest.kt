package music.grove

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    val artist = Entry(Kind.Artist, "m", "Metallica")
    val track = Entry(Kind.Song, "t", "For Whom the Bell Tolls", "Metallica", artistId = "m")
    val entries = listOf(track, Entry(Kind.Album, "a", "Metallica Live", "Metallica"), artist)

    @Test
    fun artistFirst() {
        assertEquals(artist, entries.ranked("  METALLICA ").first())
    }

    @Test
    fun songFirst() {
        assertEquals(listOf(track, artist), entries.ranked("for whom THE bell tolls"))
    }

    @Test
    fun fuzzy() {
        assertEquals(artist, entries.ranked("Metalica").first())
        assertEquals(track, entries.ranked("For Whom the Bell Tolsl").first())
    }

    @Test
    fun accents() {
        assertEquals("bjork live", " BJÖRK   Live ".key())
    }

    @Test
    fun discography() {
        val albums =
            JSONObject(
                    """{"album":[{"id":"x"},{"id":"b","year":1984},{"id":"a","originalReleaseDate":{"year":1983,"month":7,"day":25},"year":2020}]}"""
                )
                .entries(Kind.Album)
                .ordered("Oldest release")
        assertEquals(listOf("a", "b", "x"), albums.map { it.id })
        assertEquals("1983-07-25", albums.first().release)
    }

    @Test
    fun oldQueues() {
        assertEquals("", decode("""[["Song","t","Track","A","",false]]""").first().artistId)
    }

    @Test
    fun artistSaved() {
        assertEquals(track, decode(listOf(track).encode()).single())
    }

    @Test
    fun rankShortcuts() {
        val list = Entry(Kind.Playlist, "p", "Drive")
        val song = track.copy(albumId = "a", album = "Bells").inPlaylist(list)
        val recent = song.origins()
        val output =
            shortcuts(
                recent,
                listOf(entries[1]),
                emptyList(),
                List(8) { Entry(Kind.Album, it.toString(), "Album $it") },
            )
        assertEquals(6, output.size)
        assertEquals(
            setOf(Kind.Artist, Kind.Album, Kind.Playlist),
            output.take(3).map { it.kind }.toSet(),
        )
        assertEquals(6, output.distinctBy { it.identity() }.size)
    }

    @Test
    fun swipeThreshold() {
        assertTrue(dismissPlayer(.6f, 0f))
        assertFalse(dismissPlayer(.1f, 50f))
        assertTrue(dismissPlayer(.1f, 1100f))
        assertFalse(dismissPlayer(.7f, -1100f))
    }

    @Test
    fun categoryFiltering() {
        val artists =
            List(100) { Entry(Kind.Artist, "$it", "Group $it") } +
                Entry(Kind.Artist, "g", "Green Day")
        assertEquals("g", artists.ranked("GREEN day", false).single().id)
        val songs = listOf(track, Entry(Kind.Song, "2", "Back in Black"))
        assertEquals("2", songs.ranked("BACK in   black", false).single().id)
    }

    @Test
    fun dateFallback() {
        assertEquals(
            "1991",
            JSONObject(
                    """{"originalReleaseDate":{"year":1991},"releaseDate":{"year":2021,"month":3}}"""
                )
                .releaseDate(),
        )
        assertEquals(
            "2014-06",
            JSONObject("""{"releaseDate":{"year":2014,"month":6}}""").releaseDate(),
        )
    }
}
