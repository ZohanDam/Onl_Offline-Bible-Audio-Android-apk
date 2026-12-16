package com.zohan.nghekinhthanh1925

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class BookmarksDialog(
    private val activity: Activity,
    private val palette: ReaderPalette,
    private val books: List<BibleBook>,
    private val store: ReaderDataStore,
    private val onJump: (bookCode: String, chapter: Int, verseNumber: String) -> Unit,
    private val onChanged: () -> Unit,
    private val onExportBackup: () -> Unit,
    private val onImportBackup: () -> Unit
) {
    private val bookNames = books.associate { it.code to it.name }

    fun show() {
        var dialog: AlertDialog? = null
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }

        fun rebuild() {
            content.removeAllViews()
            val marks = store.allMarks()
            val readTotal = store.readCount()
            val totalSeconds = store.totalReadingSeconds()
            val todaySeconds = store.todayReadingSeconds()
            if (totalSeconds > 0L || readTotal > 0) {
                val summaryCard = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    tag = "readingTimeSummary"
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = rounded(palette.background, palette.border, 10)
                }
                if (totalSeconds > 0L) {
                    val todayText = ReaderDataStore.formatReadingDuration(activity, todaySeconds)
                    val totalText = ReaderDataStore.formatReadingDuration(activity, totalSeconds)
                    summaryCard.addView(TextView(activity).apply {
                        text = ui(
                            "Thời gian đọc: Hôm nay $todayText  •  Tổng $totalText",
                            "Reading time: Today $todayText  •  Total $totalText"
                        )
                        textSize = 14f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(palette.text)
                    }, matchWrap())
                }
                if (readTotal > 0) {
                    summaryCard.addView(TextView(activity).apply {
                        text = ui(
                            "Tiến độ: đã đọc/nghe $readTotal / ${ReaderDataStore.TOTAL_CHAPTERS} chương",
                            "Progress: $readTotal / ${ReaderDataStore.TOTAL_CHAPTERS} chapters finished"
                        )
                        textSize = 13f
                        setTextColor(palette.muted)
                        if (totalSeconds > 0L) setPadding(0, dp(4), 0, 0)
                    }, matchWrap())
                }
                content.addView(summaryCard, matchWrap().apply { bottomMargin = dp(12) })
            }

            if (marks.isEmpty()) {
                content.addView(TextView(activity).apply {
                    text = ui(
                        "Chưa có câu nào được tô màu.\nChạm vào một hoặc nhiều câu khi đọc Kinh Thánh để tô màu, sao chép hoặc chia sẻ.",
                        "No highlighted verses yet.\nTap one or more verses while reading to highlight, copy, or share."
                    )
                    textSize = 15f
                    setTextColor(palette.muted)
                    setPadding(dp(14), dp(18), dp(14), dp(18))
                    background = rounded(palette.background, palette.border, 10)
                }, matchWrap().apply { bottomMargin = dp(16) })
            } else {
                marks.forEach { mark ->
                    val bookName = bookNames[mark.bookCode] ?: mark.bookCode
                    val fill = if (mark.highlight != VerseHighlight.NONE) {
                        palette.highlightColor(mark.highlight)
                    } else {
                        palette.background
                    }
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        tag = "savedMark:${mark.key}"
                        setPadding(dp(14), dp(12), dp(14), dp(10))
                        background = rounded(fill, palette.border, 10)
                        setOnClickListener {
                            dialog?.dismiss()
                            onJump(mark.bookCode, mark.chapter, mark.verseNumber)
                        }
                    }
                    val header = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val prefix = if (mark.bookmarked) "★ " else ""
                    header.addView(TextView(activity).apply {
                        text = "$prefix$bookName ${mark.chapter}:${mark.verseNumber}"
                        textSize = 16f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(palette.emphasis)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    header.addView(Button(activity).apply {
                        text = ui("Xóa", "Remove")
                        tag = "removeMark:${mark.key}"
                        isAllCaps = false
                        textSize = 13f
                        minWidth = 0
                        minimumWidth = 0
                        minHeight = 0
                        minimumHeight = dp(38)
                        setTextColor(palette.muted)
                        setPadding(dp(12), dp(4), dp(12), dp(4))
                        background = rounded(palette.surface, palette.border, 8)
                        setOnClickListener {
                            store.removeMark(mark.bookCode, mark.chapter, mark.verseNumber)
                            onChanged()
                            rebuild()
                        }
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    row.addView(header, matchWrap())
                    if (mark.preview.isNotBlank()) {
                        row.addView(TextView(activity).apply {
                            text = mark.preview
                            textSize = 15f
                            setTextColor(palette.text)
                            setPadding(0, dp(6), 0, 0)
                        }, matchWrap())
                    }
                    content.addView(row, matchWrap().apply { bottomMargin = dp(8) })
                }
            }

            content.addView(TextView(activity).apply {
                text = ui("Sao lưu dữ liệu", "Backup saved data")
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette.text)
                setPadding(dp(2), dp(10), dp(2), dp(4))
            }, matchWrap())
            content.addView(TextView(activity).apply {
                text = ui(
                    "Lưu câu đã tô màu, thời gian & tiến độ đọc, và danh sách phát lặp.",
                    "Saves highlights, reading time & progress, and playback loops."
                )
                textSize = 13f
                setTextColor(palette.muted)
                setPadding(dp(2), 0, dp(2), dp(10))
            }, matchWrap())

            val backupRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            backupRow.addView(outlinedButton(ui("Lưu ra tệp", "Save backup"), "backupExport") {
                dialog?.dismiss()
                onExportBackup()
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
            backupRow.addView(outlinedButton(ui("Khôi phục từ tệp", "Restore backup"), "backupImport") {
                dialog?.dismiss()
                onImportBackup()
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
            content.addView(backupRow, matchWrap())
        }

        rebuild()
        dialog = AlertDialog.Builder(activity)
            .setTitle(ui("Câu đã tô màu", "Highlights"))
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton(ui("Đóng", "Close"), null)
            .create()
        dialog.show()
    }

    private fun outlinedButton(label: String, buttonTag: String, action: () -> Unit): Button = Button(activity).apply {
        text = label
        tag = buttonTag
        isAllCaps = false
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(palette.text)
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
