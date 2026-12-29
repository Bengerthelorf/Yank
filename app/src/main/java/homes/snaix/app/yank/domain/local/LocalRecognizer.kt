package homes.snaix.app.yank.domain.local

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.tasks.await

class LocalRecognizer {
    private val reader by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun read(image: Bitmap): String {
        val result = reader.process(InputImage.fromBitmap(image, 0)).await()
        // OCR may split the heading and digits into separate blocks.
        return result.textBlocks.flatMap { it.lines }
            .sortedWith(compareBy({ it.boundingBox?.top }, { it.boundingBox?.left }))
            .joinToString("\n") { it.text }
    }
}
