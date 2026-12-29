package homes.snaix.app.yank.domain.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/** One consent result, one virtual display. Never reuse the system grant. */
class MediaProjectionHolder(private val context: Context) {
    suspend fun capture(grant: Intent) = withTimeout(10_000) {
        // Let System UI remove the permission dialog's dim layer before requesting a frame.
        delay(250)
        val projection = checkNotNull(context.getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(Activity.RESULT_OK, grant))
        val callback = object : MediaProjection.Callback() {
            override fun onStop() = Unit
        }
        try {
            projection.registerCallback(callback, Handler(Looper.getMainLooper()))
            ScreenCapturer(context).captureOnce(projection)
        } finally {
            try { projection.unregisterCallback(callback) } finally { projection.stop() }
        }
    }
}
