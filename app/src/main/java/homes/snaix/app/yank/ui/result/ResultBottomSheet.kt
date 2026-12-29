package homes.snaix.app.yank.ui.result

import android.widget.ImageView
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatCheckBox
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.domain.capture.PipelineOutcome
import homes.snaix.app.yank.ui.common.ImageImport
import homes.snaix.app.yank.ui.notes.noteEditor
import homes.snaix.app.yank.ui.records.RecordType
import homes.snaix.app.yank.domain.schema.type
import homes.snaix.app.yank.domain.schema.displayPrimary
import homes.snaix.app.yank.ui.theme.*

internal fun MainActivity.showFailure(problem: PipelineOutcome.Failure, importer: ImageImport): AlertDialog {
    val prompt = AlertDialog.Builder(this).setTitle(R.string.result_recognize_failed)
        .setMessage(problem.message)
        .setOnCancelListener { importer.clear() }
        .setNegativeButton(R.string.action_cancel) { _, _ -> importer.clear() }
    if (problem.message == R.string.capture_no_api_key) {
        prompt.setPositiveButton(R.string.tab_settings) { _, _ ->
            importer.clear()
            selectTab(R.id.settings)
        }
    } else {
        prompt.setPositiveButton(R.string.action_retry) { _, _ -> importer.process() }
    }
    if (!problem.draft.isNullOrBlank()) {
        prompt.setNeutralButton(R.string.action_save_as_notes) { _, _ ->
            importer.clear()
            noteEditor(draft = problem.draft)
        }
    }
    return prompt.show()
}

internal fun MainActivity.showReview(item: PipelineOutcome.Review, importer: ImageImport): AlertDialog {
    // The preview shares the in-memory bitmap. No file or permission is retained on cancel.
    val body = column().apply { setPadding(dp(24), gap, dp(24), 0) }
    val previewHeight = minOf(resources.displayMetrics.heightPixels / 4, dp(196))
    body.full(ImageView(this).apply {
        contentDescription = getString(R.string.screenshot)
        minimumHeight = touch
        adjustViewBounds = true
        scaleType = ImageView.ScaleType.FIT_CENTER
        maxHeight = previewHeight
        setImageBitmap(item.image)
        background = rounded(radius = 12)
        clipToOutline = true
        setOnClickListener {
            maxHeight = if (maxHeight == previewHeight) Int.MAX_VALUE else previewHeight
            requestLayout()
        }
    })
    val dialog = AlertDialog.Builder(this).setTitle(R.string.review_codes)
        .setView(ScrollView(this).apply { addView(body) })
        .setPositiveButton(R.string.action_save) { _, _ -> importer.confirm(item) }
        .setNegativeButton(R.string.action_cancel) { _, _ -> importer.clear() }
        .setOnCancelListener { importer.clear() }
        .create()
    fun update() {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = item.selected.any { it }
    }
    item.items.forEachIndexed { i, record ->
        val label = RecordType.fromDiscriminator(record.type)?.labelRes
        val kind = if (label == null) record.type else getString(label)
        val summary = "$kind  ·  " + record.displayPrimary()
        body.full(AppCompatCheckBox(this).apply {
            text = if (i < item.matches.size) summary else getString(R.string.model_proposed, summary)
            textSize = 17f
            setTextColor(ink)
            minimumHeight = touch
            setPaddingRelative(gap, gap, 0, gap)
            isChecked = item.selected[i]
            setOnCheckedChangeListener { _, checked ->
                item.selected[i] = checked
                update()
            }
        }, if (i == 0) 8 else 0)
    }
    dialog.show()
    update()
    return dialog
}
