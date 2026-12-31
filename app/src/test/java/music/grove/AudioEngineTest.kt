package music.grove

import androidx.media3.common.Player
import java.io.IOException
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AudioEngineTest {
    private val account = Account("https://music.example", "listener", "secret")
    private val songs = (1..10).map { Entry(Kind.Song, "$it", "Track $it", "Artist $it") }
    private val history = songs.take(2)
    private val login = """{"access_token":"session"}"""
    private val picks = """{"recommendations":[{"id":"9"},{"id":"2"},{"id":"9"},{"id":"8"}]}"""

    private fun http(reply: (Request) -> Pair<Int, String>) =
        OkHttpClient.Builder().addInterceptor {
            val (code, data) = reply(it.request())
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("fixture").body(data.toResponseBody()).build()
        }.build()

    private fun queue(ids: List<String>, pool: List<Entry> = songs) =
        MetadataProvider(pool).withAudioRanking(ids)
            .suggest(history, setOf("7"), emptyMap(), Preferences(explore = 0))

    @Test fun rankedQueueAndPartialScan() = runBlocking {
        val requests = mutableListOf<Request>()
        val replies = listOf(200 to login, 404 to "", 200 to picks, 401 to "", 200 to login, 200 to picks)
        val engine = AudioEngine(account, http { requests.add(it); replies[requests.lastIndex] })
        val ids = engine.ranked(TAILSCALE_ENGINE, history)
        assertEquals(listOf("9", "8"), ids)
        assertEquals(ids, engine.ranked(TAILSCALE_ENGINE, history))
        assertEquals(6, requests.size)
        fun body(i: Int) = JSONObject(Buffer().also { requests[i].body!!.writeTo(it) }.readUtf8())
        assertEquals("secret", body(0).getString("password"))
        assertNull(requests[0].header("Authorization"))
        assertEquals("Bearer session", requests[1].header("Authorization"))
        assertEquals("""["2","1"]""", body(1).getJSONArray("history").toString())
        assertEquals("""["2"]""", body(2).getJSONArray("history").toString())
        val result = queue(listOf("unknown", "7") + ids)
        assertEquals(ids, result.take(2).map { it.id })
        assertEquals(5, result.size)
        assertTrue(result.all { it.automatic && it.id !in setOf("7", "unknown", "1", "2") })
    }

    @Test fun failedRequestsUseLocalRanking() = runBlocking {
        val local = queue(emptyList())
        for (client in listOf(
            http { throw IOException("unreachable") },
            http { 200 to "invalid" },
            http { 503 to "" },
            http { Thread.sleep(300); 200 to login },
        )) {
            val ids = AudioEngine(account, client, 100).ranked(TAILSCALE_ENGINE, history)
            assertTrue(ids.isEmpty())
            assertEquals(local, queue(ids))
        }
    }

    @Test fun offlineAndDisabledNeverConnect() = runBlocking {
        var calls = 0
        val client = http { calls++; 503 to "" }
        val engine = AudioEngine(account, client)
        for (url in listOf(null, "http://example.org", "https://user@example.org")) {
            assertTrue(engine.ranked(url, history).isEmpty())
        }
        assertTrue(AudioEngine(account.copy(user = ""), client).ranked(TAILSCALE_ENGINE, history).isEmpty())
        assertEquals(0, calls)
        val downloads = songs.takeLast(6)
        assertTrue(queue(emptyList(), downloads).all { it.id.toInt() >= 5 })
    }

    @Test fun playbackRules() {
        val off = Player.REPEAT_MODE_OFF
        assertTrue(canAutoplay(true, off, false, true, false, 0))
        assertTrue(canAutoplay(true, off, false, false, true, 0))
        assertFalse(canAutoplay(true, off, false, false, false, 0))
        assertFalse(canAutoplay(true, off, false, true, true, 1))
        assertFalse(canAutoplay(true, off, true, true, true, 0))
        assertFalse(canAutoplay(true, Player.REPEAT_MODE_ONE, false, true, true, 0))
        assertFalse(canAutoplay(true, Player.REPEAT_MODE_ALL, false, true, true, 0))
        assertFalse(canAutoplay(false, off, false, true, true, 0))
    }

    @Test fun feedbackRecoveryAndOptIn() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = http {
            requests.add(it)
            when (it.url.encodedPath) {
                "/api/v1/auth/login" -> 200 to login
                "/api/v1/feedback/reset" -> 200 to """{"reset":true}"""
                "/api/v1/recommendations" -> 200 to picks
                else -> if (requests.size == 2) 503 to ""
                    else 200 to """{"accepted":1,"unavailable":0}"""
            }
        }
        var persisted: String? = null
        var enabled = false
        val engine = AudioEngine(account, client)
        fun create() = Feedback(engine, { TAILSCALE_ENGINE.takeIf { enabled } },
            { persisted }, { persisted = it })
        val first = create()
        first.add(songs.first(), "select")
        assertNull(persisted)
        enabled = true
        first.add(songs.first(), "complete")
        val original = pendingEvents(persisted).single()
        coroutineScope { first.update(this, 1L, false) }
        assertTrue(requests.isEmpty())
        coroutineScope { first.update(this, 2L, true) }
        assertEquals(original, pendingEvents(persisted).single())
        val second = create()
        coroutineScope {
            second.update(this, 3L, true)
            second.add(songs.last(), "replay")
        }
        assertEquals("replay", pendingEvents(persisted).single().kind)
        fun body(i: Int) = JSONObject(Buffer().also { requests[i].body!!.writeTo(it) }.readUtf8())
        for (i in 1..2) {
            assertEquals(original.id, body(i).getJSONArray("events").getJSONObject(0).getString("event_id"))
            assertEquals("Bearer session", requests[i].header("Authorization"))
        }
        coroutineScope { second.update(this, 6000L, true) }
        assertNull(persisted)
        engine.ranked(TAILSCALE_ENGINE, history, true)
        assertTrue(body(4).getBoolean("personalized"))
        assertTrue(engine.resetFeedback(TAILSCALE_ENGINE))
    }

    @Test fun listeningThresholds() {
        assertNull(playbackOutcome(0, 120000, true))
        assertNull(playbackOutcome(5000, -1, true))
        assertNull(playbackOutcome(5000, 120000, false))
        assertEquals("skip", playbackOutcome(5000, 120000, true))
        assertNull(playbackOutcome(60000, 120000, true))
        assertEquals("complete", playbackOutcome(108000, 120000, false))
    }
}
