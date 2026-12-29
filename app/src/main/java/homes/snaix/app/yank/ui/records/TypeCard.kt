package homes.snaix.app.yank.ui.records

import android.content.Context
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.request.CachePolicy
import dev.oneuiproject.oneui.R as Oui
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.ui.common.copyEntity
import homes.snaix.app.yank.ui.common.showActions
import homes.snaix.app.yank.ui.theme.*
import java.io.File

internal sealed interface Row {
    data class Header(val title: Int) : Row
    data class Item(val entity: HistoryEntity) : Row
}

private object RowDiff : DiffUtil.ItemCallback<Row>() {
    override fun areItemsTheSame(old: Row, new: Row) =
        if (old is Row.Item && new is Row.Item) old.entity.id == new.entity.id else old == new
    override fun areContentsTheSame(old: Row, new: Row) = old == new
}

internal class HistoryAdapter(private val host: MainActivity) : ListAdapter<Row, RecyclerView.ViewHolder>(RowDiff) {
    init { stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY }

    fun recordAt(index: Int) = (currentList.getOrNull(index) as? Row.Item)?.entity
    override fun getItemViewType(position: Int) = if (getItem(position) is Row.Header) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val view = if (viewType == 0) host.label(14, host.muted, bold = true).apply {
            setPaddingRelative(host.dp(16), host.dp(16), host.dp(16), host.dp(4))
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        } else TypeCard(host)
        view.layoutParams = RecyclerView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = host.gap }
        return object : RecyclerView.ViewHolder(view) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is Row.Header -> (holder.itemView as TextView).setText(item.title)
            is Row.Item -> (holder.itemView as TypeCard).bind(host, item.entity)
        }
    }
}

private class TypeCard(context: Context) : LinearLayout(context) {
    private val glyph = ImageView(context)
    private val heading = context.label(14, context.muted)
    private val primary = context.label(26, bold = true)
    private val summary = context.label(15, context.muted)
    private val date = context.label(13, context.muted)
    private val preview = ImageView(context)
    private val copy = context.iconButton(Oui.drawable.ic_oui_copy_outline, R.string.action_copy) {}

    init {
        with(context) {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded()
            clipToOutline = true
            feedback()
            setPaddingRelative(dp(16), dp(15), dp(8), dp(15))
            glyph.background = symbolBackground()
            glyph.setPadding(dp(9))
            addView(glyph, LayoutParams(dp(40), dp(40)).apply {
                marginEnd = dp(12)
                gravity = Gravity.TOP
                topMargin = dp(2)
            })
            val body = column()
            body.full(heading)
            body.full(primary, 2)
            body.full(summary, 3)
            body.full(date, 5)
            addView(body, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            preview.apply {
                background = rounded(radius = 10)
                clipToOutline = true
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            addView(preview, LayoutParams(dp(48), dp(58)).apply { marginStart = gap })
            addView(copy, touch, touch)
            heading.limit(2)
            primary.limit(2)
            summary.limit(3)
        }
    }

    fun bind(host: MainActivity, item: HistoryEntity) = with(context) {
        val kind = RecordType.fromDiscriminator(item.type)
        val note = kind == null
        glyph.setImageDrawable(icon(kind.symbol, accent))
        heading.isVisible = !note
        heading.text = listOfNotNull(typeTitle(kind), item.displaySecondary?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
        primary.text = item.displayPrimary.ifBlank { typeTitle(kind) }
        primary.textSize = if (note || kind == RecordType.Todo || item.displayPrimary.length > 12) 18f else 27f
        summary.isVisible = note && !item.displaySecondary.isNullOrBlank()
        summary.text = item.displaySecondary
        val upcoming = item.pinAt?.takeIf { it > System.currentTimeMillis() }
        val moment = upcoming ?: item.eventTime ?: item.createdAt
        val formatted = DateUtils.formatDateTime(context, moment,
            DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        date.text = when {
            item.archived -> getString(R.string.archived_time, formatted)
            upcoming != null -> getString(R.string.remind_time, formatted)
            item.eventTime != null -> getString(R.string.event_time, formatted)
            else -> formatted
        }
        date.setTextColor(if (upcoming != null) accent else muted)
        preview.isVisible = item.screenshotPath != null && resources.configuration.screenWidthDp >= 380 &&
            resources.configuration.fontScale < 1.3f
        preview.load(if (preview.isVisible) item.screenshotPath?.let(::File) else null) {
            diskCachePolicy(CachePolicy.DISABLED)
        }
        copy.contentDescription = getString(R.string.copy_item, item.displayPrimary)
        copy.setOnClickListener { copyEntity(item) }
        setOnClickListener { host.showDetail(item.id) }
        setOnLongClickListener { host.showActions(item); true }
    }
}
