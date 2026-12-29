package homes.snaix.app.yank.ui.theme

import android.content.Context
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import homes.snaix.app.yank.R

internal val Context.accent get() = themeColor(androidx.appcompat.R.attr.colorAccent)
internal val Context.panel get() = getColor(R.color.panel)
internal val Context.ink get() = themeColor(android.R.attr.textColorPrimary)
internal val Context.muted get() = ColorUtils.blendARGB(themeColor(android.R.attr.textColorSecondary), ink, .24f)
internal val Context.errorColor get() = themeColor(android.R.attr.colorError)

internal fun Context.themeColor(attr: Int): Int {
    val a = obtainStyledAttributes(intArrayOf(attr))
    return try { a.getColorStateList(0)?.defaultColor ?: Color.GRAY } finally { a.recycle() }
}

internal fun foreground(fill: Int): Int =
    if (ColorUtils.calculateContrast(Color.WHITE, fill) >= 4.5) Color.WHITE else Color.BLACK
