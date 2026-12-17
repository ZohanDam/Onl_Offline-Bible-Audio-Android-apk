package com.zohan.nghekinhthanh1925

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.Locale
import kotlin.math.max

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val backgroundExecutor = Executors.newSingleThreadExecutor()
    private val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    private lateinit var repository: BibleRepository
    private lateinit var downloads: AudioDownloadStore
    private lateinit var playback: PlaybackSession
    private val loops by lazy { PlaybackLoopStore(applicationContext) }
    private val readerData by lazy { ReaderDataStore(applicationContext) }
    private val allBookNames by lazy { repository.allBookNames() }
    private lateinit var appUpdates: AppUpdateController
    private lateinit var preferences: android.content.SharedPreferences
    private lateinit var books: List<BibleBook>
    private lateinit var chapters: List<BibleChapter>
    private lateinit var currentChapter: BibleChapter
    private lateinit var textVersions: List<BibleTextVersion>
    private var selectedTextVersion = "VIE1925"
    private var secondaryTextVersion: String? = null

    private var fontSize = 20f
    private var playerBookView: TextView? = null
    private var playerChapterView: TextView? = null
    private var playerOfflineView: TextView? = null
    private var playerPositionView: TextView? = null
    private var playerDurationView: TextView? = null
    private var playerSpeedView: TextView? = null
    private var playerTimerView: TextView? = null
    private var playerTimerButton: View? = null
    private var timerDialogRefresh: Runnable? = null
    private var resumed = false
    private var playerPlayButton: ImageButton? = null
    private var playerPreviousView: ImageButton? = null
    private var playerNextView: ImageButton? = null
    private var playerProgressView: SeekBar? = null
    private var playerBarView: View? = null
    private var compactNavigationView: View? = null
    private var compactPreviousView: ImageButton? = null
    private var compactNextView: ImageButton? = null
    private var playerPanelVisible = true
    private var isSeeking = false
    private var themeMode = ReaderThemeMode.LIGHT
    private val darkMode get() = themeMode.isDark
    private val palette get() = ReaderPalette.forTheme(themeMode)
    private var keepReaderScreenOn = false
    private var pendingScrollVerse: String? = null
    private var readerScrollView: ScrollView? = null
    private var settingsPopup: PopupWindow? = null
    private var settingsPopupContent: LinearLayout? = null
    private val selectedVerseNumbers = LinkedHashSet<String>()
    private var currentChapterEntries: List<ParallelVerse> = emptyList()
    private val verseViews = HashMap<String, TextView>()
    private var verseSelectionBarView: LinearLayout? = null
    private var verseSelectionSummaryView: TextView? = null
    private val verseHighlightSwatches = HashMap<VerseHighlight, View>()
    private var readingSegmentStartMs = 0L
    private var lastInteractionMs = 0L
    private var activeReadingBookCode: String? = null
    private var wasAudioPlayingInReader = false

    private val colorBackground get() = palette.background
    private val colorSurface get() = palette.surface
    private val colorText get() = palette.text
    private val colorMuted get() = palette.muted
    private val colorBorder get() = palette.border
    private val colorSelection get() = palette.selection
    private val colorAccent get() = palette.accent
    private val colorEmphasis get() = palette.emphasis

    override fun onCreate(savedInstanceState: Bundle?) {
        preferences = getSharedPreferences(STATE_PREFERENCES, Context.MODE_PRIVATE)
        applyReaderTheme()
        super.onCreate(savedInstanceState)
        appUpdates = AppUpdateController(this)
        repository = BibleRepository(applicationContext)
        downloads = AudioDownloadStore(applicationContext)
        playback = PlaybackSession.shared(applicationContext)
        val initialSnapshot = playback.snapshot
        textVersions = repository.textVersions()
        selectedTextVersion = preferences.getString(KEY_TEXT_VERSION, "VIE1925")
            ?.takeIf { code -> textVersions.any { it.code == code } } ?: "VIE1925"
        if ((initialSnapshot.isPlaying || initialSnapshot.playWhenReady) &&
            !audioMatchesText(selectedTextVersion, initialSnapshot.audioVersion)) {
            selectedTextVersion = textVersionForAudio(initialSnapshot.audioVersion)
        }
        secondaryTextVersion = preferences.getString(KEY_SECONDARY_TEXT_VERSION, null)
            ?.takeIf { code -> code != selectedTextVersion && textVersions.any { it.code == code } }
        keepReaderScreenOn = preferences.getBoolean(KEY_KEEP_SCREEN_ON, false)
        applyKeepScreenOn()
        books = repository.books(selectedTextVersion)
        if (!preferences.contains("uiLanguage")) UiLanguage.set(this, selectedTextVersion == "NIV")
        val initialAudio = if ((initialSnapshot.isPlaying || initialSnapshot.playWhenReady) &&
            audioMatchesText(selectedTextVersion, initialSnapshot.audioVersion)) initialSnapshot.audioVersion
            else preferredAudioVersion()
        chapters = repository.chapters(initialAudio)
        fontSize = preferences.getFloat(KEY_FONT_SIZE, 20f)
        playerPanelVisible = preferences.getBoolean(KEY_PLAYER_PANEL_VISIBLE, true)
        val initialOrder = initialSnapshot.currentOrder.takeIf { it > 0 } ?: preferences.getInt(KEY_READER_ORDER, 1)
        currentChapter = chapters.firstOrNull { it.globalOrder == initialOrder } ?: chapters.first()
        readerData.recordVisit(currentChapter.globalOrder, currentChapter.bookCode, currentChapter.chapter)
        if (!initialSnapshot.isPlaying && !initialSnapshot.playWhenReady &&
            (initialSnapshot.audioVersion != currentChapter.audioVersion ||
                initialSnapshot.currentOrder != currentChapter.globalOrder)) {
            playback.selectChapter(
                order = currentChapter.globalOrder,
                audioVersion = currentChapter.audioVersion,
                autoPlay = false,
                startFromBeginning = false
            )
        }
        requestNotificationPermission()
        downloads.resumeIfNeeded()
        renderReader()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        playback.setScreenVisible(true)
        startReadingSegment()
        appUpdates.onResume()
        playback.checkSleepExpiry()
        playback.addListener(playbackListener)
        applyPlaybackSnapshot(playback.snapshot)
        timerDialogRefresh?.let {
            handler.removeCallbacks(it)
            handler.post(it)
        }
    }

    override fun onPause() {
        flushReadingSegment()
        resumed = false
        playback.setScreenVisible(false)
        playback.removeListener(playbackListener)
        handler.removeCallbacks(playbackDisplayTick)
        handler.removeCallbacks(sleepDisplayTick)
        timerDialogRefresh?.let { handler.removeCallbacks(it) }
        super.onPause()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (resumed && readingSegmentStartMs > 0L) {
            val now = SystemClock.elapsedRealtime()
            if (!playback.snapshot.isPlaying && now - lastInteractionMs > SILENT_IDLE_CAP_MS) {
                flushReadingSegment(now, audioPlaying = false)
                startReadingSegment(now)
            } else {
                lastInteractionMs = now
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (selectedVerseNumbers.isNotEmpty()) {
            clearVerseSelection()
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        if (::playback.isInitialized) playback.removeListener(playbackListener)
        settingsPopup?.dismiss()
        if (::appUpdates.isInitialized) appUpdates.close()
        handler.removeCallbacksAndMessages(null)
        backgroundExecutor.shutdownNow()
        repository.close()
        super.onDestroy()
    }

    private fun renderReader() {
        selectedVerseNumbers.clear()
        verseViews.clear()
        verseHighlightSwatches.clear()
        preferences.edit().putInt(KEY_READER_ORDER, currentChapter.globalOrder).apply()
        val root = vertical().apply {
            setBackgroundColor(colorBackground)
            setOnApplyWindowInsetsListener { view, insets ->
                val topInset: Int
                val bottomInset: Int
                if (Build.VERSION.SDK_INT >= 30) {
                    val systemInsets = insets.getInsets(
                        WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                    )
                    topInset = systemInsets.top
                    bottomInset = systemInsets.bottom
                } else {
                    @Suppress("DEPRECATION")
                    topInset = insets.systemWindowInsetTop
                    @Suppress("DEPRECATION")
                    bottomInset = insets.systemWindowInsetBottom
                }
                view.setPadding(0, topInset, 0, bottomInset)
                insets
            }
        }
        val toolbar = readerToolbar()
        root.addView(toolbar, matchWrap())
        root.addView(readerContent(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        verseSelectionBarView = verseSelectionBar()
        root.addView(verseSelectionBarView, matchWrap())
        playerBarView = playerBar()
        root.addView(playerBarView, matchWrap())
        compactNavigationView = compactChapterNavigation()
        root.addView(compactNavigationView, matchWrap())
        syncBottomBars()
        setContentView(root)
        // The system-bar controller requires the decor view created by setContentView.
        updateSystemBars()
        root.requestApplyInsets()
        updatePlayerBar()
    }

    private fun readerToolbar(): View {
        return horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
            setBackgroundColor(colorSurface)
            elevation = dp(2).toFloat()
            addView(selectorChip("Sách") { showBookPicker() }.also {
                it.contentDescription = uiText("Chọn sách", "Choose book")
                playerBookView = it
            }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
            addView(selectorChip("1") {
                books.firstOrNull { it.code == currentChapter.bookCode }?.let(::showChapterPicker)
            }.also {
                it.contentDescription = uiText("Chọn chương", "Choose chapter")
                playerChapterView = it
            }, LinearLayout.LayoutParams(dp(54), dp(44)).apply { marginEnd = dp(4) })
            addView(downloadStatusButton(), LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginEnd = dp(2)
            })
            addView(plainIconButton(R.drawable.ic_settings, uiText("Cài đặt", "Settings")) {
                showToolbarMenu(it)
            }, LinearLayout.LayoutParams(dp(46), dp(46)))
        }
    }

    private fun readerContent(): View {
        val content = vertical().apply {
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        content.addView(TextView(this).apply {
            text = readerBookName(currentChapter.bookCode)
            textSize = 25f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4))
        })
        content.addView(TextView(this).apply {
            text = getString(
                if (selectedTextVersion == "NIV" || UiLanguage.isEnglish(this@MainActivity)) R.string.chapter_heading_en else R.string.chapter_heading_vi,
                currentChapter.chapter
            )
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorMuted)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        })
        content.addView(horizontal().apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(18))
            addView(TextView(this@MainActivity).apply {
                text = if (secondaryTextVersion != null) {
                    "$selectedTextVersion + $secondaryTextVersion  ▾"
                } else {
                    "$selectedTextVersion  ▾"
                }
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorMuted)
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                contentDescription = uiText("Chọn bản dịch", "Bible version")
                setOnClickListener { showTextVersionDialog() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        })
        val verses = repository.verses(
            currentChapter.bookCode, currentChapter.chapter, selectedTextVersion
        )
        val secondaryCode = secondaryTextVersion
        val secondaryVerses = if (secondaryCode != null) {
            repository.verses(currentChapter.bookCode, currentChapter.chapter, secondaryCode)
        } else {
            emptyList()
        }
        val paired = BibleSearch.alignParallelVerses(verses, secondaryVerses)
        currentChapterEntries = paired
        val chapterMarks = readerData.marksForChapter(currentChapter.bookCode, currentChapter.chapter)
        val requestedVerse = pendingScrollVerse
        pendingScrollVerse = null
        var scrollTargetView: View? = null

        paired.forEach { entry ->
            val verse = entry.primary
            val mark = chapterMarks[verse.number]
            val verseView = TextView(this).apply {
                tag = "verse:${verse.number}"
                text = buildSingleVerseText(verse, entry.secondaryText, mark?.bookmarked == true)
                textSize = fontSize
                setTextColor(colorText)
                setLineSpacing(dp(6).toFloat(), 1.12f)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                styleVerseView(this, verse.number, mark?.highlight ?: VerseHighlight.NONE)
                setOnClickListener { toggleVerseSelection(verse.number) }
            }
            verseViews[verse.number] = verseView
            if (requestedVerse != null && scrollTargetView == null &&
                BibleSearch.matchesVerseNumber(verse.number, requestedVerse)
            ) {
                scrollTargetView = verseView
            }
            content.addView(verseView, matchWrap().apply { bottomMargin = dp(8) })
        }

        return ScrollView(this).apply {
            isFillViewport = true
            addView(content)
            readerScrollView = this
            val target = scrollTargetView
            if (target != null) {
                post { scrollTo(0, (target.top - dp(12)).coerceAtLeast(0)) }
            }
        }
    }

    private fun buildSingleVerseText(
        verse: BibleVerse,
        secondaryText: String?,
        bookmarked: Boolean
    ): SpannableStringBuilder {
        val builder = SpannableStringBuilder()
        val start = builder.length
        if (bookmarked) builder.append("★ ")
        builder.append(verse.number)
        val end = builder.length
        builder.setSpan(
            RelativeSizeSpan(0.7f),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        builder.setSpan(
            StyleSpan(Typeface.BOLD),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        builder.setSpan(
            ForegroundColorSpan(colorEmphasis),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        builder.append("  ")
        builder.append(verse.text)
        if (!secondaryText.isNullOrBlank()) {
            builder.append("\n")
            val secStart = builder.length
            builder.append(secondaryText)
            val secEnd = builder.length
            builder.setSpan(
                RelativeSizeSpan(0.86f),
                secStart,
                secEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            builder.setSpan(
                ForegroundColorSpan(colorMuted),
                secStart,
                secEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return builder
    }

    private fun verseSelectionBar(): LinearLayout {
        val bar = vertical().apply {
            tag = "verseSelectionBar"
            setBackgroundColor(colorSurface)
            elevation = dp(8).toFloat()
        }
        bar.addView(View(this).apply { setBackgroundColor(colorBorder) }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ))
        val inner = vertical().apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val topRow = horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        verseSelectionSummaryView = TextView(this).apply {
            tag = "verseSelectionSummary"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorEmphasis)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        topRow.addView(verseSelectionSummaryView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        })
        fun compactAction(label: String, buttonTag: String, action: () -> Unit): Button = Button(this).apply {
            text = label
            tag = buttonTag
            isAllCaps = false
            textSize = 13f
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = dp(40)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = rounded(colorBackground, colorBorder, 8)
            setOnClickListener { action() }
        }
        topRow.addView(compactAction(uiText("Sao chép", "Copy"), "verseCopy") { copySelectedVerses() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })
        topRow.addView(compactAction(uiText("Chia sẻ", "Share"), "verseShare") { shareSelectedVerses() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })
        topRow.addView(Button(this).apply {
            text = "✕"
            tag = "verseClearSelection"
            contentDescription = uiText("Bỏ chọn", "Clear selection")
            isAllCaps = false
            textSize = 15f
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = dp(40)
            setPadding(0, 0, 0, 0)
            setTextColor(colorMuted)
            background = rounded(colorBackground, colorBorder, 8)
            setOnClickListener { clearVerseSelection() }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        inner.addView(topRow, matchWrap())

        val colorRow = horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        val colorChoices = listOf(
            VerseHighlight.NONE to uiText("Bỏ màu", "Clear highlight"),
            VerseHighlight.YELLOW to uiText("Tô màu vàng", "Yellow highlight"),
            VerseHighlight.GREEN to uiText("Tô màu xanh lá", "Green highlight"),
            VerseHighlight.BLUE to uiText("Tô màu xanh", "Blue highlight")
        )
        colorChoices.forEach { (highlight, description) ->
            val container = FrameLayout(this).apply {
                tag = "verseHighlight:${highlight.name}"
                contentDescription = description
                isClickable = true
                isFocusable = true
                setOnClickListener { applyHighlightToSelection(highlight) }
            }
            if (highlight == VerseHighlight.NONE) {
                container.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_highlight_clear)
                    imageTintList = android.content.res.ColorStateList.valueOf(colorMuted)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
            } else {
                container.addView(TextView(this).apply {
                    textSize = 16f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.rgb(31, 31, 31))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
            }
            verseHighlightSwatches[highlight] = container
            colorRow.addView(container, LinearLayout.LayoutParams(0, dp(46), 1f))
        }
        inner.addView(colorRow, matchWrap().apply { topMargin = dp(8) })
        bar.addView(inner, matchWrap())
        return bar
    }

    private fun styleVerseView(view: TextView, verseNumber: String, highlight: VerseHighlight) {
        val selected = verseNumber in selectedVerseNumbers
        view.isSelected = selected
        val fill = when {
            highlight != VerseHighlight.NONE -> palette.highlightColor(highlight)
            selected -> colorSelection
            else -> Color.TRANSPARENT
        }
        view.background = when {
            selected -> GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(fill)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(2), colorAccent)
            }
            highlight != VerseHighlight.NONE -> rounded(fill, null, 8)
            else -> null
        }
    }

    private fun toggleVerseSelection(verseNumber: String) {
        if (!selectedVerseNumbers.add(verseNumber)) {
            selectedVerseNumbers.remove(verseNumber)
        }
        val highlight = readerData.markFor(currentChapter.bookCode, currentChapter.chapter, verseNumber)?.highlight
            ?: VerseHighlight.NONE
        verseViews[verseNumber]?.let { styleVerseView(it, verseNumber, highlight) }
        updateVerseSelectionBar()
    }

    private fun clearVerseSelection() {
        if (selectedVerseNumbers.isEmpty()) return
        val previous = selectedVerseNumbers.toList()
        selectedVerseNumbers.clear()
        val chapterMarks = readerData.marksForChapter(currentChapter.bookCode, currentChapter.chapter)
        previous.forEach { num ->
            verseViews[num]?.let { styleVerseView(it, num, chapterMarks[num]?.highlight ?: VerseHighlight.NONE) }
        }
        updateVerseSelectionBar()
    }

    private fun selectedEntriesInOrder(): List<ParallelVerse> =
        currentChapterEntries.filter { it.primary.number in selectedVerseNumbers }

    private fun syncBottomBars() {
        val selecting = selectedVerseNumbers.isNotEmpty()
        verseSelectionBarView?.visibility = if (selecting) View.VISIBLE else View.GONE
        playerBarView?.visibility = if (!selecting && playerPanelVisible) View.VISIBLE else View.GONE
        compactNavigationView?.visibility = if (!selecting && !playerPanelVisible) View.VISIBLE else View.GONE
    }

    private fun updateVerseSelectionBar() {
        if (selectedVerseNumbers.isEmpty()) {
            syncBottomBars()
            return
        }
        val selected = selectedEntriesInOrder()
        if (selected.isEmpty()) {
            selectedVerseNumbers.clear()
            syncBottomBars()
            return
        }
        val range = BibleSearch.formatVerseRange(selected.map { it.primary.number })
        verseSelectionSummaryView?.text = "${readerBookName(currentChapter.bookCode)} ${currentChapter.chapter}:$range"
        val chapterMarks = readerData.marksForChapter(currentChapter.bookCode, currentChapter.chapter)
        val commonHighlight = selected
            .map { chapterMarks[it.primary.number]?.highlight ?: VerseHighlight.NONE }
            .distinct()
            .singleOrNull()
        verseHighlightSwatches.forEach { (highlight, container) ->
            val active = highlight != VerseHighlight.NONE && commonHighlight == highlight
            container.isSelected = active
            if (highlight != VerseHighlight.NONE) {
                val dot = (container as ViewGroup).getChildAt(0) as TextView
                dot.text = if (active) "✓" else ""
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.swatchColor(highlight))
                    if (active) setStroke(dp(2), colorText) else setStroke(dp(1), colorBorder)
                }
            }
        }
        syncBottomBars()
    }

    private fun applyHighlightToSelection(highlight: VerseHighlight) {
        val selected = selectedEntriesInOrder()
        if (selected.isEmpty()) return
        readerData.setHighlights(
            bookCode = currentChapter.bookCode,
            chapter = currentChapter.chapter,
            globalOrder = currentChapter.globalOrder,
            verses = selected.map { it.primary.number to it.primary.text },
            highlight = highlight
        )
        selectedVerseNumbers.clear()
        selected.forEach { entry ->
            verseViews[entry.primary.number]?.let { styleVerseView(it, entry.primary.number, highlight) }
        }
        updateVerseSelectionBar()
    }

    private fun copySelectedVerses() {
        val selected = selectedEntriesInOrder()
        if (selected.isEmpty()) return
        val bookName = readerBookName(currentChapter.bookCode)
        val range = BibleSearch.formatVerseRange(selected.map { it.primary.number })
        val reference = "$bookName ${currentChapter.chapter}:$range"
        val quote = BibleSearch.formatSelectionQuote(
            bookName = bookName,
            chapter = currentChapter.chapter,
            versionCode = selectedTextVersion,
            secondaryVersionCode = secondaryTextVersion,
            entries = selected
        )
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(reference, quote))
        toast(uiText("Đã sao chép $reference", "Copied $reference"))
        clearVerseSelection()
    }

    private fun shareSelectedVerses() {
        val selected = selectedEntriesInOrder()
        if (selected.isEmpty()) return
        val bookName = readerBookName(currentChapter.bookCode)
        val range = BibleSearch.formatVerseRange(selected.map { it.primary.number })
        val reference = "$bookName ${currentChapter.chapter}:$range"
        val quote = BibleSearch.formatSelectionQuote(
            bookName = bookName,
            chapter = currentChapter.chapter,
            versionCode = selectedTextVersion,
            secondaryVersionCode = secondaryTextVersion,
            entries = selected
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, reference)
            putExtra(Intent.EXTRA_TEXT, quote)
        }
        startActivity(Intent.createChooser(shareIntent, uiText("Chia sẻ câu Kinh Thánh", "Share Bible verse")))
        clearVerseSelection()
    }

    private fun startReadingSegment(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        readingSegmentStartMs = nowElapsedMs
        lastInteractionMs = nowElapsedMs
        activeReadingBookCode = currentChapter.bookCode
        wasAudioPlayingInReader = playback.snapshot.isPlaying
    }

    private fun effectiveReadingEndMs(startMs: Long, nowElapsedMs: Long, audioPlaying: Boolean): Long {
        val cappedEnd = if (audioPlaying) nowElapsedMs else minOf(nowElapsedMs, lastInteractionMs + SILENT_IDLE_CAP_MS)
        return cappedEnd.coerceAtLeast(startMs)
    }

    private fun flushReadingSegment(
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        audioPlaying: Boolean = playback.snapshot.isPlaying
    ) {
        val start = readingSegmentStartMs
        val book = activeReadingBookCode
        readingSegmentStartMs = 0L
        activeReadingBookCode = null
        if (start <= 0L || book.isNullOrBlank()) return
        val end = effectiveReadingEndMs(start, nowElapsedMs, audioPlaying)
        val elapsedSec = ((end - start) / 1_000L).coerceIn(0L, MAX_READ_CHUNK_SECONDS)
        if (elapsedSec >= MIN_READ_SEGMENT_SECONDS) {
            readerData.recordReadingSeconds(book, elapsedSec)
        }
    }

    private fun checkpointReadingSegment(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        if (!resumed || readingSegmentStartMs <= 0L) return
        val start = readingSegmentStartMs
        val book = activeReadingBookCode ?: currentChapter.bookCode
        val end = effectiveReadingEndMs(start, nowElapsedMs, playback.snapshot.isPlaying)
        val elapsedSec = ((end - start) / 1_000L).coerceIn(0L, MAX_READ_CHUNK_SECONDS)
        if (elapsedSec >= MIN_READ_SEGMENT_SECONDS) {
            readerData.recordReadingSeconds(book, elapsedSec)
            readingSegmentStartMs = nowElapsedMs
            lastInteractionMs = nowElapsedMs
            activeReadingBookCode = currentChapter.bookCode
        }
    }

    private fun playerBar(): View {
        val container = vertical().apply {
            setBackgroundColor(colorSurface)
            elevation = dp(10).toFloat()
        }
        container.addView(View(this).apply { setBackgroundColor(colorBorder) }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ))
        val header = FrameLayout(this)
        header.addView(TextView(this).apply {
            textSize = 11f
            setTextColor(colorMuted)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            includeFontPadding = false
            setPadding(dp(12), 0, 0, 0)
            playerOfflineView = this
        }, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.START or Gravity.CENTER_VERTICAL
        ))
        header.addView(plainIconButton(R.drawable.ic_collapse, uiText(
            "Thu gọn bảng điều khiển", "Collapse audio controls"
        )) { togglePlayerPanel() }, FrameLayout.LayoutParams(dp(96), dp(32), Gravity.CENTER))
        container.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)))
        if (selectedTextVersion == "NIV") {
            container.addView(audioRecordingButton(), matchWrap())
        }
        val timeline = horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(2), dp(10), 0)
        }
        playerPositionView = timelineLabel(Gravity.START)
        playerDurationView = timelineLabel(Gravity.END)
        timeline.addView(playerPositionView, LinearLayout.LayoutParams(dp(46), dp(34)))
        val snapshot = playback.snapshot
        playerProgressView = SeekBar(this).apply {
            max = max(snapshot.durationMs, 1)
            progress = snapshot.displayPositionMs().coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(colorAccent)
            thumbTintList = android.content.res.ColorStateList.valueOf(colorAccent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(colorBorder)
            setPadding(dp(14), 0, dp(14), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) = Unit

                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    isSeeking = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val position = seekBar?.progress ?: 0
                    playback.seekTo(position)
                    isSeeking = false
                }
            })
        }
        timeline.addView(playerProgressView, LinearLayout.LayoutParams(0, dp(34), 1f))
        timeline.addView(playerDurationView, LinearLayout.LayoutParams(dp(46), dp(34)))
        container.addView(timeline)

        val transport = horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        playerSpeedView = transportOptionButton(formatSpeed(snapshot.speed), uiText("Tốc độ", "Playback speed")) {
            showSpeedDialog()
        }
        transport.addView(playerSpeedView, LinearLayout.LayoutParams(dp(58), dp(54)))
        playerPreviousView = chapterButton(previous = true) {
            navigateChapter(-1)
        }
        transport.addView(playerPreviousView, LinearLayout.LayoutParams(0, dp(54), 1f))
        playerPlayButton = mediaButton(
            if (snapshot.isPlaying || snapshot.playWhenReady) {
                android.R.drawable.ic_media_pause
            } else {
                android.R.drawable.ic_media_play
            },
            uiText("Phát hoặc tạm dừng", "Play or pause"),
            primary = true,
            large = true
        ) { togglePlayback() }
        transport.addView(playerPlayButton)
        playerNextView = chapterButton(previous = false) {
            navigateChapter(1)
        }
        transport.addView(playerNextView, LinearLayout.LayoutParams(0, dp(54), 1f))
        playerTimerButton = vertical().apply {
            gravity = Gravity.CENTER
            background = rounded(colorBackground, colorBorder, 16)
            setOnClickListener { showSleepTimerDialog() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_timer)
                imageTintList = android.content.res.ColorStateList.valueOf(colorText)
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            playerTimerView = TextView(this@MainActivity).apply {
                textSize = 12f
                setTextColor(colorText)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            addView(playerTimerView, matchWrap())
        }
        transport.addView(playerTimerButton, LinearLayout.LayoutParams(dp(72), dp(54)))
        container.addView(transport)
        return container
    }

    private fun compactChapterNavigation(): View = vertical().apply {
        setBackgroundColor(colorSurface)
        elevation = dp(6).toFloat()
        addView(View(this@MainActivity).apply { setBackgroundColor(colorBorder) }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ))
        addView(horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            compactPreviousView = chapterButton(previous = true) { navigateChapter(-1) }
            compactNextView = chapterButton(previous = false) { navigateChapter(1) }
            addView(compactPreviousView, LinearLayout.LayoutParams(0, dp(52), 1f))
            addView(plainIconButton(R.drawable.ic_expand, uiText(
                "Mở rộng bảng điều khiển", "Expand audio controls"
            )) { togglePlayerPanel() }, LinearLayout.LayoutParams(dp(72), dp(52)))
            addView(compactNextView, LinearLayout.LayoutParams(0, dp(52), 1f))
        }, matchWrap())
    }

    private fun togglePlayback() {
        playback.togglePlayPause()
    }

    private fun navigateChapter(offset: Int) {
        playback.playRelative(offset)
        applyPlaybackSnapshot(playback.snapshot)
    }

    private fun selectChapter(chapter: BibleChapter, restart: Boolean = false) {
        if (!restart && chapter.globalOrder == currentChapter.globalOrder &&
            chapter.audioVersion == currentChapter.audioVersion) {
            return
        }
        val continuePlaying = playback.snapshot.playWhenReady || playback.snapshot.isPlaying
        playback.selectChapter(
            order = chapter.globalOrder,
            audioVersion = chapter.audioVersion,
            autoPlay = continuePlaying,
            startFromBeginning = true
        )
        applyPlaybackSnapshot(playback.snapshot)
    }

    private fun jumpToVerse(bookCode: String, chapterNumber: Int, verseNumber: String?) {
        val target = chapters.firstOrNull { it.bookCode == bookCode && it.chapter == chapterNumber } ?: return
        pendingScrollVerse = verseNumber
        if (target.globalOrder == currentChapter.globalOrder && target.audioVersion == currentChapter.audioVersion) {
            renderReader()
        } else {
            selectChapter(target)
        }
    }

    private fun showBookPicker() {
        var dialog: AlertDialog? = null
        val bookList = vertical().apply {
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val scroll = ScrollView(this).apply { addView(bookList) }

        bookList.addView(Button(this).apply {
            tag = "bookPickerSearch"
            text = uiText("Tìm câu Kinh Thánh...", "Search Bible verses...")
            isAllCaps = false
            textSize = 16f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minimumHeight = dp(48)
            setTextColor(colorMuted)
            background = rounded(colorBackground, colorBorder, 10)
            setOnClickListener {
                dialog?.dismiss()
                showSearchDialog()
            }
        }, matchWrap().apply { setMargins(dp(4), dp(4), dp(4), dp(8)) })

        val recents = readerData.recentChapters()
            .filter { it.globalOrder != currentChapter.globalOrder }
            .take(6)
        if (recents.isNotEmpty()) {
            bookList.addView(TextView(this).apply {
                text = uiText("Gần đây", "Recent")
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorMuted)
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }, matchWrap())
            val chipRow = horizontal().apply {
                setPadding(dp(4), 0, dp(4), dp(6))
            }
            recents.forEach { recent ->
                chipRow.addView(TextView(this).apply {
                    tag = "recentChapter:${recent.globalOrder}"
                    text = "${readerBookName(recent.bookCode)} ${recent.chapter}"
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(colorText)
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    minimumHeight = dp(42)
                    background = rounded(colorBackground, colorBorder, 18)
                    setOnClickListener {
                        val target = chapters.firstOrNull { it.globalOrder == recent.globalOrder } ?: return@setOnClickListener
                        dialog?.dismiss()
                        selectChapter(target)
                    }
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) })
            }
            bookList.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(chipRow)
            }, matchWrap())
        }

        var oldTestamentBanner: View? = null
        var newTestamentBanner: View? = null

        fun addSection(
            title: String,
            jumpLabel: String,
            jumpTag: String,
            onJump: () -> Unit,
            sectionBooks: List<BibleBook>
        ): View {
            val banner = horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(10), dp(8))
                background = rounded(colorAccent, null, 8)
                addView(TextView(this@MainActivity).apply {
                    text = title
                    textSize = 19f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(Button(this@MainActivity).apply {
                    tag = jumpTag
                    text = jumpLabel
                    isAllCaps = false
                    textSize = 13f
                    minWidth = 0
                    minimumWidth = 0
                    minHeight = 0
                    minimumHeight = dp(36)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(6).toFloat()
                        setColor(Color.argb(46, 255, 255, 255))
                    }
                    setOnClickListener { onJump() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)))
            }
            bookList.addView(banner, matchWrap().apply {
                setMargins(dp(4), dp(10), dp(4), dp(5))
            })

            sectionBooks.forEach { book ->
                val active = book.code == currentChapter.bookCode
                bookList.addView(pickerChoice(book.name, active) {
                    val chapter = chapters.firstOrNull { it.bookCode == book.code && it.chapter == 1 }
                        ?: return@pickerChoice
                    dialog?.dismiss()
                    selectChapter(chapter)
                }, matchWrap())
                bookList.addView(View(this).apply {
                    setBackgroundColor(colorBorder)
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(1)
                ))
            }
            return banner
        }

        oldTestamentBanner = addSection(
            title = uiText("Cựu Ước", "Old Testament"),
            jumpLabel = uiText("Tân Ước ↓", "New ↓"),
            jumpTag = "jumpNewTestament",
            onJump = { newTestamentBanner?.let { target -> scroll.post { scroll.smoothScrollTo(0, target.top) } } },
            sectionBooks = books.filter { it.testament == "old" }
        )
        newTestamentBanner = addSection(
            title = uiText("Tân Ước", "New Testament"),
            jumpLabel = uiText("Cựu Ước ↑", "Old ↑"),
            jumpTag = "jumpOldTestament",
            onJump = { oldTestamentBanner?.let { target -> scroll.post { scroll.smoothScrollTo(0, target.top) } } },
            sectionBooks = books.filter { it.testament != "old" }
        )

        dialog = AlertDialog.Builder(this)
            .setCustomTitle(TextView(this).apply {
                text = uiText("Chọn sách", "Choose book")
                textSize = 24f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorText)
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(20), dp(20), dp(12))
            })
            .setView(scroll)
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .create()
        dialog.show()
    }

    private fun showChapterPicker(book: BibleBook) {
        var dialog: AlertDialog? = null
        val grid = GridLayout(this).apply {
            columnCount = 5
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
        }

        repeat(book.chapterCount) { index ->
            val chapterNumber = index + 1
            val active = book.code == currentChapter.bookCode &&
                chapterNumber == currentChapter.chapter
            val button = Button(this).apply {
                text = chapterNumber.toString()
                textSize = 14f
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (active) Color.WHITE else colorText)
                background = if (active) {
                    rounded(colorAccent, null, 7)
                } else {
                    rounded(colorBackground, colorBorder, 7)
                }
                setOnClickListener {
                    val chapter = chapters.firstOrNull { it.bookCode == book.code && it.chapter == chapterNumber }
                        ?: return@setOnClickListener
                    dialog?.dismiss()
                    selectChapter(chapter)
                }
            }
            grid.addView(button, GridLayout.LayoutParams().apply {
                width = 0
                height = dp(48)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }

        val content = vertical().apply {
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(grid, matchWrap())
        }

        dialog = AlertDialog.Builder(this)
            .setTitle(book.name)
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton(uiText("Tải sách", "Download book")) { _, _ ->
                enqueueDownloads(
                    chapters.filter { it.bookCode == book.code },
                    book.name
                )
            }
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .show()
    }

    private fun showDownloadsDialog() {
        val content = vertical()
        val request = java.util.concurrent.atomic.AtomicInteger()
        var closed = false
        fun refreshContent() {
            val token = request.incrementAndGet()
            val selectedChapters = chapters
            val selectedChapter = currentChapter
            val isCurrent = { !closed && request.get() == token }
            content.removeAllViews()
            content.addView(downloadsContent(null, null, null, isCurrent) { refreshContent() }, matchWrap())
            backgroundExecutor.execute {
                if (request.get() != token) return@execute
                val summary = downloads.summary(selectedChapters)
                val bookSummary = downloads.summary(selectedChapters.filter { it.bookCode == selectedChapter.bookCode })
                val chapterDownloaded = downloads.availableFile(selectedChapter) != null
                handler.post {
                    if (!isCurrent() || isFinishing || isDestroyed) return@post
                    if (currentChapter.downloadKey != selectedChapter.downloadKey || chapters !== selectedChapters) {
                        refreshContent()
                        return@post
                    }
                    content.removeAllViews()
                    content.addView(downloadsContent(summary, bookSummary, chapterDownloaded, isCurrent) { refreshContent() }, matchWrap())
                }
            }
        }
        refreshContent()
        AlertDialog.Builder(this)
            .setView(content)
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .setOnDismissListener { closed = true; request.incrementAndGet() }
            .show()
    }

    private fun downloadsContent(
        summary: DownloadSummary?, currentBookSummary: DownloadSummary?, chapterDownloaded: Boolean?,
        isCurrent: () -> Boolean,
        recordingChanged: () -> Unit
    ): View {
        val chapters = this.chapters
        val currentChapter = this.currentChapter
        val currentBookChapters = chapters.filter { it.bookCode == currentChapter.bookCode }
        val content = vertical().apply {
            setPadding(dp(20), dp(10), dp(20), dp(8))
        }
        content.addView(dialogTitle(uiText("Tải audio ${currentChapter.audioVersion}", "Audio downloads: ${currentChapter.audioVersion}")))
        if (selectedTextVersion == "NIV") {
            ENGLISH_AUDIO_VERSIONS.forEach { version ->
                content.addView(pickerChoice(audioRecordingName(version), version == currentChapter.audioVersion) {
                    selectAudioRecording(version)
                    recordingChanged()
                }.apply { tag = "downloadAudio:$version" }, matchWrap())
            }
        }
        content.addView(statusCard(
            if (summary == null) uiText("Đang kiểm tra audio...", "Checking downloads...") else
                uiText("${summary.downloaded} / ${chapters.size} chương", "${summary.downloaded} / ${chapters.size} chapters"),
            if (summary == null) "" else
                uiText("${formatBytes(summary.downloadedBytes)} đã lưu", "${formatBytes(summary.downloadedBytes)} saved") +
                if (summary.running + summary.queued > 0) {
                    uiText("  •  ${summary.running + summary.queued} đang chờ/tải", "  •  ${summary.running + summary.queued} queued/downloading")
                } else {
                    ""
                }
        ))
        content.addView(Switch(this).apply {
            tag = "wifiOnlySwitch"
            text = uiText("Chỉ tải bằng Wi-Fi", "Download on Wi-Fi only")
            textSize = 15f
            setTextColor(colorText)
            minimumHeight = dp(48)
            setPadding(dp(4), dp(6), dp(4), dp(10))
            isChecked = downloads.isWifiOnly()
            setOnCheckedChangeListener { _, checked ->
                downloads.setWifiOnly(checked)
                if (!checked) downloads.resumeIfNeeded()
            }
        }, matchWrap())
        content.addView(primaryButton(
            if (chapterDownloaded == true) {
                uiText("Chương này đã tải", "Chapter downloaded")
            } else {
                uiText("Tải ${currentChapter.bookName} ${currentChapter.chapter}", "Download ${currentChapter.bookName} ${currentChapter.chapter}")
            }
        ) {
            enqueueDownloads(listOf(currentChapter), "${currentChapter.bookName} ${currentChapter.chapter}")
        })
        content.addView(outlinedButton(
            uiText("Tải sách ${currentChapter.bookName} ", "Download ${currentChapter.bookName} ") +
                "(${currentBookSummary?.downloaded ?: "..."}/${currentBookChapters.size})"
        ) {
            enqueueDownloads(currentBookChapters, currentChapter.bookName)
        })
        content.addView(outlinedButton(
            uiText("Tải toàn bộ Kinh Thánh (${summary?.downloaded ?: "..."}/${chapters.size})", "Download entire Bible (${summary?.downloaded ?: "..."}/${chapters.size})")
        ) {
            confirmFullDownload(chapters, isCurrent)
        })
        if (summary != null && summary.running + summary.queued > 0) {
            content.addView(outlinedButton(uiText("Dừng các mục đang tải", "Cancel pending downloads")) {
                runBackgroundAction(
                    action = { downloads.cancelPending(chapters) },
                    message = { uiText("Đã dừng $it mục tải.", "Cancelled $it downloads.") }
                )
            })
        }
        content.addView(sectionLabel(uiText("Quản lý bộ nhớ", "Storage")))
        content.addView(textButton(uiText("Xóa audio của sách hiện tại", "Delete this book's audio")) {
            confirmDelete(currentBookChapters, currentChapter.bookName)
        })
        content.addView(textButton(uiText("Xóa toàn bộ audio ${currentChapter.audioVersion} đã tải", "Delete all downloaded ${currentChapter.audioVersion} audio")) {
            confirmDelete(chapters, uiText("toàn bộ ${currentChapter.audioVersion}", "all ${currentChapter.audioVersion} audio"))
        })
        return ScrollView(this).apply { addView(content) }
    }

    private fun confirmFullDownload(chapters: List<BibleChapter>, isCurrent: () -> Boolean) {
        backgroundExecutor.execute {
            val missing = chapters.size - downloads.summary(chapters).downloaded
            handler.post {
                if (!isFinishing && !isDestroyed && isCurrent()) showFullDownloadConfirmation(chapters, missing)
            }
        }
    }

    private fun showFullDownloadConfirmation(chapters: List<BibleChapter>, missing: Int) {
        val audioVersion = chapters.first().audioVersion
        if (missing == 0) {
            toast(uiText("Toàn bộ audio đã được tải.", "All audio is already downloaded."))
            return
        }
        AlertDialog.Builder(this)
            .setTitle(uiText("Tải toàn bộ $audioVersion?", "Download all $audioVersion?"))
            .setMessage(
                uiText("Còn $missing chương. ", "$missing chapters remaining. ") + audioStorageNote(audioVersion) + " " +
                    uiText("Quá trình tải tiếp tục khi đóng ứng dụng.", "Downloads continue when the app is closed.")
            )
            .setPositiveButton(uiText("Bắt đầu tải", "Download")) { _, _ ->
                enqueueDownloads(chapters, uiText("toàn bộ Kinh Thánh", "the entire Bible"))
            }
            .setNegativeButton(uiText("Hủy", "Cancel"), null)
            .show()
    }

    private fun confirmDelete(items: List<BibleChapter>, label: String) {
        AlertDialog.Builder(this)
            .setTitle(uiText("Xóa audio?", "Delete audio?"))
            .setMessage(uiText("Các tệp của $label sẽ bị xóa khỏi thiết bị.", "Files for $label will be deleted from this device."))
            .setPositiveButton(uiText("Xóa", "Delete")) { _, _ ->
                runBackgroundAction(
                    action = { downloads.delete(items) },
                    message = { uiText("Đã xóa $it chương.", "Deleted $it chapters.") }
                )
            }
            .setNegativeButton(uiText("Hủy", "Cancel"), null)
            .show()
    }

    private fun enqueueDownloads(items: List<BibleChapter>, label: String) {
        runBackgroundAction(
            action = { downloads.enqueue(items) },
            message = {
                when {
                    it == 0 -> uiText("$label đã có sẵn hoặc đang tải.", "$label is already available or downloading.")
                    downloads.isWifiOnly() && downloads.isMeteredNetwork() ->
                        uiText("Đã lưu $it chương chờ tải khi có Wi-Fi.", "Queued $it chapters; downloads will start on Wi-Fi.")
                    else -> uiText("Đã thêm $it chương của $label vào hàng đợi.", "Queued $it chapters from $label.")
                }
            }
        )
    }

    private fun runBackgroundAction(action: () -> Int, message: (Int) -> String) {
        toast(uiText("Đang xử lý...", "Working..."))
        backgroundExecutor.execute {
            val result = action()
            handler.post {
                toast(message(result))
            }
        }
    }

    private fun showSpeedDialog() {
        val labels = speeds.map(::formatSpeed).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(uiText("Tốc độ phát", "Playback speed"))
            .setSingleChoiceItems(labels, speeds.indexOf(playback.snapshot.speed)) { dialog, index ->
                playback.setSpeed(speeds[index])
                dialog.dismiss()
            }
            .show()
    }

    private fun showSleepTimerDialog() {
        val values = listOf(15, 30, 60, 90, 120, 240, 480)
        val content = vertical().apply { setPadding(dp(18), dp(8), dp(18), dp(8)) }
        val status = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(colorMuted)
        }
        val countdown = TextView(this).apply {
            textSize = 28f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            tag = "sleepCountdown"
            setPadding(0, dp(6), 0, dp(16))
        }
        content.addView(status, matchWrap())
        content.addView(countdown, matchWrap())
        val grid = GridLayout(this).apply { columnCount = 3 }
        val buttons = values.associateWith { minutes ->
            Button(this).apply {
                text = when {
                    minutes < 120 -> uiText("$minutes phút", "$minutes min")
                    else -> uiText("${minutes / 60} giờ", "${minutes / 60} h")
                }
                isAllCaps = false
                textSize = 14f
                minWidth = 0
                minimumWidth = 0
                setOnClickListener { playback.setSleepMinutes(minutes) }
                grid.addView(this, GridLayout.LayoutParams().apply {
                    width = 0
                    height = dp(52)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
        }
        val endOfChapterButton = Button(this).apply {
            tag = "sleepEndOfChapter"
            text = uiText("Hết chương", "End of ch.")
            isAllCaps = false
            textSize = 13f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { playback.setSleepMinutes(PlaybackSession.SLEEP_END_OF_CHAPTER) }
            grid.addView(this, GridLayout.LayoutParams().apply {
                width = 0
                height = dp(52)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        val endOfBookButton = Button(this).apply {
            tag = "sleepEndOfBook"
            text = uiText("Hết sách", "End of book")
            isAllCaps = false
            textSize = 13f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { playback.setSleepMinutes(PlaybackSession.SLEEP_END_OF_BOOK) }
            grid.addView(this, GridLayout.LayoutParams().apply {
                width = 0
                height = dp(52)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        content.addView(grid, matchWrap())
        val dialog = AlertDialog.Builder(this)
            .setTitle(uiText("Hẹn giờ tắt", "Sleep timer"))
            .setView(content)
            .setNegativeButton(uiText("Tắt hẹn giờ", "Turn off")) { _, _ ->
                playback.setSleepMinutes(0)
            }
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .create()
        val refresh = object : Runnable {
            override fun run() {
                val sleep = playback.snapshot.sleep
                val active = sleep.isActive()
                val endOfChapter = sleep.endOfChapter
                val endOfBook = sleep.endOfBook
                val isBoundary = endOfChapter || endOfBook
                status.text = when {
                    isBoundary -> uiText("Sẽ dừng khi", "Will stop at")
                    active -> uiText("Còn lại", "Time remaining")
                    else -> uiText("Chọn thời gian", "Choose a duration")
                }
                countdown.text = if (active) sleep.countdown(this@MainActivity) else uiText("Hẹn giờ đã tắt", "Timer off")
                countdown.textSize = if (active && !isBoundary) 28f else 20f
                buttons.forEach { (minutes, button) ->
                    val selected = active && !isBoundary && sleep.minutes == minutes
                    button.isSelected = selected
                    button.setTextColor(colorText)
                    button.background = rounded(if (selected) colorSelection else colorBackground, colorBorder)
                }
                endOfChapterButton.isSelected = endOfChapter
                endOfChapterButton.setTextColor(colorText)
                endOfChapterButton.background = rounded(if (endOfChapter) colorSelection else colorBackground, colorBorder)
                endOfBookButton.isSelected = endOfBook
                endOfBookButton.setTextColor(colorText)
                endOfBookButton.background = rounded(if (endOfBook) colorSelection else colorBackground, colorBorder)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = active
                updatePlayerBar()
                if (active && !isBoundary) handler.postDelayed(this, sleep.nextDisplayDelayMs())
            }
        }
        timerDialogRefresh?.let { handler.removeCallbacks(it) }
        timerDialogRefresh = refresh
        dialog.setOnDismissListener {
            handler.removeCallbacks(refresh)
            if (timerDialogRefresh === refresh) timerDialogRefresh = null
        }
        dialog.show()
        refresh.run()
    }

    private fun showFontSizeDialog() {
        val sizes = floatArrayOf(16f, 18f, 20f, 22f, 24f, 27f, 30f)
        val labels = sizes.map { "${it.toInt()} pt" }.toTypedArray()
        val selected = sizes.indexOfFirst { it == fontSize }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(uiText("Cỡ chữ", "Font"))
            .setSingleChoiceItems(labels, selected) { _, index ->
                fontSize = sizes[index]
                preferences.edit().putFloat(KEY_FONT_SIZE, fontSize).apply()
                refreshReaderOptions()
            }
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .show()
    }

    private fun readerBookName(bookCode: String): String {
        return books.firstOrNull { it.code == bookCode }?.name ?: bookCode
    }

    private fun uiText(vietnamese: String, english: String): String =
        UiLanguage.text(this, vietnamese, english)

    private fun showTextVersionDialog() {
        var dialog: AlertDialog? = null
        val choices = vertical().apply {
            setPadding(dp(16), dp(8), dp(16), dp(4))
            textVersions.forEach { version ->
                addView(pickerChoice(version.code, version.code == selectedTextVersion) {
                    dialog?.dismiss()
                    selectTextVersion(version.code)
                }, matchWrap().apply { bottomMargin = dp(4) })
            }
            addView(View(this@MainActivity).apply {
                setBackgroundColor(colorBorder)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            })
            val secondaryLabel = secondaryTextVersion?.let {
                uiText("Đọc song ngữ: $it  ▾", "Bilingual: $it  ▾")
            } ?: uiText("Đọc song ngữ: Tắt  ▾", "Bilingual: Off  ▾")
            addView(outlinedButton(secondaryLabel) {
                dialog?.dismiss()
                showSecondaryTextVersionDialog()
            }.apply { tag = "bilingualChoiceButton" }, matchWrap())
        }
        dialog = AlertDialog.Builder(this)
            .setTitle(uiText("Chọn bản dịch", "Bible version"))
            .setView(choices)
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .create()
        dialog.show()
    }

    private fun showSecondaryTextVersionDialog() {
        val others = textVersions.map { it.code }.filter { it != selectedTextVersion }
        val options = listOf<String?>(null) + others
        val labels = options.map { code ->
            code ?: uiText("Tắt (chỉ đọc 1 bản)", "Off (single version)")
        }.toTypedArray()
        val checked = options.indexOf(secondaryTextVersion).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(uiText("Đọc song ngữ (bản phụ)", "Bilingual (second version)"))
            .setSingleChoiceItems(labels, checked) { dialog, index ->
                val chosen = options[index]
                secondaryTextVersion = chosen
                preferences.edit().putString(KEY_SECONDARY_TEXT_VERSION, chosen ?: "").apply()
                dialog.dismiss()
                refreshReaderOptions()
            }
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .show()
    }

    private fun selectTextVersion(code: String) {
        if (code == selectedTextVersion) return
        selectedTextVersion = code
        if (secondaryTextVersion == code) {
            secondaryTextVersion = null
            preferences.edit().remove(KEY_SECONDARY_TEXT_VERSION).apply()
        }
        books = repository.books(code)
        preferences.edit().putString(KEY_TEXT_VERSION, code).apply()
        val audioVersion = preferredAudioVersion()
        chapters = repository.chapters(audioVersion)
        if (audioVersion != currentChapter.audioVersion) {
            selectChapter(chapters.first { it.globalOrder == currentChapter.globalOrder })
        } else {
            renderReader()
        }
    }

    private fun preferredAudioVersion(): String = audioVersionForText(selectedTextVersion,
        preferences.getString(KEY_ENGLISH_AUDIO, "NIVUK") ?: "NIVUK")

    private fun selectAudioRecording(version: String) {
        if (version !in ENGLISH_AUDIO_VERSIONS || selectedTextVersion != "NIV") return
        preferences.edit().putString(KEY_ENGLISH_AUDIO, version).apply()
        if (currentChapter.audioVersion == version) return
        chapters = repository.chapters(version)
        selectChapter(chapters.first { it.globalOrder == currentChapter.globalOrder })
        refreshSettingsMenu()
    }

    private fun audioRecordingButton(): View = TextView(this).apply {
        text = getString(R.string.audio_recording_choice, audioRecordingName(currentChapter.audioVersion))
        textSize = 12f
        setTextColor(colorMuted)
        gravity = Gravity.CENTER
        minimumHeight = dp(36)
        contentDescription = uiText("Chọn bản thu audio", "Choose audio recording")
        setOnClickListener {
            AlertDialog.Builder(this@MainActivity)
                .setTitle(uiText("Bản thu audio", "Audio recording"))
                .setSingleChoiceItems(ENGLISH_AUDIO_VERSIONS.map(::audioRecordingName).toTypedArray(),
                    ENGLISH_AUDIO_VERSIONS.indexOf(currentChapter.audioVersion)) { dialog, index ->
                    selectAudioRecording(ENGLISH_AUDIO_VERSIONS[index])
                    dialog.dismiss()
                }
                .setPositiveButton(uiText("Đóng", "Close"), null)
                .show()
        }
    }

    private fun audioStorageNote(audioVersion: String = currentChapter.audioVersion): String = if (audioVersion == "VIE1925") {
        uiText("Tổng bộ audio cần khoảng 1,16 GB.", "Full audio download: about 1.16 GB.")
    } else {
        repository.audioSizeBytes(audioVersion)?.let {
            uiText("Tổng bộ audio cần khoảng ", "Full audio download: about ") + String.format(Locale.getDefault(), "%.2f GB.", it / 1_000_000_000.0)
        } ?: uiText("Dung lượng đã tải được hiển thị trong mục tải audio.", "Downloaded size is shown in audio downloads.")
    }

    private fun showAboutDialog() {
        checkpointReadingSegment()
        val summary = downloads.summary(chapters)
        val textVersion = textVersions.first { it.code == selectedTextVersion }
        val content = vertical().apply {
            setPadding(dp(22), dp(4), dp(22), dp(16))
        }
        fun section(title: String, body: String, small: Boolean = false) {
            content.addView(sectionLabel(title).apply {
                textSize = 15f
                setTextColor(colorText)
            }, matchWrap())
            content.addView(TextView(this).apply {
                text = body
                textSize = if (small) 12f else 14f
                setTextColor(if (small) colorMuted else colorText)
                setLineSpacing(dp(3).toFloat(), 1.1f)
                setTextIsSelectable(true)
            }, matchWrap())
        }
        section(uiText("Ứng dụng", "The app"), uiText(
            "Ứng dụng bởi Zohan, với mong muốn nghe Kinh Thánh offline.",
            "By Zohan, for listening to the Bible offline."
        ) + "\n" + packageManager.getPackageInfo(packageName, 0).let {
            uiText("Phiên bản", "Version") + " ${it.versionName} (${AppUpdateClient.versionCode(it)})"
        })
        section(uiText("Nội dung", "Bible content"), uiText(
            "66 sách • 1.189 chương\nBản văn: ${textVersion.code}\nAudio: ${currentChapter.audioVersion}",
            "66 books • 1,189 chapters\nText: ${textVersion.code}\nAudio: ${currentChapter.audioVersion}"
        ))
        val storage = audioStorageNote()
        section(uiText("Audio offline", "Offline audio"), uiText(
            "${summary.downloaded}/${chapters.size} chương đã tải.\n$storage\n" +
                "Audio có thể nghe được online hoặc tải về máy để nghe offline.",
            "${summary.downloaded}/${chapters.size} chapters downloaded.\n$storage\n" +
                "Stream audio online or download it in the app to listen offline."
        ))
        val sources = buildString {
            append("${textVersion.title}\n${textVersion.copyrightNotice}\n${textVersion.sourceUrl}")
            if (currentChapter.audioVersion == "NIV") {
                append("\n\nThe Listener’s Bible®: NIV Edition. Audio © 2011 Max McLean. All rights reserved worldwide.")
                append("\nhttps://www.bible.com/audio-bible/111/GEN.1.NIV")
            } else if (currentChapter.audioVersion == "NIVUK") {
                append("\n\nNIVUK (Anglicised), read by David Suchet. Audio © 2013 Biblica, Inc. All rights reserved worldwide.")
                append("\nhttps://www.biblegateway.com/audio/suchet/nivuk/Gen.1")
                append("\nAudio: NIVUK; displayed text: NIV (2011), not the Anglicised text edition.")
            }
        }
        section(uiText("Nguồn và bản quyền", "Sources and copyright"), sources, small = true)
        AlertDialog.Builder(this)
            .setTitle(uiText("Giới thiệu ứng dụng", "About this app"))
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton(uiText("Thời gian đọc", "Reading time")) { _, _ ->
                showReadingTimeDialog()
            }
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .show()
    }

    private fun showReadingTimeDialog() {
        checkpointReadingSegment()
        val totalSeconds = readerData.totalReadingSeconds()
        val todaySeconds = readerData.todayReadingSeconds()
        val perBook = readerData.allBookReadingSeconds()
            .entries
            .filter { it.value > 0L }
            .sortedByDescending { it.value }
        val content = vertical().apply {
            setPadding(dp(20), dp(10), dp(20), dp(12))
        }
        val todayText = ReaderDataStore.formatReadingDuration(this, todaySeconds)
        val totalText = ReaderDataStore.formatReadingDuration(this, totalSeconds)
        content.addView(statusCard(
            uiText("Tổng: $totalText", "Total: $totalText"),
            uiText("Hôm nay: $todayText", "Today: $todayText")
        ).apply { tag = "readingTimeSummary" }, matchWrap())
        if (perBook.isEmpty()) {
            content.addView(TextView(this).apply {
                text = uiText("Chưa có dữ liệu thời gian theo sách.", "No per-book reading time yet.")
                textSize = 14f
                setTextColor(colorMuted)
                setPadding(dp(4), dp(14), dp(4), dp(4))
            }, matchWrap())
        } else {
            content.addView(sectionLabel(uiText("Theo từng sách", "By book")), matchWrap())
            perBook.forEach { (bookCode, seconds) ->
                val row = horizontal().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    addView(TextView(this@MainActivity).apply {
                        text = readerBookName(bookCode)
                        textSize = 15f
                        setTextColor(colorText)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(TextView(this@MainActivity).apply {
                        tag = "bookReadingTime:$bookCode"
                        text = ReaderDataStore.formatReadingDuration(this@MainActivity, seconds)
                        textSize = 14f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(colorMuted)
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
                content.addView(row, matchWrap())
                content.addView(View(this).apply { setBackgroundColor(colorBorder) }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                ))
            }
        }
        AlertDialog.Builder(this)
            .setTitle(uiText("Thời gian đọc", "Reading time"))
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(uiText("Đóng", "Close"), null)
            .show()
    }

    private fun updatePlayerBar(snapshot: PlaybackSnapshot = playback.snapshot) {
        val displayedChapter = currentChapter
        val looping = loops.load(displayedChapter.audioVersion).enabled
        playerBookView?.text = "${readerBookName(displayedChapter.bookCode)}  ▾"
        playerChapterView?.text = "${displayedChapter.chapter}"
        val canPrevious = looping || displayedChapter.globalOrder > 1
        val canNext = looping || displayedChapter.globalOrder < chapters.size
        listOf(playerPreviousView, compactPreviousView).forEach { button ->
            button?.apply {
                isEnabled = canPrevious
                alpha = if (canPrevious) 1f else 0.3f
            }
        }
        listOf(playerNextView, compactNextView).forEach { button ->
            button?.apply {
                isEnabled = canNext
                alpha = if (canNext) 1f else 0.3f
            }
        }
        val offline = downloads.availableFile(displayedChapter) != null
        val availability = if (offline) "Offline" else "Online"
        playerOfflineView?.text = if (selectedTextVersion == "VIE2010") "VIE1925 · $availability" else availability
        val position = snapshot.displayPositionMs()
        playerPositionView?.text = formatTime(position)
        playerDurationView?.text = formatTime(snapshot.durationMs)
        playerSpeedView?.text = formatSpeed(snapshot.speed)
        val timerText = if (snapshot.sleep.isActive()) snapshot.sleep.shortLabel(this) else uiText("Hẹn giờ", "Timer")
        if (playerTimerView?.text?.toString() != timerText) playerTimerView?.text = timerText
        playerTimerButton?.contentDescription = uiText("Hẹn giờ tắt", "Sleep timer")
        playerPlayButton?.setImageResource(
            if (snapshot.isPlaying || snapshot.playWhenReady) {
                android.R.drawable.ic_media_pause
            } else {
                android.R.drawable.ic_media_play
            }
        )
        playerProgressView?.takeUnless { isSeeking }?.let {
            it.max = max(snapshot.durationMs, 1)
            it.progress = position.coerceIn(0, it.max)
        }
    }

    private fun togglePlayerPanel() {
        playerPanelVisible = !playerPanelVisible
        clearVerseSelection()
        syncBottomBars()
        preferences.edit()
            .putBoolean(KEY_PLAYER_PANEL_VISIBLE, playerPanelVisible)
            .apply()
    }

    private val playbackListener: (PlaybackSnapshot) -> Unit = { snapshot ->
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyPlaybackSnapshot(snapshot)
        } else {
            handler.post {
                if (!isFinishing && !isDestroyed) applyPlaybackSnapshot(snapshot)
            }
        }
    }

    private val playbackDisplayTick = object : Runnable {
        override fun run() {
            val snapshot = playback.snapshot
            if (!resumed || !snapshot.isPlaying || snapshot.buffering) return
            updatePlayerBar(snapshot)
            handler.postDelayed(this, 1_000L)
        }
    }

    private val sleepDisplayTick = object : Runnable {
        override fun run() {
            if (!resumed) return
            playback.checkSleepExpiry()
            val snapshot = playback.snapshot
            updatePlayerBar(snapshot)
            if (snapshot.sleep.deadlineElapsedMs > 0L && snapshot.sleep.remainingMs() > 0L) {
                handler.postDelayed(this, snapshot.sleep.nextDisplayDelayMs())
            }
        }
    }

    private fun applyPlaybackSnapshot(snapshot: PlaybackSnapshot) {
        val now = SystemClock.elapsedRealtime()
        val previouslyPlaying = wasAudioPlayingInReader
        if (resumed && readingSegmentStartMs > 0L) {
            if (!previouslyPlaying && snapshot.isPlaying) {
                if (now - lastInteractionMs > SILENT_IDLE_CAP_MS) {
                    flushReadingSegment(now, audioPlaying = false)
                    startReadingSegment(now)
                } else {
                    lastInteractionMs = now
                }
            } else if (previouslyPlaying && !snapshot.isPlaying) {
                lastInteractionMs = now
            }
            wasAudioPlayingInReader = snapshot.isPlaying
        }
        val playingOrder = snapshot.currentOrder
        val audioVersion = snapshot.audioVersion
        if (playingOrder > 0 && (playingOrder != currentChapter.globalOrder || audioVersion != currentChapter.audioVersion)) {
            if (!audioMatchesText(selectedTextVersion, audioVersion)) {
                selectedTextVersion = textVersionForAudio(audioVersion)
                if (secondaryTextVersion == selectedTextVersion) {
                    secondaryTextVersion = null
                    preferences.edit().remove(KEY_SECONDARY_TEXT_VERSION).apply()
                }
                books = repository.books(selectedTextVersion)
                preferences.edit().putString(KEY_TEXT_VERSION, selectedTextVersion).apply()
            }
            if (chapters.firstOrNull()?.audioVersion != audioVersion) chapters = repository.chapters(audioVersion)
            chapters.firstOrNull { it.globalOrder == playingOrder }?.let {
                val bookChanged = it.bookCode != currentChapter.bookCode
                if (bookChanged && resumed && readingSegmentStartMs > 0L) {
                    flushReadingSegment(now, audioPlaying = previouslyPlaying || snapshot.isPlaying)
                }
                currentChapter = it
                if (bookChanged && resumed) {
                    startReadingSegment(now)
                }
                readerData.recordVisit(it.globalOrder, it.bookCode, it.chapter)
                renderReader()
            }
        }
        updatePlayerBar(snapshot)
        timerDialogRefresh?.let {
            handler.removeCallbacks(it)
            it.run()
        }
        handler.removeCallbacks(playbackDisplayTick)
        if (resumed && snapshot.isPlaying && !snapshot.buffering) {
            handler.postDelayed(playbackDisplayTick, 1_000L)
        }
        handler.removeCallbacks(sleepDisplayTick)
        if (resumed && snapshot.sleep.deadlineElapsedMs > 0L && snapshot.sleep.remainingMs() > 0L) {
            handler.postDelayed(sleepDisplayTick, snapshot.sleep.nextDisplayDelayMs())
        }
    }

    private fun requestNotificationPermission() {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1925)
        }
    }

    private fun showToolbarMenu(anchor: View) {
        if (settingsPopup?.isShowing == true) return
        val content = vertical().apply { setPadding(dp(4), dp(4), dp(4), dp(4)) }
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
            setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })
        }
        settingsPopup = popup
        settingsPopupContent = content
        popup.setOnDismissListener {
            if (settingsPopup === popup) {
                settingsPopup = null
                settingsPopupContent = null
            }
        }
        refreshSettingsMenu()
        // The content container survives setContentView; the gear itself does not.
        val stableAnchor = findViewById<View>(android.R.id.content)
        val gearPosition = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val containerPosition = IntArray(2).also { stableAnchor.getLocationOnScreen(it) }
        val offset = gearPosition[1] + anchor.height - containerPosition[1] - stableAnchor.height - dp(4)
        popup.showAsDropDown(stableAnchor, -dp(6), offset, Gravity.END)
    }

    private fun refreshSettingsMenu() {
        val content = settingsPopupContent ?: return
        content.removeAllViews()
        fun divider() = View(this).apply {
            setBackgroundColor(colorBorder)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                setMargins(dp(12), dp(4), dp(12), dp(4))
            }
        }
        content.apply {
            background = rounded(colorSurface, colorBorder, 8)
            addView(settingsMenuItem("Aa", uiText("Cỡ chữ", "Font")) { showFontSizeDialog() })
            addView(readerSettingsChoices {
                refreshReaderOptions()
                refreshSettingsMenu()
            })
            addView(settingsMenuItem("", uiText("Giữ sáng màn hình", "Keep screen on"), R.drawable.ic_screen_on) {
                keepReaderScreenOn = !keepReaderScreenOn
                preferences.edit().putBoolean(KEY_KEEP_SCREEN_ON, keepReaderScreenOn).apply()
                applyKeepScreenOn()
                refreshSettingsMenu()
            }.apply {
                isSelected = keepReaderScreenOn
                if (keepReaderScreenOn) (this as LinearLayout).addView(TextView(this@MainActivity).apply {
                    text = uiText("Bật", "On")
                    textSize = 12f
                    setTextColor(colorMuted)
                    setPadding(dp(12), 0, 0, 0)
                })
            })
            addView(divider())
            addView(settingsMenuItem("", uiText("Tìm kiếm", "Search"), R.drawable.ic_search) {
                settingsPopup?.dismiss()
                showSearchDialog()
            })
            addView(settingsMenuItem("", uiText("Tô màu", "Highlights"), R.drawable.ic_bookmark) {
                settingsPopup?.dismiss()
                showBookmarksDialog()
            })
            addView(settingsMenuItem("", uiText("Phát lặp", "Loop playback"), R.drawable.ic_repeat) {
                showLoopPlaybackDialog()
            }.apply {
                isSelected = loops.load(currentChapter.audioVersion).enabled
                if (isSelected) (this as LinearLayout).addView(TextView(this@MainActivity).apply {
                    text = uiText("Bật", "On")
                    textSize = 12f
                    setTextColor(colorMuted)
                    setPadding(dp(12), 0, 0, 0)
                })
            })
            addView(divider())
            addView(settingsMenuItem("", uiText("Kiểm tra cập nhật", "Check for updates"),
                R.drawable.ic_system_update) {
                appUpdates.check()
            })
            addView(settingsMenuItem("ⓘ", uiText("Giới thiệu", "About")) {
                showAboutDialog()
            })
        }
        settingsPopup?.takeIf { it.isShowing }?.update(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun showLoopPlaybackDialog() {
        val version = currentChapter.audioVersion
        val loopChapters = chapters
        PlaybackLoopPresetsDialog(this, books, loopChapters, loops,
            canActivate = { version == currentChapter.audioVersion && version == playback.snapshot.audioVersion },
            onPlaybackChanged = onChanged@ { original, selection ->
                if (version != currentChapter.audioVersion || version != playback.snapshot.audioVersion) return@onChanged
                val playingOrder = playback.snapshot.currentOrder.takeIf { it > 0 } ?: currentChapter.globalOrder
                if (selection.enabled && selection != original && playingOrder != selection.orders.first()) {
                    loopChapters.firstOrNull { it.globalOrder == selection.orders.first() }?.let {
                        selectChapter(it, restart = it.globalOrder == currentChapter.globalOrder)
                    }
                } else updatePlayerBar()
                refreshSettingsMenu()
            }).show()
    }

    private fun showSearchDialog() {
        BibleSearchDialog(
            activity = this,
            palette = palette,
            repository = repository,
            versionCode = selectedTextVersion,
            books = books,
            allBookNames = allBookNames,
            backgroundExecutor = backgroundExecutor,
            handler = handler,
            onJump = { bookCode, chapter, verse -> jumpToVerse(bookCode, chapter, verse) }
        ).show()
    }

    private fun showBookmarksDialog() {
        checkpointReadingSegment()
        BookmarksDialog(
            activity = this,
            palette = palette,
            books = books,
            store = readerData,
            onJump = { bookCode, chapter, verse -> jumpToVerse(bookCode, chapter, verse) },
            onChanged = { refreshReaderOptions() },
            onExportBackup = { launchExportBackup() },
            onImportBackup = { launchImportBackup() }
        ).show()
    }

    @Suppress("DEPRECATION")
    private fun launchExportBackup() {
        checkpointReadingSegment()
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "NgheKinhThanh-backup.json")
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT_BACKUP)
        } catch (_: Exception) {
            toast(uiText("Không mở được trình lưu tệp.", "Cannot open file saver."))
        }
    }

    @Suppress("DEPRECATION")
    private fun launchImportBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT_BACKUP)
        } catch (_: Exception) {
            toast(uiText("Không mở được trình chọn tệp.", "Cannot open file picker."))
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQUEST_EXPORT_BACKUP -> {
                backgroundExecutor.execute {
                    val ok = try {
                        val payload = readerData.exportBackup(loops)
                        contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                            it.write(payload)
                        } != null
                    } catch (_: Exception) {
                        false
                    }
                    handler.post {
                        if (!isFinishing && !isDestroyed) {
                            toast(
                                if (ok) uiText("Đã lưu bản sao lưu.", "Backup saved.")
                                else uiText("Không lưu được tệp sao lưu.", "Could not save backup.")
                            )
                        }
                    }
                }
            }
            REQUEST_IMPORT_BACKUP -> {
                backgroundExecutor.execute {
                    val result = try {
                        val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                            it.readText()
                        } ?: throw IllegalArgumentException("Empty file")
                        readerData.importBackup(text, loops)
                    } catch (_: Exception) {
                        null
                    }
                    handler.post {
                        if (!isFinishing && !isDestroyed) {
                            if (result == null) {
                                toast(uiText("Tệp sao lưu không hợp lệ.", "Invalid backup file."))
                            } else {
                                refreshReaderOptions()
                                refreshSettingsMenu()
                                toast(
                                    uiText(
                                        "Đã khôi phục ${result.marks} câu, ${result.loopPresets} vòng lặp.",
                                        "Restored ${result.marks} highlights, ${result.loopPresets} loops."
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun applyKeepScreenOn() {
        if (keepReaderScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyReaderTheme() {
        themeMode = ReaderThemeMode.parse(preferences.getString(KEY_THEME_MODE, ReaderThemeMode.LIGHT.key))
        setTheme(
            when (themeMode) {
                ReaderThemeMode.DARK -> R.style.AppTheme_Dark
                ReaderThemeMode.SEPIA -> R.style.AppTheme_Sepia
                ReaderThemeMode.LIGHT -> R.style.AppTheme
            }
        )
    }

    @Suppress("DEPRECATION")
    private fun updateSystemBars() {
        window.statusBarColor = colorSurface
        window.navigationBarColor = colorSurface
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (darkMode) 0 else mask, mask)
        } else {
            val mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility =
                (window.decorView.systemUiVisibility and mask.inv()) or
                    (if (darkMode) 0 else mask)
        }
    }

    private fun refreshReaderOptions() {
        val scrollPosition = readerScrollView?.scrollY ?: 0
        applyReaderTheme()
        renderReader()
        readerScrollView?.post { readerScrollView?.scrollTo(0, scrollPosition) }
    }

    private fun readerSettingsChoices(changed: () -> Unit): View {
        return horizontal().apply {
            contentDescription = uiText("Ngôn ngữ và giao diện", "Language and appearance")
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            listOf("VN", "EN").forEachIndexed { index, label ->
                addView(TextView(this@MainActivity).apply {
                    text = label
                    contentDescription = label
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(colorText)
                    setTypeface(typeface, Typeface.BOLD)
                    isSelected = UiLanguage.isEnglish(this@MainActivity) == (index == 1)
                    background = rounded(if (isSelected) colorSelection else Color.TRANSPARENT, Color.TRANSPARENT, 6)
                    setOnClickListener {
                        UiLanguage.set(this@MainActivity, index == 1)
                        changed()
                    }
                }, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            addView(View(this@MainActivity).apply { setBackgroundColor(colorBorder) },
                LinearLayout.LayoutParams(dp(1), dp(20)).apply {
                    leftMargin = dp(8)
                    rightMargin = dp(8)
                })
            listOf(
                Triple(R.drawable.ic_sun, uiText("Ngày", "Day"), ReaderThemeMode.LIGHT),
                Triple(R.drawable.ic_sepia, uiText("Giấy ấm", "Sepia"), ReaderThemeMode.SEPIA),
                Triple(R.drawable.ic_moon, uiText("Đêm", "Night"), ReaderThemeMode.DARK)
            ).forEach { (icon, description, mode) ->
                addView(ImageButton(this@MainActivity).apply {
                    setImageResource(icon)
                    imageTintList = android.content.res.ColorStateList.valueOf(colorText)
                    scaleType = ImageView.ScaleType.CENTER
                    contentDescription = description
                    isSelected = themeMode == mode
                    background = rounded(if (isSelected) colorSelection else Color.TRANSPARENT, Color.TRANSPARENT, 6)
                    setOnClickListener {
                        preferences.edit().putString(KEY_THEME_MODE, mode.key).apply()
                        changed()
                    }
                }, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            layoutParams = matchWrap()
        }
    }

    private fun downloadStatusButton(): View {
        return ImageView(this).apply {
            setImageResource(R.drawable.ic_download_bold)
            imageTintList = android.content.res.ColorStateList.valueOf(colorText)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = uiText("Tải xuống", "Downloads")
            setOnClickListener { showDownloadsDialog() }
        }
    }

    private fun settingsMenuItem(
        symbol: String,
        label: String,
        icon: Int? = null,
        action: () -> Unit
    ): View {
        return horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            contentDescription = label
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setOnClickListener { action() }
            val symbolView = if (icon != null) ImageView(this@MainActivity).apply {
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(colorText)
                scaleType = ImageView.ScaleType.CENTER
            } else TextView(this@MainActivity).apply {
                text = symbol
                textSize = if (symbol == "Aa") 17f else 21f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorText)
                gravity = Gravity.CENTER
            }
            symbolView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(symbolView, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(8) })
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 15f
                setTextColor(colorText)
                maxWidth = dp(200)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            layoutParams = matchWrap()
        }
    }

    private fun plainIconButton(icon: Int, description: String, action: (View) -> Unit): ImageButton {
        return ImageButton(this).apply {
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(colorText)
            scaleType = ImageView.ScaleType.CENTER
            background = null
            setPadding(0, 0, 0, 0)
            contentDescription = description
            setOnClickListener { action(it) }
        }
    }

    private fun selectorChip(text: String, action: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            background = rounded(colorBackground, colorBorder, 8)
            setOnClickListener { action() }
        }
    }

    private fun pickerChoice(
        label: String,
        selected: Boolean,
        action: () -> Unit
    ): View {
        return horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isSelected = selected
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = if (selected) uiText("$label, đang chọn", "$label, selected") else label
            if (selected) background = rounded(colorSelection)
            setOnClickListener { action() }
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = if (selected) 18f else 16f
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(colorText)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@MainActivity).apply {
                text = if (selected) "✓" else ""
                textSize = 20f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorText)
                gravity = Gravity.END
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun mediaButton(
        icon: Int,
        description: String,
        primary: Boolean = false,
        large: Boolean = false,
        action: () -> Unit
    ): ImageButton {
        val size = if (large) 62 else 48
        return ImageButton(this).apply {
            setImageResource(icon)
            setColorFilter(if (primary) Color.WHITE else colorText)
            background = if (primary) {
                rounded(colorAccent, null, 100)
            } else {
                rounded(Color.TRANSPARENT, null, 100)
            }
            contentDescription = description
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
    }

    private fun primaryButton(text: String, action: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rounded(colorAccent, null, 8)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(50)
            ).apply { setMargins(0, dp(5), 0, dp(5)) }
        }
    }

    private fun outlinedButton(text: String, action: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            textSize = 14f
            isAllCaps = false
            setTextColor(colorText)
            gravity = Gravity.CENTER
            background = rounded(colorSurface, colorBorder, 8)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { setMargins(dp(3), dp(5), dp(3), dp(5)) }
        }
    }

    private fun textButton(text: String, action: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            textSize = 14f
            isAllCaps = false
            setTextColor(colorEmphasis)
            background = rounded(Color.TRANSPARENT)
            setOnClickListener { action() }
        }
    }

    private fun timelineLabel(alignment: Int): TextView {
        return TextView(this).apply {
            textSize = 11f
            setTextColor(colorMuted)
            gravity = alignment or Gravity.CENTER_VERTICAL
        }
    }

    private fun chapterButton(
        previous: Boolean,
        action: () -> Unit
    ): ImageButton = plainIconButton(
        if (previous) R.drawable.ic_chapter_previous else R.drawable.ic_chapter_next,
        if (previous) uiText("Chương trước", "Previous chapter") else uiText("Chương sau", "Next chapter")
    ) { action() }

    private fun transportOptionButton(
        text: String,
        description: String,
        action: () -> Unit
    ): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            gravity = Gravity.CENTER
            background = rounded(colorBackground, colorBorder, 100)
            contentDescription = description
            setOnClickListener { action() }
        }
    }

    private fun dialogTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 23f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            setPadding(0, 0, 0, dp(12))
        }
    }

    private fun sectionLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorMuted)
            setPadding(0, dp(18), 0, dp(5))
        }
    }

    private fun statusCard(title: String, detail: String): View {
        return vertical().apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(colorBackground, colorBorder, 8)
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 17f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorText)
            })
            addView(TextView(this@MainActivity).apply {
                text = detail
                textSize = 13f
                setTextColor(colorMuted)
            })
        }
    }

    private fun rounded(
        fill: Int,
        stroke: Int? = null,
        radius: Int = 8
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }
    }

    private fun vertical() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    private fun horizontal() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun formatTime(milliseconds: Int): String {
        val seconds = (milliseconds / 1_000).coerceAtLeast(0)
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val megabytes = bytes / 1024.0 / 1024.0
        return if (megabytes >= 1024.0) {
            String.format(Locale.getDefault(), "%.2f GB", megabytes / 1024.0)
        } else {
            String.format(Locale.getDefault(), "%.0f MB", megabytes)
        }
    }

    private fun formatSpeed(speed: Float): String {
        return if (speed == speed.toInt().toFloat()) {
            "${speed.toInt()}x"
        } else {
            "${speed}x"
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val STATE_PREFERENCES = "state"
        private const val KEY_READER_ORDER = "readerOrder"
        private const val KEY_FONT_SIZE = "fontSize"
        private const val KEY_PLAYER_PANEL_VISIBLE = "playerPanelVisible"
        private const val KEY_THEME_MODE = "themeMode"
        private const val KEY_TEXT_VERSION = "textVersion"
        private const val KEY_SECONDARY_TEXT_VERSION = "secondaryTextVersion"
        private const val KEY_ENGLISH_AUDIO = "englishAudioVersion"
        private const val KEY_KEEP_SCREEN_ON = "keepScreenOn"
        private const val REQUEST_EXPORT_BACKUP = 1926
        private const val REQUEST_IMPORT_BACKUP = 1927
        private const val SILENT_IDLE_CAP_MS = 5 * 60_000L
        private const val MIN_READ_SEGMENT_SECONDS = 3L
        private const val MAX_READ_CHUNK_SECONDS = 4 * 3600L
    }
}
