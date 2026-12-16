package com.zohan.nghekinhthanh1925

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class VerseActionDialog(
    private val activity: Activity,
    private val palette: ReaderPalette,
    private val bookName: String,
    private val bookCode: String,
    private val chapter: Int,
    private val globalOrder: Int,
    private val versionCode: String,
    private val secondaryVersionCode: String?,
    private val verse: BibleVerse,
    private val secondaryText: String?,
    private val store: ReaderDataStore,
    private val onChanged: () -> Unit
) {
    fun show() {
        val currentMark = store.markFor(bookCode, chapter, verse.number)
        val isBookmarked = currentMark?.bookmarked == true
        val currentHighlight = currentMark?.highlight ?: VerseHighlight.NONE
        val reference = "$bookName $chapter:${verse.number}"
        val formattedText = buildFormattedQuote(reference)

        var dialog: AlertDialog? = null
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        root.addView(TextView(activity).apply {
            text = verse.text
            textSize = 15f
            setTextColor(palette.muted)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(palette.background, palette.border, 10)
        }, matchWrap().apply { bottomMargin = dp(14) })

        root.addView(actionButton(ui("Sao chép câu này", "Copy verse"), "verseCopy") {
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(reference, formattedText))
            Toast.makeText(activity, ui("Đã sao chép $reference", "Copied $reference"), Toast.LENGTH_SHORT).show()
            dialog?.dismiss()
        }, matchWrap().apply { bottomMargin = dp(8) })

        root.addView(actionButton(ui("Chia sẻ câu này", "Share verse"), "verseShare") {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, reference)
                putExtra(Intent.EXTRA_TEXT, formattedText)
            }
            activity.startActivity(Intent.createChooser(shareIntent, ui("Chia sẻ câu Kinh Thánh", "Share Bible verse")))
            dialog?.dismiss()
        }, matchWrap().apply { bottomMargin = dp(8) })

        root.addView(actionButton(
            if (isBookmarked) ui("Bỏ đánh dấu", "Remove bookmark") else ui("Đánh dấu câu này", "Bookmark verse"),
            "verseBookmark"
        ) {
            val added = store.toggleBookmark(bookCode, chapter, verse.number, globalOrder, verse.text)
            Toast.makeText(
                activity,
                if (added) ui("Đã đánh dấu $reference", "Bookmarked $reference")
                else ui("Đã bỏ đánh dấu $reference", "Removed bookmark"),
                Toast.LENGTH_SHORT
            ).show()
            onChanged()
            dialog?.dismiss()
        }, matchWrap().apply { bottomMargin = dp(14) })

        root.addView(TextView(activity).apply {
            text = ui("Tô màu nổi bật", "Highlight")
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.muted)
            setPadding(0, 0, 0, dp(8))
        }, matchWrap())

        val colorRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val colorChoices = listOf(
            VerseHighlight.NONE to ui("Không", "None"),
            VerseHighlight.YELLOW to ui("Vàng", "Yellow"),
            VerseHighlight.GREEN to ui("Xanh lá", "Green"),
            VerseHighlight.BLUE to ui("Xanh", "Blue")
        )
        colorChoices.forEachIndexed { index, (highlight, label) ->
            val selected = highlight == currentHighlight
            val fill = if (highlight == VerseHighlight.NONE) palette.background else palette.highlightColor(highlight)
            val borderColor = if (selected) palette.accent else palette.border
            val strokeWidth = if (selected) dp(2) else dp(1)
            val button = Button(activity).apply {
                text = label
                tag = "verseHighlight:${highlight.name}"
                isSelected = selected
                isAllCaps = false
                textSize = 13f
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setTextColor(palette.text)
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(fill)
                    setStroke(strokeWidth, borderColor)
                }
                setOnClickListener {
                    store.setHighlight(bookCode, chapter, verse.number, globalOrder, verse.text, highlight)
                    onChanged()
                    dialog?.dismiss()
                }
            }
            colorRow.addView(button, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                if (index > 0) marginStart = dp(6)
            })
        }
        root.addView(colorRow, matchWrap())

        dialog = AlertDialog.Builder(activity)
            .setTitle(reference)
            .setView(root)
            .setNegativeButton(ui("Đóng", "Close"), null)
            .create()
        dialog.show()
    }

    private fun buildFormattedQuote(reference: String): String = buildString {
        append("\"${verse.text}\"\n— $reference ($versionCode)")
        if (!secondaryVersionCode.isNullOrBlank() && !secondaryText.isNullOrBlank()) {
            append("\n\n\"$secondaryText\"\n— $reference ($secondaryVersionCode)")
        }
    }

    private fun actionButton(label: String, buttonTag: String, action: () -> Unit): Button = Button(activity).apply {
        text = label
        tag = buttonTag
        isAllCaps = false
        textSize = 16f
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        minimumHeight = dp(50)
        setTextColor(palette.text)
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(palette.background, palette.border, 10)
        setOnClickListener { action() }
    }

    private fun rounded(fill: Int, stroke: Int, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun ui(vi: String, en: String) = UiLanguage.text(activity, vi, en)
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
