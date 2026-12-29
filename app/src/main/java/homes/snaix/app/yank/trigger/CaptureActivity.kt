package homes.snaix.app.yank.trigger

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import homes.snaix.app.yank.R
import homes.snaix.app.yank.domain.capture.CaptureService

class CaptureActivity : ComponentActivity() {
    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val grant = result.data
        if (result.resultCode == RESULT_OK && grant != null) {
            startForegroundService(Intent(this, CaptureService::class.java)
                .putExtra(CaptureService.GRANT, grant))
        } else {
            Toast.makeText(this, R.string.capture_projection_denied, Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        requestScreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            Toast.makeText(this, R.string.capture_locked, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else requestScreen()
    }

    private fun requestScreen() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }
}
