package music.grove

import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private val song = Entry(Kind.Song, "42", "Title 🌘", "Chris", "cover", true)
    private val second = song.copy(id = "43", title = "Second")
    private val account = Account("http://test.local:4533", "bob", "secret")
    private val requests = mutableListOf<Request>()

    private fun api(data: String) =
        Api(
            account,
            transport { account }
                .newBuilder()
                .addInterceptor {
                    requests.add(it.request())
                    Response.Builder()
                        .request(it.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"subsonic-response":$data}""".toResponseBody())
                        .build()
                }
                .build(),
        )

    @Test
    fun queueRoundTrip() {
        val songs = listOf(song, second, song)
        assertEquals(songs, decode(songs.encode()))
        assertEquals(emptyList<Entry>(), decode("[]"))
    }

    @Test
    fun queueUpload() {
        api("""{"status":"ok"}""").saveQueue(listOf(song, second, song), 1, 3210)
        val body = requests.single().body as FormBody
        assertEquals(listOf("42", "43", "42", "43", "3210"), List(body.size) { body.value(it) })
    }

    @Test
    fun queueRestore() {
        val q =
            api(
                    """{"status":"ok","playQueue":{"current":"43","position":1234,"entry":[{"id":"42","title":"Title"},{"id":"43","title":"Second"}]}}"""
                )
                .queue()
        assertEquals(1, q.second)
        assertEquals(1234L, q.third)
    }

    @Test
    fun playlistRace() {
        val api = api("""{"status":"ok","playlist":{"entry":[{"id":"43","title":"Second"}]}}""")
        assertThrows(IllegalArgumentException::class.java) {
            api.reorder(Entry(Kind.Playlist, "a", "mix"), listOf(song, second), 1, 0)
        }
        assertEquals(1, requests.size)
    }

    @Test
    fun playlistOrder() {
        api("""{"status":"ok","playlist":{"entry":[{"id":"42"},{"id":"43"}]}}""")
            .reorder(Entry(Kind.Playlist, "pl", "mix"), listOf(song, second), 1, 0)
        val form = requests.last().body as FormBody
        assertEquals(listOf("43", "42"), List(form.size) { form.value(it) }.takeLast(2))
    }

    @Test
    fun legacyLyrics() {
        val lines = api("""{"status":"ok","lyrics":{"value":"first\nsecond"}}""").lyrics(song)
        assertEquals(listOf(Line(-1, "first"), Line(-1, "second")), lines)
        assertTrue(requests.last().url.encodedPath.endsWith("getLyrics.view"))
    }

    @Test
    fun overlap() {
        assertEquals(0f, fadeFraction(-1, 2000))
        assertEquals(.5f, fadeFraction(1000, 2000))
        assertEquals(1f, fadeFraction(2100, 2000))
    }
}
