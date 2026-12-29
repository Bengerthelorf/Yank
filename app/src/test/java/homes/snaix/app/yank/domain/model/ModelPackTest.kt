package homes.snaix.app.yank.domain.model

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelPackTest {
    @get:Rule val temp = TemporaryFolder()
    private val contents = "candidate selector".encodeToByteArray()
    private val checksum = MessageDigest.getInstance("SHA-256").digest(contents)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private val file = ModelFile("selector.onnx", contents.size.toLong(), checksum)
    private val repo = checkNotNull(HubRef.parse("test-org/Yank_QA"))
    private fun store() = ModelPack(temp.root, listOf(file))
    private val source = ModelSource { _, offset ->
        ModelStream(contents.inputStream(offset.toInt(), contents.size - offset.toInt()), offset)
    }

    @Test fun parserRestrictsPublicOriginAndAllowsImmutableRevision() {
        val rev = "4a".repeat(20)
        val ref = requireNotNull(HubRef.parse("https://huggingface.co/org/yank@$rev"))
        assertThat(ref.url(file).toString()).isEqualTo("https://huggingface.co/org/yank/resolve/$rev/yank/selector.onnx")
        for (value in listOf("user/repo@dev", "", "owner", "a/.hidden", "./abc", "a/test?token=secret",
            "http://huggingface.co/test/yank", "a/test/dir", "a/../b", "user:name/test", "a/b#fragment")) {
            assertThat(HubRef.parse(value)).isNull()
        }
    }

    @Test fun interruptedDownloadResumesAcrossRestartWithoutPartialInference() = runTest {
        val first = store()
        assertThat(first.directory()).isNull()
        val failure = runCatching {
            first.install({ _, _ -> ModelStream(contents.copyOf(7).inputStream(), 0) })
        }.exceptionOrNull()
        assertThat((failure as ModelFailure).reason).isEqualTo(ModelError.NETWORK)
        assertThat(first.installed()).isFalse()
        assertThat(first.downloaded()).isEqualTo(7)
        val after = store()
        after.install({ spec, offset ->
            assertThat(offset).isEqualTo(7)
            source.fetch(spec, offset)
        })
        assertThat(after.installed()).isTrue()
        assertThat(after.directory()!!.resolve(file.name).readBytes()).isEqualTo(contents)
        store().install({ _, _ -> throw AssertionError("Do not redownload a verified pack") })
    }

    @Test fun mismatchedDigestNeverBecomesActiveAndCanBeRepaired() = runTest {
        val pack = store()
        val result = runCatching {
            pack.install({ _, _ -> ModelStream(ByteArray(contents.size).inputStream(), 0) })
        }
        assertThat((result.exceptionOrNull() as ModelFailure).reason).isEqualTo(ModelError.INTEGRITY)
        assertThat(pack.directory()).isNull()
        pack.install(source)
        assertThat(pack.installed()).isTrue()
        pack.directory()!!.resolve(file.name).writeBytes(ByteArray(contents.size))
        val reopened = store()
        assertThat(reopened.directory()).isNull()
        reopened.install(source)
        assertThat(reopened.directory()!!.resolve(file.name).readBytes()).isEqualTo(contents)
    }

    @Test fun ignoredRangeReplacesAPartInsteadOfAppendingIt() = runTest {
        val pack = store()
        runCatching { pack.install({ _, _ -> ModelStream(contents.copyOf(5).inputStream(), 0) }) }
        pack.install({ _, offset ->
            assertThat(offset).isEqualTo(5)
            ModelStream(contents.inputStream(), 0)
        })
        assertThat(pack.installed()).isTrue()
    }

    private val compressed = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(contents) }
    }.toByteArray()
    private val engine = ModelFile(
        "test-engine.so.gz", compressed.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(compressed)
            .joinToString("") { "%02x".format(it.toInt() and 255) }, file.copy(name = "test-engine.so")
    )
    private fun combined(gzip: ModelFile = engine) = ModelPack(temp.root, listOf(file, gzip))

    @Test fun upgradeKeepsExistingWeightsAndOnlyFetchesEngineOnRequest() = runTest {
        val old = store()
        old.install(source)
        val previous = checkNotNull(old.directory())
        val pack = combined()
        assertThat(pack.directory()).isNull()
        assertThat(pack.needsEngine()).isTrue()
        assertThat(previous.resolve(file.name).readBytes()).isEqualTo(contents)
        assertThat(pack.downloaded()).isEqualTo(file.size)
        val requests = mutableListOf<Pair<String, Long>>()
        val partial = runCatching {
            pack.install({ spec, start ->
                requests += spec.name to start
                ModelStream(compressed.copyOf(6).inputStream(), start)
            })
        }
        assertThat(partial.isFailure).isTrue()
        assertThat(pack.installed()).isFalse()
        val resumed = combined()
        resumed.install({ spec, start ->
            requests += spec.name to start
            ModelStream(compressed.drop(start.toInt()).toByteArray().inputStream(), start)
        })
        assertThat(requests).containsExactly(engine.name to 0L, engine.name to 6L).inOrder()
        val dir = checkNotNull(combined().directory())
        assertThat(dir.resolve(file.name).readBytes()).isEqualTo(contents)
        assertThat(dir.resolve(engine.name).exists()).isFalse()
        val expanded = dir.resolve(engine.installed.name)
        assertThat(expanded.readBytes()).isEqualTo(contents)
        assertThat(expanded.canWrite()).isFalse()
        assertThat(resumed.downloaded()).isEqualTo(resumed.size)
        assertThat(resumed.needsEngine()).isFalse()
        resumed.remove()
        assertThat(dir.exists()).isFalse()
    }

    @Test fun badCompressedAndExpandedBytesCannotActivateThePack() = runTest {
        store().install(source)
        val badArchive = compressed.clone().apply { this[2] = 0 }
        val pack = combined()
        val failed = runCatching { pack.install({ _, _ -> ModelStream(badArchive.inputStream(), 0) }) }
        assertThat((failed.exceptionOrNull() as ModelFailure).reason).isEqualTo(ModelError.INTEGRITY)
        for (wrong in listOf(engine.installed.copy(sha256 = "0".repeat(64)), engine.installed.copy(size = 2))) {
            val version = combined(engine.copy(unpacked = wrong))
            val result = runCatching { version.install({ _, _ -> ModelStream(compressed.inputStream(), 0) }) }
            assertThat((result.exceptionOrNull() as ModelFailure).reason).isEqualTo(ModelError.INTEGRITY)
            assertThat(version.directory()).isNull()
            assertThat(temp.root.walk().any { it.name.endsWith(".so") || it.name.endsWith(".tmp") }).isFalse()
        }
        pack.install({ _, _ -> throw AssertionError("reuse verified compressed file") })
        val binary = checkNotNull(pack.directory()).resolve(engine.installed.name)
        assertThat(binary.setWritable(true)).isTrue()
        assertThat(combined().directory()).isNull()
        binary.writeBytes(ByteArray(contents.size))
        assertThat(binary.setReadOnly()).isTrue()
        assertThat(combined().directory()).isNull()
    }

    @Test fun engineUrlIsIndependentOfModelSource() {
        val source = HuggingFaceSource(repo) { url ->
            assertThat(url.toString()).isEqualTo(OnnxEngine.url.toString())
            assertThat(url.host).isEqualTo("huggingface.co")
            assertThat(url.path).startsWith("/Sniax/Yank-0.5B-ONNX/resolve/")
            assertThat(url.path).containsMatch("/resolve/[a-f0-9]{40}/")
            assertThat(url.path).endsWith("/runtime/1.32.0/arm64-v8a/libonnxruntime.so.gz")
            FakeResponse(url, 200, emptyMap())
        }
        source.fetch(OnnxEngine.archive, 0).close()
    }

    @Test fun failedLaterFileCanResumeWithoutRepeatingGoodFiles() = runTest {
        val files = listOf(file, file.copy(name = "embeddings.bin"))
        val pack = ModelPack(temp.root, files)
        val result = runCatching {
            pack.install({ spec, offset ->
                if (spec.name == "embeddings.bin") throw IOException()
                source.fetch(spec, offset)
            })
        }
        assertThat(result.isFailure).isTrue()
        assertThat(pack.installed()).isFalse()
        val fetched = mutableListOf<String>()
        pack.install({ spec, offset -> fetched.add(spec.name); source.fetch(spec, offset) })
        assertThat(fetched).containsExactly("embeddings.bin")
        assertThat(pack.installed()).isTrue()
    }

    @Test fun offDomainOrUnencryptedRedirectRejectedBeforeConnection() {
        for (target in listOf("https://huggingface.co.other.example/blob", "http://huggingface.co/blob",
            "https://user@huggingface.co/blob", "https://huggingface.co:1234/blob")) {
            var requests = 0
            val hub = HuggingFaceSource(repo) { url ->
                requests++
                FakeResponse(url, 302, mapOf("Location" to target))
            }
            val result = runCatching { hub.fetch(file, 0) }
            assertThat(result.exceptionOrNull()).isInstanceOf(ModelFailure::class.java)
            assertThat(requests).isEqualTo(1)
        }
    }

    @Test fun redirectRetainsRangeAndNeverSendsAuthorization() {
        val requests = mutableListOf<FakeResponse>()
        val hub = HuggingFaceSource(repo) { url ->
            val response = if (requests.isEmpty()) {
                FakeResponse(url, 302, mapOf("Location" to "https://cas-bridge.xethub.hf.co/object"))
            } else FakeResponse(url, 206,
                mapOf("Content-Range" to "bytes 4-17/18", "Content-Length" to "14"), contents.copyOfRange(4, 18))
            response.also(requests::add)
        }
        hub.fetch(file, 4).use {
            assertThat(it.offset).isEqualTo(4)
            assertThat(it.input.readBytes()).isEqualTo(contents.copyOfRange(4, 18))
        }
        assertThat(requests).hasSize(2)
        for (request in requests) {
            assertThat(request.getRequestProperty("Range")).isEqualTo("bytes=4-")
            assertThat(request.getRequestProperty("Authorization")).isNull()
            assertThat(request.disconnected).isTrue()
        }
    }

    @Test fun mismatchedPartialRangeCannotBeConsumed() {
        val hub = HuggingFaceSource(repo) { url ->
            FakeResponse(url, 206, mapOf("Content-Range" to "bytes 3-17/18"))
        }
        val failure = runCatching { hub.fetch(file, 4) }.exceptionOrNull()
        assertThat((failure as ModelFailure).reason).isEqualTo(ModelError.INTEGRITY)
    }

    private class FakeResponse(url: URL, val code: Int, val fields: Map<String, String>,
        val bytes: ByteArray = byteArrayOf()) : HttpURLConnection(url) {
        var disconnected = false
        override fun disconnect() { disconnected = true }
        override fun connect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getHeaderField(name: String) = fields[name]
        override fun getInputStream() = bytes.inputStream()
    }
}
