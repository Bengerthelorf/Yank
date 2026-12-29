package homes.snaix.app.yank.ui.theme

import android.content.Context
import androidx.core.graphics.TypefaceCompat
import android.text.TextUtils
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView

// The system font family follows Samsung font settings, including downloaded fonts.
internal fun Context.label(size: Int = 17, color: Int = ink, bold: Boolean = false) =
    AppCompatTextView(this).apply {
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = TypefaceCompat.create(context, typeface, 600, false)
    }

internal fun TextView.limit(lines: Int) {
    maxLines = lines
    ellipsize = TextUtils.TruncateAt.END
}
