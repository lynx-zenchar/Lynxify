package music.grove

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

const val TAILSCALE_ENGINE = "http://100.93.6.100:8765"

fun engineOrigin(value: String): String? {
    val url = value.trim().toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null ||
        url.fragment != null || url.encodedPath != "/") return null
    return url.toString().removeSuffix("/").takeIf { url.isHttps || it == TAILSCALE_ENGINE }
}

private val engineHttp = OkHttpClient.Builder()
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .connectTimeout(2, TimeUnit.SECONDS)
    .callTimeout(5, TimeUnit.SECONDS)
    .build()

// Owned by one account's Autoplay instance. Tokens never enter preferences or media items.
class AudioEngine(
    private val account: Account,
    private val client: Call.Factory = engineHttp,
    private val budgetMs: Long = 5000,
) {
    private data class Session(val origin: String, val token: String)
    @Volatile private var session: Session? = null

    private suspend fun post(origin: String, path: String, body: JSONObject, token: String? = null) =
        suspendCancellableCoroutine<Pair<Int, String>> { continuation ->
            val request = Request.Builder().url("$origin/api/v1/$path")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .build()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    try {
                        continuation.resume(response.use { it.code to it.body?.string().orEmpty() })
                    } catch (e: IOException) {
                        continuation.resumeWithException(e)
                    }
                }
            })
        }

    private val loginLock = Mutex()

    private suspend fun authenticated(
        origin: String, path: String, body: JSONObject,
    ): Pair<Int, String> {
        repeat(2) {
            val auth = loginLock.withLock {
                session?.takeIf { it.origin == origin } ?: run {
                    val credentials = JSONObject().put("username", account.user)
                        .put("password", account.secret)
                    val (code, data) = post(origin, "auth/login", credentials)
                    if (code != 200) return code to ""
                    Session(origin, JSONObject(data).getString("access_token")).also { session = it }
                }
            }
            val response = post(origin, path, body, auth.token)
            if (response.first != 401) return response
            loginLock.withLock { if (session === auth) session = null }
        }
        return 401 to ""
    }

    private suspend fun <T> request(
        endpoint: String?, timeout: Long, action: suspend (String) -> T,
    ): T? {
        val origin = endpoint?.let(::engineOrigin) ?: return null
        if (account.user.isBlank()) return null
        return try {
            withTimeoutOrNull(timeout) { action(origin) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun sendFeedback(endpoint: String, batch: List<ListenEvent>): Boolean =
        request(endpoint, 12000) { origin ->
            val body = JSONObject().put("events", JSONArray(batch.map { it.json() }))
            val (code, data) = authenticated(origin, "feedback", body)
            if (code != 200) return@request false
            val response = JSONObject(data)
            response.getInt("accepted") + response.getInt("unavailable") == batch.size
        } == true

    suspend fun resetFeedback(endpoint: String): Boolean =
        request(endpoint, 12000) { origin ->
            val (code, data) = authenticated(origin, "feedback/reset", JSONObject())
            code == 200 && JSONObject(data).getBoolean("reset")
        } == true

    suspend fun ranked(
        endpoint: String?, history: List<Entry>, personalized: Boolean = false,
    ): List<String> {
        if (history.isEmpty()) return emptyList()
        return request(endpoint, budgetMs) { origin ->
            val ids = history.takeLast(50).asReversed().map { it.id }.distinct()
            suspend fun fetch(batch: List<String>) = authenticated(
                origin, "recommendations",
                JSONObject().put("history", JSONArray(batch)).put("personalized", personalized),
            )
            val first = fetch(ids)
            val (code, data) = if (first.first == 404 && ids.size > 1) fetch(ids.take(1)) else first
            if (code != 200) return@request emptyList<String>()
            val rows = JSONObject(data).getJSONArray("recommendations")
            List(minOf(5, rows.length())) {
                rows.getJSONObject(it).getString("id")
            }.distinct().filterNot { it in ids }
        }.orEmpty()
    }
}
