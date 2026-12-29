package homes.snaix.app.yank.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class EncryptedKeyStore(context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "encrypted_keys",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    // Keep the original encrypted entry bound to its pre-upgrade endpoint.
    @Synchronized private fun name(base: String): String {
        val endpoint = base.trim().trimEnd('/')
        val original = prefs.getString("initial_endpoint", null)
        if (original == null) {
            prefs.edit().putString("initial_endpoint", endpoint).apply()
            return KEY_API_KEY
        }
        return if (endpoint == original) KEY_API_KEY else "$KEY_API_KEY:$endpoint"
    }

    fun getApiKey(base: String): String? = prefs.getString(name(base), null)?.takeIf { it.isNotBlank() }

    fun setApiKey(base: String, value: String?) {
        val key = name(base)
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove(key) else putString(key, value)
        }.apply()
    }

    private companion object {
        const val KEY_API_KEY = "vlm_api_key"
    }
}
