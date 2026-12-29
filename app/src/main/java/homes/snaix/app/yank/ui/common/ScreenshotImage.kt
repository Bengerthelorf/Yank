package homes.snaix.app.yank.ui.common

import android.content.Context
import android.widget.ImageView
import coil.load
import coil.request.CachePolicy
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.theme.rounded
import java.io.File

internal fun Context.screenshot(path: String, full: Boolean = false) = ImageView(this).apply {
    scaleType = if (full) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
    adjustViewBounds = full
    contentDescription = getString(R.string.screenshot)
    background = rounded(radius = 14)
    clipToOutline = true
    load(File(path)) { diskCachePolicy(CachePolicy.DISABLED) }
}
