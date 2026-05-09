package homes.snaix.app.yank.domain.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import homes.snaix.app.yank.data.db.Source
import java.io.File
import java.nio.ByteBuffer

class ImagePickPipeline(
    private val context: Context,
    private val capture: CapturePipeline,
) {
    suspend fun process(uri: Uri): PipelineOutcome {
        val raw = decodeBitmap(uri) ?: return PipelineOutcome.TransportFailure(
            homes.snaix.app.yank.domain.vlm.VlmError.Http(-1, "image unreadable")
        )
        val downscaled = downscaleIfNeeded(raw, longEdgeMax = 1600)
        return capture.process(downscaled, source = Source.IMAGE_PICK)
    }

    // iPhone HEIC from Google Photos crashes the device HEIF decoder; the
    // typed-transcode tier asks the provider for a server-transcoded JPEG
    // and skips the local decoder. ALLOCATOR_SOFTWARE is mandatory:
    // hardware bitmaps break downstream compress(PNG)/createScaledBitmap.
    private fun decodeBitmap(uri: Uri): Bitmap? {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val isHeif = mime.contains("heif", true) || mime.contains("heic", true)
        Log.d(TAG, "decodeBitmap uri=$uri mime=$mime")

        runCatching { decodeViaImageDecoder(uri) }
            .onSuccess { return it }
            .onFailure { Log.w(TAG, "tier 1 ImageDecoder direct failed", it) }

        if (isHeif) {
            runCatching { decodeViaTypedTranscode(uri) }
                .onSuccess { return it }
                .onFailure { Log.w(TAG, "tier 2 typed jpeg transcode failed", it) }
        }

        val cached = cacheToTempFile(uri) ?: return null
        try {
            runCatching { decodeViaImageDecoderFile(cached) }
                .onSuccess { return it }
                .onFailure { Log.w(TAG, "tier 3 ImageDecoder cache failed", it) }

            runCatching { decodeViaBitmapFactory(cached) }
                .onSuccess { return it }
                .onFailure { Log.w(TAG, "tier 4 BitmapFactory failed", it) }

            if (isHeif) {
                runCatching { decodeViaMediaMetadataRetriever(cached) }
                    .onSuccess { return it }
                    .onFailure { Log.w(TAG, "tier 5 MediaMetadataRetriever failed", it) }
            }
        } finally {
            cached.delete()
        }
        Log.e(TAG, "all decode tiers failed for $uri (mime=$mime)")
        return null
    }

    private fun cacheToTempFile(uri: Uri): File? = runCatching {
        val tmp = File.createTempFile("imgpick_", ".bin", context.cacheDir)
        context.contentResolver.openInputStream(uri).use { input ->
            checkNotNull(input) { "openInputStream returned null for $uri" }
            tmp.outputStream().use { input.copyTo(it) }
        }
        check(tmp.length() > 0) { "downloaded $uri is empty" }
        tmp
    }.onFailure { Log.w(TAG, "cacheToTempFile failed for $uri", it) }.getOrNull()

    private fun decodeViaImageDecoder(uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun decodeViaTypedTranscode(uri: Uri): Bitmap {
        val afd = checkNotNull(
            context.contentResolver.openTypedAssetFileDescriptor(uri, "image/jpeg", null)
        ) { "provider has no image/jpeg variant for $uri" }
        val bytes = afd.use { it.createInputStream().use { s -> s.readBytes() } }
        check(bytes.isNotEmpty()) { "transcoded payload empty for $uri" }
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun decodeViaImageDecoderFile(file: File): Bitmap {
        val source = ImageDecoder.createSource(file)
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun decodeViaBitmapFactory(file: File): Bitmap =
        checkNotNull(BitmapFactory.decodeFile(file.absolutePath)) {
            "BitmapFactory returned null for ${file.name}"
        }

    private fun decodeViaMediaMetadataRetriever(file: File): Bitmap {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            return checkNotNull(mmr.primaryImage) {
                "primaryImage returned null for ${file.name}"
            }
        } finally {
            mmr.release()
        }
    }

    private fun downscaleIfNeeded(src: Bitmap, longEdgeMax: Int): Bitmap {
        val long = maxOf(src.width, src.height)
        if (long <= longEdgeMax) return src
        val scale = longEdgeMax.toFloat() / long
        val w = (src.width * scale).toInt()
        val h = (src.height * scale).toInt()
        val out = Bitmap.createScaledBitmap(src, w, h, true)
        if (out !== src) src.recycle()
        return out
    }

    companion object {
        private const val TAG = "ImagePickPipeline"
    }
}
