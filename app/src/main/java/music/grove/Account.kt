package music.grove

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray

data class Account(
    val server: String,
    val user: String,
    val secret: String,
    val scope: String = UUID.randomUUID().toString(),
) {
    fun base() =
        (server.trimEnd('/') + "/rest/").toHttpUrl().also {
            require(
                (it.isHttps || user.isNotBlank()) &&
                    it.username.isEmpty() &&
                    it.password.isEmpty() &&
                    it.query == null &&
                    it.fragment == null
            )
        }
}

class Vault(context: Context) {
    private val prefs = context.getSharedPreferences("session", 0)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey("grove", null) as? SecretKey
            ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder("grove", PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                        .setBlockModes(BLOCK_MODE_GCM)
                        .setEncryptionPaddings(ENCRYPTION_PADDING_NONE)
                        .build()
                )
                generateKey()
            }
    }

    fun save(a: Account) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = JSONArray(listOf(a.server, a.user, a.secret, a.scope)).toString().toByteArray()
        prefs
            .edit()
            .putString(
                "data",
                Base64.encodeToString(cipher.iv + cipher.doFinal(bytes), Base64.NO_WRAP),
            )
            .apply()
    }

    fun profiles() = prefs.all.keys.filter { it.startsWith("profile:") }.mapNotNull { decrypt(it) }

    fun profile(scope: String) = decrypt("profile:" + scope) ?: read()?.takeIf { it.scope == scope }

    fun archive() {
        read()?.let {
            prefs.edit().putString("profile:" + it.scope, prefs.getString("data", null)).apply()
        }
    }

    fun read() = decrypt("data")

    private fun decrypt(name: String) =
        runCatching {
                val bytes =
                    Base64.decode(
                        prefs.getString(name, null) ?: return@runCatching null,
                        Base64.NO_WRAP,
                    )
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
                val a = JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12)))
                Account(a.getString(0), a.getString(1), a.getString(2), a.getString(3))
            }
            .getOrNull()

    fun clear() {
        val scope = read()?.scope
        prefs.edit().remove("data").remove("profile:" + scope).apply()
    }
}
