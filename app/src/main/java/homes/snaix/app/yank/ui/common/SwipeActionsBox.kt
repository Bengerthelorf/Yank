package homes.snaix.app.yank.ui.common

import android.graphics.Canvas
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.ui.theme.*

internal class SwipeActionsBox(
    private val itemAt: (Int) -> HistoryEntity?,
    private val apply: (HistoryEntity, SwipeAction) -> Unit,
) : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
    var actions = SwipeActions(null, null)

    override fun getSwipeDirs(list: RecyclerView, holder: RecyclerView.ViewHolder): Int {
        val item = itemAt(holder.bindingAdapterPosition) ?: return 0
        val left = if (actions.action(item, true) == null) 0 else ItemTouchHelper.LEFT
        val right = if (actions.action(item, false) == null) 0 else ItemTouchHelper.RIGHT
        return left or right
    }

    override fun onMove(list: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder) = false

    override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {
        val position = holder.bindingAdapterPosition
        val item = itemAt(position) ?: return
        holder.bindingAdapter?.notifyItemChanged(position)
        actions.action(item, direction == ItemTouchHelper.LEFT)?.let { apply(item, it) }
    }

    override fun onChildDraw(
        c: Canvas, list: RecyclerView, holder: RecyclerView.ViewHolder, dx: Float, dy: Float,
        actionState: Int, isCurrentlyActive: Boolean,
    ) {
        val view = holder.itemView
        val item = itemAt(holder.bindingAdapterPosition)
        if (dx != 0f && item != null) actions.action(item, dx < 0)?.let { action ->
            with(view.context) {
                val fill = if (action == SwipeAction.Delete) errorColor else accent
                rounded(fill).apply {
                    setBounds(view.left, view.top, view.right, view.bottom)
                    draw(c)
                }
                val x = if (dx < 0) view.right - dp(34) else view.left + dp(34)
                val y = (view.top + view.bottom) / 2
                val half = dp(13)
                icon(action.icon, foreground(fill))?.apply {
                    setBounds(x - half, y - half, x + half, y + half)
                    draw(c)
                }
            }
        }
        super.onChildDraw(c, list, holder, dx, dy, actionState, isCurrentlyActive)
    }
}
