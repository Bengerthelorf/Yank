package homes.snaix.app.yank.domain.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.annotation.RequiresApi
import android.graphics.ImageDecoder
import android.net.Uri
import homes.snaix.app.yank.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import homes.snaix.app.yank.data.db.Source
import java.io.File

class ImagePickPipeline(
    private val context: Context,
    private val capture: CapturePipeline,
) {
    suspend fun process(uri: Uri, localOnly: Boolean = false): PipelineOutcome {
        val bitmap = try {
            withContext(Dispatchers.IO) { decodeBitmap(uri) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return PipelineOutcome.Failure(R.string.error_image_unreadable)
        }
        val downscaled = withContext(Dispatchers.Default) { downscaleIfNeeded(bitmap, longEdgeMax = 2000) }
        return capture.process(downscaled, source = Source.IMAGE_PICK, localOnly = localOnly)
    }

    private fun decodeBitmap(uri: Uri): Bitmap {
        require(uri.scheme == "content")
        val file = File.createTempFile("imgpick_", ".bin", context.cacheDir)
        try {
            // A sharing app may supply a stream of unknown length. Bound the temporary copy.
            checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n == -1) break
                        total += n
                        require(n > 0 && total <= 48L * 1024 * 1024)
                        output.write(buffer, 0, n)
                    }
                    require(total > 0)
                }
            }
            return decodeSystemImage(file)
        } finally {
            file.delete()
        }
    }

    internal fun decodeSystemImage(file: File): Bitmap =
        if (Build.VERSION.SDK_INT >= 28) decodeViaImageStack(file) else decodeLegacy(file)

    private fun decodeLegacy(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val side = maxOf(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            while (side / inSampleSize.coerceAtLeast(1) > 3000) {
                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
            }
        }
        return checkNotNull(BitmapFactory.decodeFile(file.path, options))
    }

    @RequiresApi(28)
    private fun decodeViaImageStack(file: File): Bitmap {
        val source = ImageDecoder.createSource(file)
        return ImageDecoder.decodeBitmap(source) { d, info, _ ->
            val size = info.size
            val ratio = 2000f / maxOf(size.width, size.height)
            if (ratio < 1f) d.setTargetSize(
                (size.width * ratio).toInt().coerceAtLeast(1), (size.height * ratio).toInt().coerceAtLeast(1)
            )
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun downscaleIfNeeded(src: Bitmap, longEdgeMax: Int): Bitmap {
        val long = maxOf(src.width, src.height)
        if (long <= longEdgeMax) return src
        val scale = longEdgeMax.toFloat() / long
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(src, w, h, true)
        if (out !== src) src.recycle()
        return out
    }
}
