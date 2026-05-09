package homes.snaix.app.yank.domain.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import com.radzivon.bartoshyk.avif.coder.HeifCoder
import homes.snaix.app.yank.data.db.Source
import java.io.File

class ImagePickPipeline(
    private val context: Context,
    private val capture: CapturePipeline,
) {
    suspend fun process(uri: Uri): PipelineOutcome {
        val bitmap = try {
            decodeBitmap(uri)
        } catch (e: Throwable) {
            Log.e(TAG, "decode failed for $uri", e)
            return PipelineOutcome.TransportFailure(
                homes.snaix.app.yank.domain.vlm.VlmError.Http(-1, e.message ?: "image unreadable")
            )
        }
        val downscaled = downscaleIfNeeded(bitmap, longEdgeMax = 1600)
        return capture.process(downscaled, source = Source.IMAGE_PICK)
    }

    private fun decodeBitmap(uri: Uri): Bitmap {
        val file = cacheToTempFile(uri)
        try {
            return try {
                decodeViaImageStack(file)
            } catch (image: Throwable) {
                Log.w(TAG, "image stack failed for $uri, trying heif coder", image)
                runCatching { decodeViaHeifCoder(file) }
                    .getOrElse { heif -> heif.addSuppressed(image); throw heif }
            }
        } finally {
            file.delete()
        }
    }

    private fun cacheToTempFile(uri: Uri): File {
        val tmp = File.createTempFile("imgpick_", ".bin", context.cacheDir)
        context.contentResolver.openInputStream(uri).use {
            checkNotNull(it) { "openInputStream returned null for $uri" }
            tmp.outputStream().use { out -> it.copyTo(out) }
        }
        check(tmp.length() > 0) { "downloaded $uri is empty" }
        return tmp
    }

    private fun decodeViaImageStack(file: File): Bitmap {
        val source = ImageDecoder.createSource(file)
        return ImageDecoder.decodeBitmap(source) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    // libheif-backed: handles Apple HEIC variants the platform stack rejects.
    private fun decodeViaHeifCoder(file: File): Bitmap =
        HeifCoder().decode(file.readBytes())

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
