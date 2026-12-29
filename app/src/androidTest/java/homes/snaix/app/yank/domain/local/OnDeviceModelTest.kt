package homes.snaix.app.yank.domain.local

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.YankApp
import homes.snaix.app.yank.data.db.Source
import homes.snaix.app.yank.domain.capture.PipelineOutcome
import homes.snaix.app.yank.domain.schema.Recognition
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test

class OnDeviceModelTest {
    @Test fun unlabelledQuickCaptureRequiresAnExplicitChoice() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YankApp
        assumeNotNull(app.di.modelPack.directory())
        assumeTrue(app.di.configRepo.codeModelEnabled().first())
        val image = Bitmap.createBitmap(1440, 760, Bitmap.Config.ARGB_8888)
        Canvas(image).apply {
            drawColor(Color.WHITE)
            drawText("取饮品请看电子屏，号码是 X354", 88f, 388f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 82f
            })
        }
        val result = app.di.capturePipeline.process(image, Source.SCREENSHOT, localOnly = true)
        assertThat(result).isInstanceOf(PipelineOutcome.Review::class.java)
        val review = result as PipelineOutcome.Review
        assertThat(review.source).isEqualTo(Source.SCREENSHOT)
        assertThat(review.items).containsExactly(Recognition.Pickup("X354"))
        assertThat(review.selected.single()).isFalse()
        assertThat(app.di.capturePipeline.confirm(review)).isInstanceOf(PipelineOutcome.Failure::class.java)
        Unit
    }

    @Test fun classifiesExistingSpanWithoutGeneratingADigit() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YankApp
        val pack = app.di.modelPack.directory()
        assumeNotNull(pack)
        QwenCodeModel(requireNotNull(pack)).use { model ->
            val text = "面包出炉,请按号领取\n取单号为【V295】\n取餐台2楼"
            val scores = model.scores(text)
            assertThat(scores).hasLength(5)
            assertThat(scores[1]).isWithin(0.02f).of(0.99696f)
        }
    }
}
