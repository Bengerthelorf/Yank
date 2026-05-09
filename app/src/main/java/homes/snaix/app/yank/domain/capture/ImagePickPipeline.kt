package homes.snaix.app.yank.domain.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import homes.snaix.app.yank.data.db.Source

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

    private fun decodeBitmap(uri: Uri): Bitmap = try {
        decodeViaImageStack(uri)
    } catch (image: Throwable) {
        Log.w(TAG, "image stack failed for $uri, trying media stack", image)
        runCatching { decodeViaMediaStack(uri) }
            .getOrElse { media -> media.addSuppressed(image); throw media }
    }

    private fun decodeViaImageStack(uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun decodeViaMediaStack(uri: Uri): Bitmap {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            return checkNotNull(mmr.primaryImage) { "primaryImage null for $uri" }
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
