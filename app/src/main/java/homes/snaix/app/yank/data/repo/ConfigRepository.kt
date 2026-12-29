package homes.snaix.app.yank.data.repo

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import homes.snaix.app.yank.BuildConfig
import homes.snaix.app.yank.Defaults
import homes.snaix.app.yank.data.prefs.ConfigStore
import homes.snaix.app.yank.data.prefs.ConfigStore.Keys
import homes.snaix.app.yank.data.prefs.EncryptedKeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first

data class VlmConfigSnapshot(
    val baseUrl: String,
    val model: String,
    val apiKey: String?,
    val systemPrompt: String,
)

class ConfigRepository(
    private val context: Context,
    private val store: ConfigStore,
    private val keyStore: EncryptedKeyStore,
) {
    fun observeVlmConfig(): Flow<VlmConfigSnapshot> = store.preferences.map { data ->
        val url = data[Keys.BASE_URL] ?: Defaults.BASE_URL
        VlmConfigSnapshot(url, data[Keys.MODEL] ?: Defaults.MODEL,
            keyStore.getApiKey(url), data[Keys.SYSTEM_PROMPT] ?: Defaults.SYSTEM_PROMPT)
    }.flowOn(Dispatchers.IO)

    suspend fun snapshot(): VlmConfigSnapshot = observeVlmConfig().first()

    fun modelRepository() = store.stringFlow(Keys.MODEL_REPO, BuildConfig.MODEL_REPO)
    suspend fun setModelRepository(ref: String) = store.setString(Keys.MODEL_REPO, ref)
    fun codeModelEnabled() = store.boolFlow(Keys.CODE_MODEL, true)
    suspend fun setCodeModelEnabled(enabled: Boolean) = store.setBool(Keys.CODE_MODEL, enabled)

    fun cloudRecognition() = store.boolFlow(Keys.CLOUD, false)
    suspend fun setCloudRecognition(enabled: Boolean) = store.setBool(Keys.CLOUD, enabled)
    suspend fun setProvider(url: String, model: String) = store.setProvider(url, model)

    fun screenshotRetention(): Flow<Boolean> =
        store.boolFlow(Keys.SCREENSHOT_RETENTION, Defaults.SCREENSHOT_RETENTION_DEFAULT)

    fun lockHide(): Flow<Boolean> =
        store.boolFlow(Keys.LOCK_HIDE, Defaults.LOCK_HIDE_DEFAULT)

    fun archiveRetentionDays(): Flow<Int> =
        store.intFlow(Keys.ARCHIVE_RETENTION_DAYS, Defaults.ARCHIVE_RETENTION_DAYS_DEFAULT)

    suspend fun setSystemPrompt(value: String) = store.setString(Keys.SYSTEM_PROMPT, value)
    suspend fun resetSystemPrompt() = store.setString(Keys.SYSTEM_PROMPT, Defaults.SYSTEM_PROMPT)
    suspend fun setScreenshotRetention(b: Boolean) = store.setBool(Keys.SCREENSHOT_RETENTION, b)
    suspend fun setLockHide(b: Boolean) = store.setBool(Keys.LOCK_HIDE, b)
    suspend fun setArchiveRetentionDays(d: Int) = store.setInt(Keys.ARCHIVE_RETENTION_DAYS, d)

    fun setApiKey(base: String, value: String?) = keyStore.setApiKey(base, value)

    fun localeTag(): Flow<String> = if (Build.VERSION.SDK_INT >= 33) {
        val locale = context.getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0)
        kotlinx.coroutines.flow.flowOf(locale?.toLanguageTag() ?: "system")
    } else store.stringFlow(Keys.LOCALE, "system")

    suspend fun setLocaleTag(tag: String) {
        store.setString(Keys.LOCALE, tag)
        applyLocaleTag(context, tag)
    }

    fun swipeLeftKey(): Flow<String> = store.stringFlow(Keys.SWIPE_LEFT, "Delete")
    fun swipeRightKey(): Flow<String> = store.stringFlow(Keys.SWIPE_RIGHT, "Pin")
    suspend fun setSwipeLeftKey(value: String) = store.setString(Keys.SWIPE_LEFT, value)
    suspend fun setSwipeRightKey(value: String) = store.setString(Keys.SWIPE_RIGHT, value)

    companion object {
        /**
         * Apply the locale tag. On API 33+ uses the system [LocaleManager] (which is what
         * triggers the platform's Activity recreation); falls back to AppCompat's backport
         * on older devices. minSdk = 26.
         */
        fun applyLocaleTag(context: Context, tag: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val lm = context.getSystemService(LocaleManager::class.java)
                lm?.applicationLocales = if (tag == "system") {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(tag)
                }
            } else {
                val locales = if (tag == "system") {
                    LocaleListCompat.getEmptyLocaleList()
                } else {
                    LocaleListCompat.forLanguageTags(tag)
                }
                AppCompatDelegate.setApplicationLocales(locales)
            }
        }
    }
}
