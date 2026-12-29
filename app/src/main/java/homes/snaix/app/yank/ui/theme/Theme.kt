package homes.snaix.app.yank.ui.theme

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.view.setPadding
import homes.snaix.app.yank.R
import kotlin.math.roundToInt

internal fun Context.dp(size: Int) = (size * resources.displayMetrics.density).roundToInt()
internal val Context.touch get() = resources.getDimensionPixelSize(R.dimen.control_touch_size)
internal val Context.gap get() = resources.getDimensionPixelSize(R.dimen.action_button_spacing)

internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun LinearLayout.full(child: View, top: Int = 0) {
    addView(child, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(top) })
}

internal fun Context.rounded(fill: Int = panel, radius: Int = 24) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
}

internal fun Context.icon(res: Int, tint: Int = ink) =
    AppCompatResources.getDrawable(this, res)?.mutate()?.apply { setTint(tint) }

internal fun View.feedback(borderless: Boolean = false) {
    val style = TypedValue()
    val attr = if (borderless) android.R.attr.selectableItemBackgroundBorderless else android.R.attr.selectableItemBackground
    if (context.theme.resolveAttribute(attr, style, true)) foreground = AppCompatResources.getDrawable(context, style.resourceId)
}

internal fun Context.iconButton(image: Int, label: Int, action: () -> Unit) =
    AppCompatImageButton(this).apply {
        background = null
        feedback(borderless = true)
        contentDescription = getString(label)
        setImageDrawable(icon(image, accent))
        setPadding(dp(12))
        minimumHeight = touch
        minimumWidth = touch
        setOnClickListener { action() }
    }
