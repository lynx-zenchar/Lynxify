package music.grove

import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ApiTest {
    @Test
    fun streamDurationSurvivesQueueRestore() {
        val songs =
            org.json.JSONObject("""{"song":[{"id":"1","duration":188},{"id":"2"}]}""")
                .entries(Kind.Song)
        assertEquals(188000L, songs.first().durationMs)
        assertEquals(0L, songs.last().durationMs)
        assertEquals(songs, decode(songs.encode()))
        val legacy = songs.first().json()
        legacy.remove(20)
        assertEquals(0L, legacy.track().durationMs)
    }

    private val account = Account("https://music.example.org/nav/", "", "test-key")

    private fun fake(json: String, a: Account = account, verify: (HttpUrl) -> Unit = {}): Api {
        val client =
            transport { a }
                .newBuilder()
                .addInterceptor {
                    verify(it.request().url)
                    Response.Builder()
                        .request(it.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"subsonic-response":$json}""".toResponseBody())
                        .build()
                }
                .build()
        return Api(a, client)
    }

    @Test
    fun apiKeyAndPagination() {
        val api =
            fake(
                """{"status":"ok","albumList2":{"album":[{"id":"ab","name":"Blue","artist":"A","starred":"date"}]}}"""
            ) {
                assertEquals("/nav/rest/getAlbumList2.view", it.encodedPath)
                assertEquals("test-key", it.queryParameter("apiKey"))
                assertNull(it.queryParameter("u"))
                assertEquals("80", it.queryParameter("offset"))
            }
        assertEquals(
            Entry(Kind.Album, "ab", "Blue", "A", "", true),
            api.albums("newest", 80).single(),
        )
        assertFalse(api.art("123").contains("test-key"))
    }

    @Test
    fun passwordSearch() {
        val api =
            fake(
                """{"status":"ok","searchResult3":{"song":[{"id":"1","title":"A"}]}}""",
                account.copy(user = "bob"),
            ) {
                assertEquals("bob", it.queryParameter("u"))
                assertEquals("A & B", it.queryParameter("query"))
                assertEquals(32, it.queryParameter("t")!!.length)
                assertFalse(it.toString().contains("test-key"))
            }
        assertEquals("A", api.search("A & B").single().title)
    }

    @Test
    fun syncedLyrics() {
        val api =
            fake(
                """{"status":"ok","lyricsList":{"structuredLyrics":[{"synced":true,"line":[{"value":"a","start":200},{"value":"b","start":1800}]}]}}"""
            )
        val lines = api.lyrics("1")
        assertEquals(-1, activeLine(lines, 199))
        assertEquals(0, activeLine(lines, 200))
        assertEquals(1, activeLine(lines, 1800))
    }

    @Test
    fun serverErrorInSuccessResponse() {
        val api = fake("""{"status":"failed","error":{"message":"Denied"}}""")
        assertEquals(
            "Denied",
            assertThrows(IllegalStateException::class.java) { api.call("ping") }.message,
        )
    }

    @Test
    fun httpPasswordLogin() {
        val a = Account("http://192.168.1.20:4533/music/", "bob", "sample-password")
        fake("""{"status":"ok"}""", a) {
                assertEquals("http", it.scheme)
                assertEquals(4533, it.port)
                assertEquals("/music/rest/ping.view", it.encodedPath)
                assertEquals("bob", it.queryParameter("u"))
                assertNotNull(it.queryParameter("s"))
                assertNotNull(it.queryParameter("t"))
                assertNull(it.queryParameter("apiKey"))
                assertFalse(it.toString().contains(a.secret))
            }
            .call("ping")
    }

    @Test
    fun disallowPlainHttpForApiKeys() {
        assertThrows(IllegalArgumentException::class.java) {
            account.copy(server = "http://localhost").base()
        }
    }

    @Test
    fun playlistPreservesDuplicates() {
        val api =
            fake(
                """{"status":"ok","playlist":{"entry":[{"id":"2","title":"A"},{"id":"2","title":"A"}]}}"""
            )
        assertEquals(2, api.detail(Entry(Kind.Playlist, "p", "Mix")).size)
    }
}
