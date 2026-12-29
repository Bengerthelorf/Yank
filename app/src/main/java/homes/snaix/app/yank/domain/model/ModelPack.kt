package homes.snaix.app.yank.domain.model

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class ModelFile(
    val name: String, val size: Long, val sha256: String, val unpacked: ModelFile? = null,
) {
    val installed get() = unpacked ?: this

    fun present(path: File) = Files.isRegularFile(path.toPath(), LinkOption.NOFOLLOW_LINKS) && path.length() == size

    fun matches(path: File, context: CoroutineContext = EmptyCoroutineContext): Boolean {
        if (!present(path)) return false
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        path.inputStream().use { input ->
            while (true) {
                context.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == sha256
    }
}

internal object YankSelector {
    const val VERSION = "qwen-0.5b-v1"
    // These match the exported int4 graph with the fixed 61-token system prompt, not base Qwen.
    val weights = listOf(
        ModelFile("merges.bin", 2423492, "ae9c6e78c674a191aeb2fb208f15870081665ecc8d0e41c4a673a279d40831ab"),
        ModelFile("embeddings.bin", 85084160, "4aa1a1c4138dfc0a8d1f382636d6ab0c55ee71505fd29112e36e6708c261503f"),
        ModelFile("selector.onnx", 206498678, "0f42bfc43335f17139f4ace9b4232a779bdcc1c96f95da9d0bceaa7f7350bc37"),
    )
    val files = weights + OnnxEngine.archive
    val size = files.sumOf { it.size }
}

internal enum class ModelError { NETWORK, REPOSITORY, INTEGRITY, STORAGE }
internal class ModelFailure(val reason: ModelError) : IOException(reason.name)

internal class ModelStream(
    val input: InputStream, val offset: Long, private val disconnect: () -> Unit = {},
) : AutoCloseable {
    override fun close() {
        try { input.close() } finally { disconnect() }
    }
}

internal fun interface ModelSource {
    fun fetch(file: ModelFile, offset: Long): ModelStream
}

/** Never open an incomplete pack. Targets and digests are controlled by the APK, not the repository. */
internal class ModelPack(
    private val root: File,
    private val files: List<ModelFile> = YankSelector.files,
) {
    private val ready = root.resolve(YankSelector.VERSION)
    private val staging = root.resolve(YankSelector.VERSION + ".partial")
    private val lock = Mutex()
    @Volatile private var verified = false
    val size = files.sumOf { it.size }

    fun installed() = ready.isDirectory && !Files.isSymbolicLink(root.toPath()) &&
        !Files.isSymbolicLink(ready.toPath()) && files.all {
        val path = ready.resolve(it.installed.name)
        it.installed.present(path) && (it.unpacked == null || !path.canWrite())
    }

    // A v0.1.0 installation contains all weights but no engine. Keep them in place until opt-in.
    suspend fun needsEngine(): Boolean {
        if (!ready.isDirectory || installed() || files.none { it.unpacked != null }) return false
        return files.filter { it.unpacked == null }.all { it.matches(ready.resolve(it.name), currentCoroutineContext()) }
    }

    fun downloaded(): Long = if (installed()) size else files.sumOf {
        val parent = if (ready.isDirectory) ready else staging
        parent.resolve(it.name).length().coerceIn(0, it.size)
    }

    private suspend fun checkInstalled(): Boolean {
        if (installed() && (verified || files.all {
                it.installed.matches(ready.resolve(it.installed.name), currentCoroutineContext())
            })) {
            verified = true
            return true
        }
        verified = false
        return false
    }

    /** A fresh process verifies the private files again before the first native inference. */
    suspend fun directory(): File? = withContext(Dispatchers.IO) {
        if (!ready.exists()) return@withContext null
        lock.withLock { ready.takeIf { checkInstalled() } }
    }

    suspend fun install(source: ModelSource, progress: suspend (Long) -> Unit = {}) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (checkInstalled()) return@withLock
            if (Files.isSymbolicLink(root.toPath()) || Files.isSymbolicLink(ready.toPath()) ||
                Files.isSymbolicLink(staging.toPath())) {
                throw ModelFailure(ModelError.INTEGRITY)
            }
            if (ready.exists()) {
                if (staging.exists()) throw ModelFailure(ModelError.STORAGE)
                Files.move(ready.toPath(), staging.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            if (!staging.isDirectory && !staging.mkdirs()) throw ModelFailure(ModelError.STORAGE)
            val available = staging.usableSpace
            val extractionSpace = files.sumOf { it.unpacked?.size ?: 0L }
            if (available > 0 && available < size - downloaded() + extractionSpace + 16L * 1024 * 1024) {
                throw ModelFailure(ModelError.STORAGE)
            }
            var completed = 0L
            for (spec in files) {
                val target = staging.resolve(spec.name)
                if (Files.isSymbolicLink(target.toPath())) throw ModelFailure(ModelError.INTEGRITY)
                if (spec.unpacked != null) {
                    val expanded = staging.resolve(spec.unpacked.name)
                    if (!expanded.canWrite() && spec.unpacked.matches(expanded, currentCoroutineContext())) {
                        Files.deleteIfExists(target.toPath())
                        completed += spec.size
                        progress(completed)
                        continue
                    }
                }
                if (!spec.matches(target, currentCoroutineContext())) {
                    val offset = target.length().takeIf { it in 1 until spec.size } ?: 0
                    source.fetch(spec, offset).use { response ->
                        if (response.offset != 0L && response.offset != offset) throw ModelFailure(ModelError.INTEGRITY)
                        var received = response.offset
                        FileOutputStream(target, received > 0).use { out ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = response.input.read(buffer)
                                if (n < 0) break
                                received += n
                                if (received > spec.size) throw ModelFailure(ModelError.INTEGRITY)
                                out.write(buffer, 0, n)
                                progress(completed + received)
                            }
                            out.fd.sync()
                        }
                        if (received != spec.size) throw ModelFailure(ModelError.NETWORK)
                    }
                    if (!spec.matches(target, currentCoroutineContext())) throw ModelFailure(ModelError.INTEGRITY)
                }
                if (spec.unpacked != null) unpack(target, spec.unpacked)
                completed += spec.size
                progress(completed)
            }
            currentCoroutineContext().ensureActive()
            Files.move(staging.toPath(), ready.toPath(), StandardCopyOption.ATOMIC_MOVE)
            verified = true
        }
    }

    // The archive is already pinned and verified. Never use a filename from downloaded data.
    private suspend fun unpack(archive: File, output: ModelFile) {
        val temp = staging.resolve(output.name + ".tmp")
        Files.deleteIfExists(temp.toPath())
        Files.createFile(temp.toPath())
        try {
            FileOutputStream(temp).use { out ->
                // Keep the open descriptor, make the file read-only before writing any code.
                if (!temp.setReadOnly() || temp.canWrite()) throw ModelFailure(ModelError.STORAGE)
                GZIPInputStream(archive.inputStream().buffered()).use { input ->
                    val buffer = ByteArray(128 * 1024)
                    var remaining = output.size
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        remaining -= count
                        if (remaining < 0) throw ModelFailure(ModelError.INTEGRITY)
                        out.write(buffer, 0, count)
                    }
                }
                out.fd.sync()
            }
            if (!output.matches(temp, currentCoroutineContext())) throw ModelFailure(ModelError.INTEGRITY)
            Files.move(temp.toPath(), staging.resolve(output.name).toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
            Files.delete(archive.toPath())
        } finally {
            Files.deleteIfExists(temp.toPath())
        }
    }

    // Called only by the explicit removal confirmation in Settings. Never touch history or screenshots.
    suspend fun remove() = withContext(Dispatchers.IO) {
        lock.withLock {
            verified = false
            if (Files.isSymbolicLink(root.toPath())) throw ModelFailure(ModelError.INTEGRITY)
            for (directory in listOf(ready, staging)) {
                if (Files.isSymbolicLink(directory.toPath())) throw ModelFailure(ModelError.INTEGRITY)
                for (spec in files) {
                    val names = if (spec.unpacked == null) listOf(spec.name)
                        else listOf(spec.name, spec.unpacked.name, spec.unpacked.name + ".tmp")
                    for (name in names) Files.deleteIfExists(directory.resolve(name).toPath())
                }
                if (directory.exists() && !directory.delete()) throw ModelFailure(ModelError.STORAGE)
            }
        }
    }
}
