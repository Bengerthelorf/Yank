package homes.snaix.app.yank.domain.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import homes.snaix.app.yank.data.db.Source
import java.nio.ByteBuffer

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
        val bytes = readJpegOrRaw(uri)
        check(bytes.isNotEmpty()) { "empty payload for $uri" }
        return ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        ) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
    }

    // Asks the provider to hand us JPEG (Google Photos transcodes iPhone
    // HEIC server-side); falls back to raw bytes when the provider doesn't
    // expose a JPEG variant.
    private fun readJpegOrRaw(uri: Uri): ByteArray {
        val resolver = context.contentResolver
        resolver.openTypedAssetFileDescriptor(uri, "image/jpeg", null)?.use { afd ->
            afd.createInputStream().use { return it.readBytes() }
        }
        return resolver.openInputStream(uri).use {
            checkNotNull(it) { "openInputStream returned null for $uri" }.readBytes()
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
