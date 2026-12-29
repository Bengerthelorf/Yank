package homes.snaix.app.yank.domain.local

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import homes.snaix.app.yank.domain.model.OnnxEngine
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private fun File.mapModelFile(name: String): ByteBuffer =
    FileInputStream(resolve(name)).channel.use {
        it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()).order(ByteOrder.LITTLE_ENDIAN)
    }

/** Qwen2.5 0.5B, int4 base + LoRA. See tools/local-model/export.py for the binary layout. */
internal class QwenCodeModel(directory: File) : CodeModel {
    init {
        OnnxEngine.load(directory)
    }

    private val env = OrtEnvironment.getEnvironment().also { it.setTelemetry(false) }
    private val encoder = ByteBpe(directory.mapModelFile("merges.bin"))
    private val embeddings = directory.mapModelFile("embeddings.bin")
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        options.setInterOpNumThreads(1)
        options.setCPUArenaAllocator(false)
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        options.addConfigEntry("session.disable_prepacking", "1")
        env.createSession(directory.mapModelFile("selector.onnx"), options)
    }

    private val cachedTokens = session.metadata.customMetadata["yank.prefix"]?.toInt() ?: 0

    internal fun encode(text: String) = encoder.encode(text)

    override fun scores(markedText: String): FloatArray {
        val all = encode(markedText)
        require(cachedTokens == 0 || cachedTokens == encoder.fixedLength)
        val ids = all.copyOfRange(cachedTokens, all.size)
        val length = ids.size
        require(length > 0 && all.size <= 256)
        val vectors = FloatArray(length * 896)
        ids.forEachIndexed { i, id ->
            // 896 low/high nibbles, followed by 14 scales and 14 offsets (64 channels/group).
            val row = id * 560
            for (group in 0 until 14) {
                val scale = embeddings.getFloat(row + 448 + 4 * group)
                val offset = embeddings.getFloat(row + 504 + 4 * group)
                for (j in 0 until 32) {
                    val byte = embeddings.get(row + group * 32 + j).toInt() and 255
                    val at = i * 896 + group * 64 + 2 * j
                    vectors[at] = (byte and 15) * scale + offset
                    vectors[at + 1] = (byte shr 4) * scale + offset
                }
            }
        }
        val cosines = FloatArray(length * 32)
        val sines = FloatArray(length * 32)
        for (j in 0 until 32) {
            val frequency = 1_000_000.0.pow(-j / 32.0)
            for (i in ids.indices) {
                val angle = (frequency * (i + cachedTokens)).toFloat()
                cosines[i * 32 + j] = cos(angle)
                sines[i * 32 + j] = sin(angle)
            }
        }
        val mask = FloatArray(length * all.size) {
            if (it % all.size > it / all.size + cachedTokens) -1e4f else 0f
        }
        val n = length.toLong()
        val inputs = mutableMapOf<String, OnnxTensor>()
        fun add(name: String, values: FloatArray, vararg shape: Long) {
            inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape)
        }
        try {
            add("tokens", vectors, n, 896)
            add("cos", cosines, n, 1, 1, 32)
            add("sin", sines, n, 1, 1, 32)
            add("mask", mask, n, all.size.toLong())
            return session.run(inputs).use { it[0].value as FloatArray }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    override fun close() = session.close()
}

/** Byte BPE with the exported chat prefix/suffix. OCR strings cannot introduce chat tokens. */
private class ByteBpe(private val data: ByteBuffer) {
    private fun array() = IntArray(data.int) { data.int }
    private val prefix = array()
    val fixedLength get() = prefix.size
    private val suffix = array()
    private val alphabet = array()
    private val base = data.position()
    private val count = data.remaining() / 16
    private val split = Regex(
        """(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\r\n\p{L}\p{N}]?\p{L}+|\p{N}| ?[^\s\p{L}\p{N}]+[\r\n]*|\s*[\r\n]+|\s+(?!\S)|\s+"""
    )

    fun encode(text: String): IntArray {
        require(text.length <= 160)
        val tokens = ArrayList<Int>(128)
        for (part in split.findAll(text)) {
            val bytes = part.value.toByteArray(Charsets.UTF_8)
            val word = IntArray(bytes.size) { alphabet[bytes[it].toInt() and 255] }
            var length = word.size
            while (length > 1) {
                var best = Int.MAX_VALUE
                var at = -1
                var merged = -1
                for (i in 0 until length - 1) {
                    val offset = find(word[i], word[i + 1])
                    if (offset < 0) continue
                    val rank = data.getInt(offset + 8)
                    if (rank < best) {
                        best = rank
                        at = i
                        merged = data.getInt(offset + 12)
                    }
                }
                if (at < 0) break
                word[at] = merged
                word.copyInto(word, at + 1, at + 2, length)
                length--
            }
            repeat(length) { tokens.add(word[it]) }
        }
        return prefix + tokens.toIntArray() + suffix
    }

    // Sorted records: left token, right token, merge rank, merged token (little endian int32).
    private fun find(left: Int, right: Int): Int {
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val offset = base + mid * 16
            val first = data.getInt(offset)
            val second = data.getInt(offset + 4)
            when {
                first == left && second == right -> return offset
                first < left || first == left && second < right -> lo = mid + 1
                else -> hi = mid
            }
        }
        return -1
    }
}
