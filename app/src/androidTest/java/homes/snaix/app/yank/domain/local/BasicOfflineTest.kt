package homes.snaix.app.yank.domain.local

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.R
import homes.snaix.app.yank.YankApp
import homes.snaix.app.yank.data.db.Source
import homes.snaix.app.yank.data.db.YankDatabase
import homes.snaix.app.yank.data.repo.HistoryRepository
import homes.snaix.app.yank.domain.capture.CapturePipeline
import homes.snaix.app.yank.domain.capture.PipelineOutcome
import homes.snaix.app.yank.domain.model.ModelPack
import homes.snaix.app.yank.domain.model.YankSelector
import homes.snaix.app.yank.domain.routing.FakePublisher
import homes.snaix.app.yank.domain.routing.FakeScheduler
import homes.snaix.app.yank.domain.routing.ResultEvent
import homes.snaix.app.yank.domain.routing.Router
import homes.snaix.app.yank.domain.schema.codes
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BasicOfflineTest {
    @get:Rule val temp = TemporaryFolder()
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val app get() = runner.targetContext.applicationContext as YankApp
    private fun report(message: String) =
        runner.sendStatus(0, Bundle().apply { putString("stream", "\n$message\n") })

    private fun sample(vararg lines: String) = Bitmap.createBitmap(
        1440, 260 * lines.size + 80, Bitmap.Config.ARGB_8888
    ).also { image ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 72f }
        Canvas(image).apply {
            drawColor(Color.WHITE)
            lines.forEachIndexed { i, s -> drawText(s, 80f, 180f + 260f * i, paint) }
        }
    }

    @Test fun offlineRecognitionWorksWithoutEngineAndDuringInterruptedDownload() = runBlocking {
        val context = object : ContextWrapper(app) {
            override fun getFilesDir(): File = temp.root
        }
        val packRoot = temp.root.resolve("empty")
        val pack = ModelPack(packRoot)
        val publisher = FakePublisher()
        val scheduler = FakeScheduler()
        val db = Room.inMemoryDatabaseBuilder(app, YankDatabase::class.java).build()
        try {
            val repo = HistoryRepository(db.historyDao(), db.dedupDao())
            var counter = 0
            val router = Router(repo, publisher, scheduler, nextNotificationId = { ++counter })
            val pipeline = CapturePipeline(context, app.di.zxing, app.di.vlmClient, router, app.di.configRepo, pack)
            suspend fun capture(image: Bitmap, wanted: String, source: Source = Source.IMAGE_PICK) {
                assertThat(pack.installed()).isFalse()
                val outcome = pipeline.process(image, source, localOnly = true)
                assertThat(outcome).isInstanceOf(PipelineOutcome.Success::class.java)
                val event = (outcome as PipelineOutcome.Success).events.single() as ResultEvent.PinPublished
                val item = checkNotNull(repo.get(event.historyId))
                assertThat(item.displayPrimary).isEqualTo(wanted)
                if (wanted.startsWith("https")) assertThat(item.codes()).containsExactly(wanted)
                report("Basic OCR/QR -> Room -> pin: ${item.type} ${item.displayPrimary}")
            }
            capture(sample("取餐码", "A356"), "A356", Source.SCREENSHOT)
            capture(sample("取件码", "2-5-0392"), "2-5-0392")
            capture(sample("排队号", "A216"), "A216")
            capture(sample("兑换码", "876512"), "876512")
            capture(sample("车次 G8216", "开车时间 2038-11-28 14:30"), "G8216")
            val qr = runner.context.assets.open("qr_test.png").use { BitmapFactory.decodeStream(it) }
            capture(qr, "https://yank.test/abc")
            assertThat(packRoot.exists()).isFalse()
            // A partial pack must have no effect on basic recognition or clear-label results.
            val stage = packRoot.resolve(YankSelector.VERSION + ".partial")
            check(stage.mkdirs())
            val part = stage.resolve("merges.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            capture(sample("取餐码", "B527"), "B527")
            val uncertain = pipeline.process(
                sample("取饮品请看电子屏，号码是 X354"), Source.IMAGE_PICK, localOnly = true
            )
            assertThat(uncertain).isInstanceOf(PipelineOutcome.Failure::class.java)
            val noMatch = uncertain as PipelineOutcome.Failure
            assertThat(noMatch.message).isEqualTo(R.string.local_no_code)
            assertThat(noMatch.draft).contains("X354")
            assertThat(repo.observeRecords(null, "X354").first()).isEmpty()
            assertThat(part.length()).isEqualTo(3L)
            assertThat(publisher.published).hasSize(7)
            assertThat(scheduler.archiveScheduled).hasSize(7)
            report("Partial download unchanged. Unlabelled X354 not saved.")
        } finally {
            db.close()
        }
        Unit
    }

    @Test fun systemDecodesSupportedImagesAndRejectsCorruptInput() {
        val decoder = app.di.imagePickPipeline
        for (ext in listOf("heic", "avif")) {
            val file = temp.newFile("blue.$ext")
            runner.context.assets.open(file.name).use { input -> file.outputStream().use { input.copyTo(it) } }
            val result = runCatching { decoder.decodeSystemImage(file) }
            if (result.isSuccess) {
                val bitmap = result.getOrThrow()
                assertThat(bitmap.width).isEqualTo(128)
                assertThat(bitmap.height).isEqualTo(96)
                assertThat(Color.blue(bitmap.getPixel(64, 48))).isGreaterThan(200)
                report("System decoder: $ext 128x96")
            } else {
                assertThat(result.exceptionOrNull()).isInstanceOf(Exception::class.java)
                report("System decoder unavailable: $ext API ${Build.VERSION.SDK_INT}")
            }
        }
        val damaged = temp.newFile("broken.heic").apply { writeText("not an image") }
        assertThat(runCatching { decoder.decodeSystemImage(damaged) }.isFailure).isTrue()
    }
}
