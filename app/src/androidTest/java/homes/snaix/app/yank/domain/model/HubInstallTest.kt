package homes.snaix.app.yank.domain.model

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.YankApp
import homes.snaix.app.yank.domain.local.QwenCodeModel
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Offline test. Supply the three model files and the official runtime gzip in cache/hub-fixture. */
class HubInstallTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun resumeAndRunFullExport() = runBlocking {
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext.applicationContext as YankApp
        check(app.packageName.endsWith(".qa"))
        val source = app.cacheDir.resolve("hub-fixture")
        assumeTrue(YankSelector.files.all { source.resolve(it.name).isFile })
        val repo = requireNotNull(HubRef.parse("yank-qa/offline"))
        val pack = ModelPack(temp.root)
        fun emit(text: String) = runner.sendStatus(0, Bundle().apply { putString("stream", "\n$text\n") })
        var cut = true
        val offsets = mutableListOf<Long>()
        val hub = HuggingFaceSource(repo) { url ->
            val file = source.resolve(url.path.substringAfterLast('/'))
            check(url.protocol == "https" && url.host == "huggingface.co")
            if (file.name == OnnxEngine.archive.name) {
                check(url.toString() == OnnxEngine.url.toString())
            } else check(url.path == "/yank-qa/offline/resolve/main/yank/" + file.name)
            object : HttpURLConnection(url) {
                fun offset() = getRequestProperty("Range")?.substringAfter("=")?.substringBefore("-")?.toLong() ?: 0L
                override fun getResponseCode() = if (offset() > 0) 206 else 200
                override fun getContentLengthLong() = file.length() - offset()
                override fun getHeaderField(name: String): String? = when (name) {
                    "Content-Range" -> "bytes " + offset() + "-" + (file.length() - 1) + "/" + file.length()
                    else -> null
                }
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getInputStream(): InputStream {
                    check(getRequestProperty("Authorization") == null)
                    val start = offset()
                    emit("Simulated GET " + file.name + " offset " + start + " status " + getResponseCode())
                    offsets.add(start)
                    val input = FileInputStream(file)
                    input.channel.position(start)
                    return object : FilterInputStream(input) {
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (cut && file.name == "embeddings.bin" && input.channel.position() >= 2 * 1024 * 1024) {
                                cut = false
                                throw IOException("synthetic network interruption")
                            }
                            return super.read(b, off, len)
                        }
                    }
                }
            }
        }
        val first = runCatching { pack.install(hub) }
        assertThat(first.exceptionOrNull()?.message).isEqualTo("synthetic network interruption")
        assertThat(pack.installed()).isFalse()
        assertThat(pack.directory()).isNull()
        emit("Partial bytes " + pack.downloaded() + ", inactive")
        val resumed = ModelPack(temp.root)
        resumed.install(hub)
        assertThat(offsets).containsExactly(0L, 0L, 2097152L, 0L, 0L).inOrder()
        assertThat(resumed.downloaded()).isEqualTo(YankSelector.size)
        val path = checkNotNull(ModelPack(temp.root).directory())
        emit("Private directory canonical alias: " + (path.absoluteFile != path.canonicalFile))
        assertThat(path.resolve(OnnxEngine.library.name).canWrite()).isFalse()
        assertThat(path.resolve(OnnxEngine.archive.name).exists()).isFalse()
        emit("Verified download bytes " + resumed.downloaded())
        QwenCodeModel(path).use { model ->
            val scores = model.scores("取饮品请看电子屏,号码是 【X354】")
            emit("On-device scores " + scores.joinToString(","))
            assertThat(scores[1]).isAtLeast(.9f)
        }
        Unit
    }
}
