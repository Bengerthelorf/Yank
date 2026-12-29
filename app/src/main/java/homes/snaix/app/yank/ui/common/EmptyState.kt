package homes.snaix.app.yank.ui.common

import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatButton
import androidx.core.widget.NestedScrollView
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.theme.*

internal class EmptyState(context: Context) : NestedScrollView(context) {
    private val column = context.column()
    private val symbol = ImageView(context)
    private val title = context.label(21, bold = true)
    private val description = context.label(15, context.muted)
    private val button = LayoutInflater.from(context)
        .inflate(R.layout.primary_action, column, false) as AppCompatButton

    init {
        isFillViewport = true
        addView(column)
        with(context) {
            column.gravity = Gravity.CENTER
            column.setPadding(dp(32), dp(24), dp(32), dp(32))
            title.gravity = Gravity.CENTER
            description.gravity = Gravity.CENTER
            button.setTextColor(foreground(accent))
            column.addView(symbol, dp(54), dp(54))
            column.full(title, 18)
            column.full(description, 8)
            column.addView(button, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(22) })
        }
    }

    fun show(image: Int, heading: Int, text: Int, action: Int, onClick: () -> Unit) {
        visibility = View.VISIBLE
        symbol.setImageDrawable(context.icon(image, context.muted))
        title.setText(heading)
        description.setText(text)
        button.setText(action)
        button.setOnClickListener { onClick() }
    }
}
