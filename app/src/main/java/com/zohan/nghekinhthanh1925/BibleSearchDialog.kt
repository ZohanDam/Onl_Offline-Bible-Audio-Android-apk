package com.zohan.nghekinhthanh1925

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicInteger

class BibleSearchDialog(
    private val activity: Activity,
    private val palette: ReaderPalette,
    private val repository: BibleRepository,
    private val versionCode: String,
    private val books: List<BibleBook>,
    private val allBookNames: Map<String, List<String>>,
    private val backgroundExecutor: ExecutorService,
    private val handler: Handler,
    private val onJump: (bookCode: String, chapter: Int, verseNumber: String?) -> Unit
) {
    private val searchToken = AtomicInteger(0)
    private var closed = false

    fun show() {
        var dialog: AlertDialog? = null
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(8))
        }

        val inputRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val input = EditText(activity).apply {
            tag = "searchInput"
            hint = ui("Gõ từ hoặc tên sách (vd: Giăng 3:16)", "Words or passage (e.g. John 3:16)")
            contentDescription = ui("Ô tìm kiếm Kinh Thánh", "Bible search input")
            textSize = 16f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            minimumHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(palette.background, palette.border, 10)
        }
        val searchButton = Button(activity).apply {
            tag = "searchButton"
            text = ui("Tìm", "Search")
            isAllCaps = false
            textSize = 15f
            minWidth = 0
            minimumWidth = 0
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = rounded(palette.accent, null, 10)
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        })
        inputRow.addView(searchButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        root.addView(inputRow, matchWrap().apply { bottomMargin = dp(10) })

        val referenceButton = Button(activity).apply {
            tag = "searchReferenceJump"
            visibility = View.GONE
            isAllCaps = false
            textSize = 16f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.emphasis)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minimumHeight = dp(50)
            background = rounded(palette.selection, palette.border, 10)
        }
        root.addView(referenceButton, matchWrap().apply { bottomMargin = dp(10) })

        val statusView = TextView(activity).apply {
            tag = "searchStatus"
            text = ui(
                "Đang tìm trong bản $versionCode. Gõ không dấu vẫn tìm được.",
                "Searching in $versionCode."
            )
            textSize = 13f
            setTextColor(palette.muted)
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        root.addView(statusView, matchWrap())

        val resultsContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(activity).apply {
            addView(resultsContainer, matchWrap())
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)))

        fun updateReferenceShortcut(text: String) {
            val match = BibleSearch.parseReference(text, books, allBookNames)
            if (match == null) {
                referenceButton.visibility = View.GONE
                referenceButton.setOnClickListener(null)
            } else {
                val label = if (match.verseNumber != null) {
                    "${match.bookName} ${match.chapter}:${match.verseNumber}"
                } else {
                    "${match.bookName} ${match.chapter}"
                }
                referenceButton.text = ui("Đi tới $label  →", "Go to $label  →")
                referenceButton.visibility = View.VISIBLE
                referenceButton.setOnClickListener {
                    closed = true
                    searchToken.incrementAndGet()
                    dialog?.dismiss()
                    onJump(match.bookCode, match.chapter, match.verseNumber)
                }
            }
        }

        fun runSearch() {
            val query = input.text.toString().trim()
            updateReferenceShortcut(query)
            if (query.length < 2) {
                resultsContainer.removeAllViews()
                statusView.text = ui("Hãy gõ ít nhất 2 ký tự để tìm.", "Type at least 2 characters to search.")
                return
            }
            val token = searchToken.incrementAndGet()
            resultsContainer.removeAllViews()
            statusView.text = ui("Đang tìm kiếm...", "Searching...")
            backgroundExecutor.execute {
                val results = repository.searchVerses(
                    versionCode = versionCode,
                    rawQuery = query,
                    maxResults = MAX_RESULTS,
                    isCancelled = { closed || searchToken.get() != token }
                )
                handler.post {
                    if (closed || searchToken.get() != token || activity.isFinishing || activity.isDestroyed) return@post
                    resultsContainer.removeAllViews()
                    if (results.isEmpty()) {
                        statusView.text = ui("Không tìm thấy câu nào khớp với \"$query\".", "No verses matched \"$query\".")
                        return@post
                    }
                    statusView.text = if (results.size >= MAX_RESULTS) {
                        ui("Hiển thị $MAX_RESULTS kết quả đầu tiên:", "Showing first $MAX_RESULTS matches:")
                    } else {
                        ui("Tìm thấy ${results.size} câu:", "Found ${results.size} verses:")
                    }
                    results.forEach { result ->
                        resultsContainer.addView(resultRow(result) {
                            closed = true
                            searchToken.incrementAndGet()
                            dialog?.dismiss()
                            onJump(result.bookCode, result.chapter, result.verseNumber)
                        }, matchWrap().apply { bottomMargin = dp(8) })
                    }
                }
            }
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                updateReferenceShortcut(s?.toString().orEmpty())
            }
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch()
                true
            } else {
                false
            }
        }
        searchButton.setOnClickListener { runSearch() }

        dialog = AlertDialog.Builder(activity)
            .setTitle(ui("Tìm kiếm Kinh Thánh", "Search Bible"))
            .setView(root)
            .setNegativeButton(ui("Đóng", "Close"), null)
            .setOnDismissListener {
                closed = true
                searchToken.incrementAndGet()
            }
            .create()
        dialog.show()
    }

    private fun resultRow(result: VerseSearchResult, onClick: () -> Unit): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            tag = "searchResult:${result.bookCode}:${result.chapter}:${result.verseNumber}"
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minimumHeight = dp(54)
            background = rounded(palette.background, palette.border, 10)
            setOnClickListener { onClick() }
            addView(TextView(activity).apply {
                text = "${result.bookName} ${result.chapter}:${result.verseNumber}"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette.emphasis)
            }, matchWrap())
            addView(TextView(activity).apply {
                text = result.text
                textSize = 15f
                setTextColor(palette.text)
                setPadding(0, dp(4), 0, 0)
            }, matchWrap())
        }

    private fun rounded(fill: Int, stroke: Int?, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun ui(vi: String, en: String) = UiLanguage.text(activity, vi, en)
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    companion object {
        private const val MAX_RESULTS = 80
    }
}
