package homes.snaix.app.yank.domain.local

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.domain.schema.Recognition
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalRecognizerTest {
    @Test fun offlineScreenshotWithTwoOrders() = runBlocking {
        val sample = Bitmap.createBitmap(960, 920, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        Canvas(sample).apply {
            drawColor(Color.WHITE)
            paint.textSize = 55f
            drawText("取餐码", 90f, 136f, paint)
            paint.textSize = 102f
            drawText("A356", 90f, 260f, paint)
            paint.textSize = 55f
            drawText("取件码", 90f, 512f, paint)
            paint.textSize = 94f
            drawText("2-5-0392", 90f, 650f, paint)
        }
        val text = LocalRecognizer().read(sample)
        assertThat(LocalCodes.extract(text)).containsExactly(
            Recognition.Pickup(number = "A356"), Recognition.Express(number = "2-5-0392")
        )
        Unit
    }
}
