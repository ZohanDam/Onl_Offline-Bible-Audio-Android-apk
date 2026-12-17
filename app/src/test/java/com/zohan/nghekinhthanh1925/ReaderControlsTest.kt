package com.zohan.nghekinhthanh1925

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.widget.TextView
import android.widget.LinearLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Button
import android.widget.CheckBox
import android.widget.GridLayout
import android.widget.Switch
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class ReaderControlsTest {
    private val preferences get() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("state", Context.MODE_PRIVATE)
    private val session get() = PlaybackSession.shared(RuntimeEnvironment.getApplication())
    private val snap get() = session.snapshot

    private class TestPlayer(val callbacks: PlaybackPlayerCallbacks) : PlaybackPlayer {
        override var currentPositionMs: Int = 0
        override val durationMs: Int = 60_000
        override var isPlaying: Boolean = false
        override fun start() { isPlaying = true }
        override fun pause() { isPlaying = false }
        override fun seekTo(positionMs: Int) {
            currentPositionMs = positionMs
            callbacks.onSeekComplete(this)
        }
        override fun setSpeed(speed: Float) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun release() { isPlaying = false }
        fun completePrepare() = callbacks.onPrepared(this)
    }

    private class TestPlaybackHost : PlaybackHost {
        var currentPlayer: TestPlayer? = null
        override fun elapsedRealtimeMs(): Long = android.os.SystemClock.elapsedRealtime()
        override fun bootCount(): Int = 0
        override fun openPlayer(source: String, callbacks: PlaybackPlayerCallbacks): PlaybackPlayer =
            TestPlayer(callbacks).also { currentPlayer = it }
        override fun requestAudioFocus(): Boolean = true
        override fun abandonAudioFocus() = Unit
        override fun ensureForeground() = Unit
        override fun leaveForeground(removeNotification: Boolean) = Unit
        override fun syncPresentation(snapshot: PlaybackSnapshot, updateNotification: Boolean) = Unit
        override fun scheduleProgressTick(delayMs: Long) = Unit
        override fun cancelProgressTick() = Unit
        override fun scheduleSleepExpiry(delayMs: Long) = Unit
        override fun cancelSleepExpiry() = Unit
        override fun showMessage(vietnamese: String, english: String, longDuration: Boolean) = Unit
        override fun stopHostIfIdle() = Unit
    }

    private fun seedPlayback(
        order: Int = 1,
        audioVersion: String = "VIE1925",
        positionMs: Int = 0,
        playing: Boolean = true
    ): TestPlaybackHost {
        val host = TestPlaybackHost()
        session.attachHost(host)
        session.selectChapter(order, audioVersion, autoPlay = true, startFromBeginning = true)
        host.currentPlayer!!.completePrepare()
        if (positionMs > 0) session.seekTo(positionMs)
        if (!playing) session.pause()
        return host
    }

    @Before fun reset() {
        PlaybackSession.resetForTests()
        preferences.edit().clear().commit()
        RuntimeEnvironment.getApplication().getSharedPreferences(PlaybackLoopStore.PREFERENCES, Context.MODE_PRIVATE)
            .edit().clear().commit()
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("audio_downloads_v2", Context.MODE_PRIVATE).edit().clear().commit()
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(ReaderDataStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun withReader(test: (MainActivity) -> Unit) {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            test(controller.setup().get())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun views(root: View): List<View> = buildList {
        if (root.visibility != View.VISIBLE) return@buildList
        add(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) addAll(views(root.getChildAt(index)))
        }
    }

    private fun root(activity: MainActivity): View = activity.findViewById(android.R.id.content)

    private fun control(activity: MainActivity, description: String): View =
        views(root(activity)).single { it.contentDescription == description }

    private fun selectedBook(theme: String) {
        preferences.edit().putString("themeMode", theme).commit()
        withReader { activity ->
            control(activity, "Chọn sách").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val rows = views(dialog.window!!.decorView)
            val selected = rows.single { it.isSelected }
            val labels = views(selected).filterIsInstance<TextView>()
            assertNotNull("Selected book must have a background highlight", selected.background)
            assertEquals("✓", labels.last().text.toString())
            val label = labels.first()
            assertEquals(Typeface.BOLD, label.typeface.style and Typeface.BOLD)
            val otherBook = rows.filterIsInstance<LinearLayout>()
                .first { it.hasOnClickListeners() && !it.isSelected }
            assertTrue(labels.first().textSize > (otherBook.getChildAt(0) as TextView).textSize)
            assertNotEquals(Color.rgb(190, 40, 45), labels.first().currentTextColor)
            assertTrue(selected.contentDescription.toString().endsWith("đang chọn"))
            dialog.dismiss()
        }
    }

    @Test fun selectedBookHasNeutralHighlightBoldTextAndCheckmark() = selectedBook("light")

    @Test fun selectedBookIsDistinctInDarkMode() = selectedBook("dark")

    @Test fun hiddenPlayerKeepsSmallArrowsAndPausedNavigation() = withReader { activity ->
        assertFalse(control(activity, "Chương trước").isEnabled)
        control(activity, "Thu gọn bảng điều khiển").performClick()
        assertFalse(views(root(activity)).any { it.contentDescription == "Phát hoặc tạm dừng" })
        assertChapterIcons(activity)
        assertFalse(control(activity, "Chương trước").isEnabled)
        control(activity, "Chương sau").performClick()
        assertEquals(2, snap.currentOrder)
        assertEquals(0, snap.positionMs)
        assertFalse(snap.playWhenReady)
        assertFalse(snap.isPlaying)
        assertEquals("2", (control(activity, "Chọn chương") as TextView).text.toString())
        assertNull("Paused navigation must not start AudioPlayerService",
            shadowOf(RuntimeEnvironment.getApplication()).nextStartedService)
        control(activity, "Chương trước").performClick()
        assertEquals(1, snap.currentOrder)
        assertFalse(snap.playWhenReady)
        control(activity, "Mở rộng bảng điều khiển").performClick()
        assertEquals(1, views(root(activity)).count { it.contentDescription == "Chương sau" })
        assertNotNull(control(activity, "Phát hoặc tạm dừng"))
    }

    @Test fun hiddenPlayerNavigationContinuesOnlyExistingPlayback() {
        seedPlayback(order = 2, positionMs = 25_000, playing = true)
        withReader { activity ->
            control(activity, "Thu gọn bảng điều khiển").performClick()
            control(activity, "Chương sau").performClick()
            assertEquals(3, snap.currentOrder)
            assertEquals(0, snap.positionMs)
            assertTrue(snap.playWhenReady)
            assertNotNull(control(activity, "Mở rộng bảng điều khiển"))
        }
    }

    @Test fun savedHiddenPlayerRestoresNavigationAndRespectsLastChapter() {
        preferences.edit().putBoolean("playerPanelVisible", false).putInt("lastOrder", 1189).commit()
        withReader { activity ->
            assertNotNull(control(activity, "Mở rộng bảng điều khiển"))
            assertFalse(control(activity, "Chương sau").isEnabled)
            assertTrue(control(activity, "Chương trước").isEnabled)
            control(activity, "Chương sau").performClick()
            assertEquals(1189, snap.currentOrder)
            control(activity, "Chương trước").performClick()
            assertEquals(1188, snap.currentOrder)
            assertFalse(preferences.getBoolean("playerPanelVisible", true))
        }
    }

    @Test fun compactVersionPickerSelectsNivWithoutStartingPlayback() {
        preferences.edit().putInt("lastOrder", 929).putBoolean("playerPanelVisible", false).commit()
        withReader { activity ->
            assertNull(control(activity, "Chọn bản dịch").background)
            control(activity, "Chọn bản dịch").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val choices = views(dialog.window!!.decorView)
                .filter { it.contentDescription?.toString()?.substringBefore(',') in
                    listOf("VIE1925", "VIE2010", "NIV") }
            assertEquals(3, choices.size)
            assertEquals("VIE1925, đang chọn", choices.single { it.isSelected }.contentDescription)
            choices.single { it.contentDescription == "NIV" }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(dialog.isShowing)
            assertEquals("NIV", preferences.getString("textVersion", null))
            assertEquals("NIVUK", snap.audioVersion)
            assertEquals(929, snap.currentOrder)
            assertFalse(snap.playWhenReady)
            val chapter = (control(activity, "Chọn chương") as TextView).text
            assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString() == "Chapter $chapter" })
            assertNotNull(control(activity, "Mở rộng bảng điều khiển"))
            control(activity, "Chọn bản dịch").performClick()
            val reopened = ShadowAlertDialog.getLatestAlertDialog()
            assertEquals("NIV, đang chọn", views(reopened.window!!.decorView)
                .single { it.isSelected }.contentDescription)
            reopened.dismiss()
        }
    }

    @Test fun vie2010SelectionKeepsChapterAndExistingVietnamesePlayback() {
        seedPlayback(order = 20, positionMs = 5_000, playing = true)
        withReader { activity ->
            control(activity, "Chọn bản dịch").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            views(dialog.window!!.decorView).single { it.contentDescription == "VIE2010" }.performClick()
            assertEquals("VIE2010", preferences.getString("textVersion", null))
            assertEquals("VIE1925", snap.audioVersion)
            assertEquals(20, snap.currentOrder)
            assertEquals(5_000, snap.positionMs)
            assertTrue(snap.playWhenReady)
            assertTrue(snap.isPlaying)
        }
    }

    private fun assertChapterIcons(activity: MainActivity) {
        for (description in listOf("Chương trước", "Chương sau")) {
            val button = control(activity, description) as ImageButton
            assertNull("Chapter arrows must remain borderless", button.background)
            assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 32f,
                activity.resources.displayMetrics).toInt(), button.drawable.intrinsicWidth)
        }
    }

    @Test fun bothPlayerStatesHaveLargerChapterIcons() = withReader { activity ->
        assertChapterIcons(activity)
        control(activity, "Thu gọn bảng điều khiển").performClick()
        assertChapterIcons(activity)
    }

    @Test fun collapseButtonHidesPlayerWithoutStoppingAudio() {
        seedPlayback(order = 2, positionMs = 5_000, playing = true)
        withReader { activity ->
            control(activity, "Thu gọn bảng điều khiển").performClick()
            assertFalse(views(root(activity)).any { it.contentDescription == "Phát hoặc tạm dừng" })
            assertNotNull(control(activity, "Mở rộng bảng điều khiển"))
            assertChapterIcons(activity)
            assertTrue(snap.isPlaying)
            assertTrue(snap.playWhenReady)
            assertEquals(5_000, snap.positionMs)
            assertFalse(preferences.getBoolean("playerPanelVisible", true))
            control(activity, "Mở rộng bảng điều khiển").performClick()
            assertNotNull(control(activity, "Thu gọn bảng điều khiển"))
        }
    }

    private fun menuRows(activity: MainActivity, description: String): Pair<android.widget.PopupWindow, List<LinearLayout>> {
        assertTrue(control(activity, description) is ImageButton)
        control(activity, description).performClick()
        val popup = shadowOf(RuntimeEnvironment.getApplication()).latestPopupWindow
        val container = popup.contentView as LinearLayout
        val rows = (0 until container.childCount).map { container.getChildAt(it) }.filterIsInstance<LinearLayout>()
        return popup to rows
    }

    @Test fun gearMenuHasLabeledOptionsAndStructuredAboutLast() = withReader { activity ->
        val (popup, rows) = menuRows(activity, "Cài đặt")
        val labels = listOf(
            "Cỡ chữ",
            "Ngôn ngữ và giao diện",
            "Giữ sáng màn hình",
            "Tìm kiếm",
            "Tô màu",
            "Phát lặp",
            "Kiểm tra cập nhật",
            "Giới thiệu"
        )
        assertEquals(labels, rows.map { it.contentDescription.toString() })
        listOf(0, 2, 3, 4, 5, 6, 7).forEach { index ->
            val row = rows[index]
            val label = labels[index]
            assertTrue(views(row).filterIsInstance<TextView>().any { it.text.toString() == label })
        }
        assertEquals(listOf("VN", "EN"), views(rows[1]).filterIsInstance<TextView>().map { it.text.toString() })
        assertEquals(listOf("Ngày", "Giấy ấm", "Đêm"), views(rows[1]).filterIsInstance<ImageButton>().map { it.contentDescription.toString() })
        assertTrue(views(rows[1]).single { it.contentDescription == "VN" }.isSelected)
        assertTrue("Update must use a distinct vector icon", rows[6].getChildAt(0) is ImageView)
        rows.last().performClick()
        assertTrue(popup.isShowing)
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val texts = views(dialog.window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(texts.contains("Giới thiệu ứng dụng"))
        val installed = activity.packageManager.getPackageInfo(activity.packageName, 0)
        assertTrue(texts.any { it.contains("Phiên bản ${installed.versionName} (${AppUpdateClient.versionCode(installed)})") })
        val sections = listOf("Ứng dụng", "Nội dung", "Audio offline", "Nguồn và bản quyền")
        assertTrue(sections.all { texts.contains(it) })
        assertEquals(sections.map { texts.indexOf(it) }.sorted(), sections.map { texts.indexOf(it) })
        assertTrue(texts.any { it.contains("bible.com") })
        dialog.dismiss()
        assertTrue(popup.isShowing)
    }

    @Test fun nivUsesEnglishChapterHeadingAndSettingsLabels() {
        preferences.edit().putString("textVersion", "NIV").putString("englishAudioVersion", "NIV").putInt("lastOrder", 2).commit()
        withReader { activity ->
            val texts = views(root(activity)).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(texts.contains("Chapter 2"))
            assertFalse(texts.contains("Chương 2"))
            val (_, rows) = menuRows(activity, "Settings")
            assertEquals(
                listOf(
                    "Font",
                    "Language and appearance",
                    "Keep screen on",
                    "Search",
                    "Highlights",
                    "Loop playback",
                    "Check for updates",
                    "About"
                ),
                rows.map { it.contentDescription.toString() }
            )
            rows.last().performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val about = views(dialog.window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(about.contains("About this app"))
            val installed = activity.packageManager.getPackageInfo(activity.packageName, 0)
            assertTrue(about.any { it.contains("Version ${installed.versionName} (${AppUpdateClient.versionCode(installed)})") })
            assertTrue(about.contains("Sources and copyright"))
            assertTrue(about.any { it.contains("Max McLean") })
            assertTrue(about.any { it.contains("Biblica") })
            dialog.dismiss()
        }
    }

    @Test fun vietnameseEditionKeepsVietnameseChapterHeading() {
        preferences.edit().putString("textVersion", "VIE2010").putInt("lastOrder", 2).commit()
        withReader { activity ->
            val texts = views(root(activity)).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(texts.contains("Chương 2"))
            assertFalse(texts.contains("Chapter 2"))
        }
    }

    @Test fun nivukIsFirstDefaultAudioWhileTextStaysNivAndChooserRemembersNiv() {
        preferences.edit().putString("textVersion", "NIV").putInt("lastOrder", 929).commit()
        withReader { activity ->
            assertEquals("NIVUK", snap.audioVersion)
            assertEquals("NIV", preferences.getString("textVersion", null))
            assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString().contains("David Suchet") })
            control(activity, "Choose audio recording").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertEquals("NIVUK · David Suchet", dialog.listView.adapter.getItem(0))
            assertEquals("NIV · Max McLean", dialog.listView.adapter.getItem(1))
            assertEquals(0, dialog.listView.checkedItemPosition)
            shadowOf(dialog).clickOnItem(1)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("NIV", snap.audioVersion)
            assertEquals("NIV", preferences.getString("englishAudioVersion", null))
            assertEquals(929, snap.currentOrder)
            assertFalse(snap.playWhenReady)
            control(activity, "Next chapter").performClick()
            assertEquals("NIV", snap.audioVersion)
        }
        withReader { activity ->
            assertEquals("NIV", snap.audioVersion)
            control(activity, "Choose audio recording").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertEquals(1, dialog.listView.checkedItemPosition)
            dialog.dismiss()
        }
    }

    @Test fun downloadsOpenBeforeBackgroundStorageScanCompletes() {
        preferences.edit().putString("textVersion", "NIV").commit()
        withReader { activity ->
            val release = java.util.concurrent.CountDownLatch(1)
            val executor = MainActivity::class.java.getDeclaredField("backgroundExecutor").apply { isAccessible = true }
                .get(activity) as java.util.concurrent.ExecutorService
            executor.execute { release.await(10, java.util.concurrent.TimeUnit.SECONDS) }
            try {
                control(activity, "Downloads").performClick()
                val dialog = ShadowAlertDialog.getLatestAlertDialog()
                val labels = views(dialog.window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(dialog.isShowing)
                assertTrue(labels.contains("Checking downloads..."))
                assertTrue(views(dialog.window!!.decorView).any { it.tag == "downloadAudio:NIVUK" })
                dialog.dismiss()
            } finally {
                release.countDown()
            }
        }
    }

    @Test fun downloadRecordingOptionsStayOrderedAndVisibleWhileSwitching() {
        preferences.edit().putString("textVersion", "NIV").putInt("lastOrder", 3).commit()
        withReader { activity ->
            control(activity, "Downloads").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            fun choices() = views(dialog.window!!.decorView).filter { it.tag?.toString()?.startsWith("downloadAudio:") == true }
            assertEquals(listOf("downloadAudio:NIVUK", "downloadAudio:NIV"), choices().map { it.tag })
            assertTrue(choices().first().isSelected)
            choices()[1].performClick()
            assertTrue(dialog.isShowing)
            assertTrue(choices()[1].isSelected)
            assertEquals("NIV", snap.audioVersion)
            val host = seedPlayback(order = 3, audioVersion = "NIV", positionMs = 25_000, playing = false)
            assertEquals(25_000, snap.positionMs)
            choices()[0].performClick()
            assertTrue(dialog.isShowing)
            assertTrue(choices()[0].isSelected)
            assertEquals("NIVUK", snap.audioVersion)
            assertEquals(0, snap.positionMs)
            assertEquals(3, snap.currentOrder)
            assertFalse(snap.playWhenReady)
            assertNotNull(host)
            assertTrue(views(dialog.window!!.decorView).filterIsInstance<TextView>().any { it.text.toString().contains("NIVUK") })
            dialog.dismiss()
        }
    }

    @Test fun downloadCountsArriveAsynchronouslyWithoutChangingRecording() {
        preferences.edit().putString("textVersion", "NIV").commit()
        withReader { activity ->
            control(activity, "Downloads").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val executor = MainActivity::class.java.getDeclaredField("backgroundExecutor").apply { isAccessible = true }
                .get(activity) as java.util.concurrent.ExecutorService
            executor.submit {}.get(10, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            val labels = views(dialog.window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }
            assertFalse(labels.contains("Checking downloads..."))
            assertTrue(labels.any { it.matches(Regex("\\d+ / 1189 chapters")) })
            assertEquals("NIVUK", snap.audioVersion)
            assertFalse(snap.playWhenReady)
            dialog.dismiss()
        }
    }

    @Test fun closingDownloadDialogCancelsLateConfirmation() {
        preferences.edit().putString("textVersion", "NIV").commit()
        withReader { activity ->
            val release = java.util.concurrent.CountDownLatch(1)
            val executor = MainActivity::class.java.getDeclaredField("backgroundExecutor").apply { isAccessible = true }
                .get(activity) as java.util.concurrent.ExecutorService
            executor.execute { release.await(10, java.util.concurrent.TimeUnit.SECONDS) }
            try {
                control(activity, "Downloads").performClick()
                val dialog = ShadowAlertDialog.getLatestAlertDialog()
                views(dialog.window!!.decorView).filterIsInstance<Button>()
                    .single { it.text.toString().startsWith("Download entire Bible") }.performClick()
                dialog.dismiss()
                shadowOf(Looper.getMainLooper()).idle()
                release.countDown()
                executor.submit {}.get(10, java.util.concurrent.TimeUnit.SECONDS)
                shadowOf(Looper.getMainLooper()).idle()
                assertSame(dialog, ShadowAlertDialog.getLatestAlertDialog())
                assertFalse(dialog.isShowing)
            } finally {
                release.countDown()
            }
        }
    }

    @Test fun activeNivIsNotInterruptedOnOpeningReaderButSwitchingToNivukKeepsPlaying() {
        preferences.edit().putString("textVersion", "NIV").commit()
        seedPlayback(order = 3, audioVersion = "NIV", positionMs = 20_000, playing = true)
        withReader { activity ->
            assertEquals("NIV", snap.audioVersion)
            assertEquals(20_000, snap.positionMs)
            control(activity, "Choose audio recording").performClick()
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("NIVUK", snap.audioVersion)
            assertTrue(snap.playWhenReady)
            assertEquals(0, snap.positionMs)
            assertEquals(3, snap.currentOrder)
        }
    }

    @Test fun nivukPlaybackUpdateNeverSelectsANonexistentTextEdition() {
        preferences.edit().putString("textVersion", "NIV").commit()
        withReader { activity ->
            session.selectChapter(4, "NIVUK", autoPlay = false)
            assertEquals("NIV", preferences.getString("textVersion", null))
            assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString() == "Chapter 4" })
            val (_, rows) = menuRows(activity, "Settings")
            rows.last().performClick()
            val about = ShadowAlertDialog.getLatestAlertDialog()
            val labels = views(about.window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(labels.any { it.contains("David Suchet") && it.contains("2013") })
            about.dismiss()
        }
    }

    @Test fun languageButtonsChangeOnlyInterfaceAndRememberTheChoice() = withReader { activity ->
        val (popup, rows) = menuRows(activity, "Cài đặt")
        views(rows[1]).single { it.contentDescription == "EN" }.performClick()
        assertTrue(popup.isShowing)
        assertTrue(UiLanguage.isEnglish(activity))
        assertEquals("en", preferences.getString("uiLanguage", null))
        assertNotNull(control(activity, "Choose book"))
        assertEquals("VIE1925", preferences.getString("textVersion", "VIE1925"))
        assertFalse(snap.playWhenReady)
        val (englishPopup, englishRows) = menuRows(activity, "Settings")
        assertSame(popup, englishPopup)
        assertEquals("Font", englishRows.first().contentDescription)
        assertTrue(views(englishRows[1]).single { it.contentDescription == "EN" }.isSelected)
        views(englishRows[1]).single { it.contentDescription == "VN" }.performClick()
        assertTrue(popup.isShowing)
        assertNotNull(control(activity, "Chọn sách"))
        assertEquals("vi", preferences.getString("uiLanguage", null))
    }

    @Test fun dayNightButtonsApplyImmediatelyWithoutAnotherDialogOrAudioRestart() {
        seedPlayback(order = 1, playing = true)
        withReader { activity ->
            val (popup, rows) = menuRows(activity, "Cài đặt")
            views(rows[1]).single { it.contentDescription == "Đêm" }.performClick()
            assertTrue(popup.isShowing)
            assertEquals("dark", preferences.getString("themeMode", null))
            assertTrue(snap.isPlaying)
            val (darkPopup, darkRows) = menuRows(activity, "Cài đặt")
            assertSame(popup, darkPopup)
            assertTrue(views(darkRows[1]).single { it.contentDescription == "Đêm" }.isSelected)
            assertFalse(views(darkRows[1]).filterIsInstance<TextView>().any { it.text.toString().contains("hệ thống") })
            views(darkRows[1]).single { it.contentDescription == "Ngày" }.performClick()
            assertTrue(popup.isShowing)
            assertEquals("light", preferences.getString("themeMode", null))
            assertTrue(snap.playWhenReady)
        }
    }

    @Test fun compactPlayerHasAnExpandButton() = withReader { activity ->
        control(activity, "Thu gọn bảng điều khiển").performClick()
        control(activity, "Mở rộng bảng điều khiển").performClick()
        assertNotNull(control(activity, "Thu gọn bảng điều khiển"))
        assertNotNull(control(activity, "Phát hoặc tạm dừng"))
        assertFalse(snap.playWhenReady)
    }

    @Test fun fontChooserPreviewsMultipleSizesWithoutClosingItOrTheSettingsMenu() = withReader { activity ->
        val (popup, rows) = menuRows(activity, "Cài đặt")
        rows.first().performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(popup.isShowing)
        for ((index, size) in listOf(0 to 16f, 1 to 18f, 3 to 22f)) {
            shadowOf(dialog).clickOnItem(index)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(dialog.isShowing)
            assertTrue(popup.isShowing)
            assertEquals(size, preferences.getFloat("fontSize", 0f))
            assertFalse(snap.playWhenReady)
        }
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertTrue(popup.isShowing)
        (popup.contentView as LinearLayout).getChildAt(0).performClick()
        val reopened = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals(3, reopened.listView.checkedItemPosition)
        reopened.dismiss()
    }

    @Test fun settingsCanStillBeDismissedOutsideAndOpenedAgain() = withReader { activity ->
        val (popup, _) = menuRows(activity, "Cài đặt")
        assertTrue(popup.isOutsideTouchable)
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, -1f, -1f, 0)
        try { popup.contentView.rootView.dispatchTouchEvent(event) } finally { event.recycle() }
        assertFalse(popup.isShowing)
        val (reopened, _) = menuRows(activity, "Cài đặt")
        assertTrue(reopened.isShowing)
        assertNotSame(popup, reopened)
    }

    @Test fun destroyingReaderClosesTheSettingsWindow() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val (popup, _) = menuRows(controller.get(), "Cài đặt")
        controller.pause().stop().destroy()
        assertFalse(popup.isShowing)
    }

    @Test fun applyingLoopKeepsSettingsOpenAndRefreshesItsStatus() = withReader { activity ->
        val (popup, rows) = menuRows(activity, "Cài đặt")
        val loopIndex = rows.indexOfFirst { it.contentDescription == "Phát lặp" }
        rows[loopIndex].performClick()
        val manager = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(popup.isShowing)
        manager.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        val editor = ShadowAlertDialog.getLatestAlertDialog()
        (tagged(editor, "loopName") as android.widget.EditText).setText("Evening")
        tagged(editor, "loopChapters:GEN").performClick()
        val chapters = ShadowAlertDialog.getLatestAlertDialog()
        tagged(chapters, "loopChapter:3").performClick()
        chapters.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(3, snap.currentOrder)
        assertTrue(popup.isShowing)
        val refreshedLoopRow = (popup.contentView as LinearLayout)
            .let { container -> (0 until container.childCount).map { container.getChildAt(it) } }
            .single { it.contentDescription == "Phát lặp" }
        assertTrue(refreshedLoopRow.isSelected)
        manager.dismiss()
        assertTrue(popup.isShowing)
        assertFalse(snap.playWhenReady)
    }

    private fun loopDialog(activity: MainActivity): android.app.AlertDialog {
        val (_, rows) = menuRows(activity, "Cài đặt")
        rows.single { it.contentDescription == "Phát lặp" }.performClick()
        val manager = ShadowAlertDialog.getLatestAlertDialog()
        manager.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        return ShadowAlertDialog.getLatestAlertDialog().also {
            (tagged(it, "loopName") as android.widget.EditText).setText("Evening")
        }
    }

    private fun tagged(dialog: android.app.AlertDialog, tag: String): View =
        views(dialog.window!!.decorView).single { it.tag == tag }

    private fun loopManager(activity: MainActivity): android.app.AlertDialog {
        val (_, rows) = menuRows(activity, "Cài đặt")
        rows.single { it.contentDescription == "Phát lặp" }.performClick()
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    @Test fun savedLoopListSwitchesBetweenNamedPresetsWithoutAutoplayAndOffRetainsThem() = withReader { activity ->
        val store = PlaybackLoopStore(activity)
        val first = store.savePreset("VIE1925", "Evening", listOf(3, 1))
        val second = store.savePreset("VIE1925", "Morning", listOf(51, 2))
        val manager = loopManager(activity)
        tagged(manager, "loopPreset:${first.id}").performClick()
        assertEquals(3, snap.currentOrder)
        tagged(manager, "loopPreset:${second.id}").performClick()
        assertEquals(51, snap.currentOrder)
        assertEquals(second.id, store.selectedPresetId("VIE1925"))
        assertFalse(snap.playWhenReady)
        tagged(manager, "loopOff").performClick()
        assertFalse(store.load("VIE1925").enabled)
        assertEquals(2, store.presets("VIE1925").size)
        assertEquals(51, snap.currentOrder)
        manager.dismiss()
    }

    @Test fun loopEditorRejectsBlankOrDuplicateNameAndKeepsDraftUntilSaved() = withReader { activity ->
        val store = PlaybackLoopStore(activity)
        store.savePreset("VIE1925", "Evening", listOf(1))
        val editor = loopDialog(activity)
        tagged(editor, "loopBook:EXO").performClick()
        val name = tagged(editor, "loopName") as android.widget.EditText
        name.setText(" ")
        editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(editor.isShowing)
        assertNotNull(name.error)
        name.setText(" evening ")
        editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(editor.isShowing)
        assertEquals(1, store.presets("VIE1925").size)
        name.setText("Morning")
        editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertFalse(editor.isShowing)
        assertEquals(listOf("Evening", "Morning"), store.presets("VIE1925").map { it.name })
        assertFalse(snap.playWhenReady)
    }

    @Test fun renamingAndDeletingActiveLoopPreserveAudioStateAndOtherPresets() = withReader { activity ->
        val store = PlaybackLoopStore(activity)
        val active = store.savePreset("VIE1925", "Evening", listOf(1, 3))
        val other = store.savePreset("VIE1925", "Morning", listOf(2))
        store.activatePreset("VIE1925", active.id)
        seedPlayback(order = 1, positionMs = 17_000, playing = true)
        val manager = loopManager(activity)
        tagged(manager, "loopOptions:${active.id}").performClick()
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1)
        val rename = ShadowAlertDialog.getLatestAlertDialog()
        (tagged(rename, "loopRename") as android.widget.EditText).setText("Night reading")
        rename.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals("Night reading", store.presets("VIE1925").first().name)
        assertEquals(active.id, store.selectedPresetId("VIE1925"))
        assertEquals(17_000, snap.positionMs)
        assertTrue(snap.playWhenReady)
        tagged(manager, "loopOptions:${active.id}").performClick()
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2)
        val confirm = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(store.load("VIE1925").enabled)
        confirm.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(store.load("VIE1925").enabled)
        assertEquals(listOf(other), store.presets("VIE1925"))
        assertTrue(snap.playWhenReady)
        assertEquals(17_000, snap.positionMs)
        manager.dismiss()
    }

    @Test fun editingInactivePresetDoesNotActivateItOrInterruptCurrentLoop() = withReader { activity ->
        val store = PlaybackLoopStore(activity)
        val active = store.savePreset("VIE1925", "Evening", listOf(1, 3))
        val other = store.savePreset("VIE1925", "Morning", listOf(2))
        store.activatePreset("VIE1925", active.id)
        seedPlayback(order = 1, positionMs = 17_000, playing = false)
        val manager = loopManager(activity)
        tagged(manager, "loopOptions:${other.id}").performClick()
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0)
        val editor = ShadowAlertDialog.getLatestAlertDialog()
        assertFalse(views(editor.window!!.decorView).filterIsInstance<Switch>().single().isChecked)
        tagged(editor, "loopBook:EXO").performClick()
        editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(active.id, store.selectedPresetId("VIE1925"))
        assertEquals(PlaybackLoopSelection(true, listOf(1, 3)), store.load("VIE1925"))
        assertEquals(listOf(2) + (51..90).toList(), store.presets("VIE1925").last().orders)
        assertEquals(17_000, snap.positionMs)
        assertFalse(snap.playWhenReady)
        manager.dismiss()
    }

    @Test fun savingUnchangedActivePresetDoesNotRestartCurrentChapter() = withReader { activity ->
        val store = PlaybackLoopStore(activity)
        val preset = store.savePreset("VIE1925", "Evening", listOf(3, 1))
        store.activatePreset("VIE1925", preset.id)
        seedPlayback(order = 1, positionMs = 17_000, playing = true)
        val manager = loopManager(activity)
        tagged(manager, "loopOptions:${preset.id}").performClick()
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0)
        ShadowAlertDialog.getLatestAlertDialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(1, snap.currentOrder)
        assertEquals(17_000, snap.positionMs)
        assertTrue(snap.playWhenReady)
        manager.dismiss()
    }

    @Test fun loopChaptersKeepTapOrderAndApplyWithoutStartingPausedAudio() = withReader { activity ->
        val dialog = loopDialog(activity)
        tagged(dialog, "loopChapters:GEN").performClick()
        val chapters = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals(5, views(chapters.window!!.decorView).filterIsInstance<GridLayout>().single().columnCount)
        val buttons = views(chapters.window!!.decorView).filterIsInstance<Button>()
            .filter { it.tag?.toString()?.startsWith("loopChapter:") == true }
        assertEquals((1..50).map { it.toString() }, buttons.map { it.text.toString() })
        tagged(chapters, "loopChapter:3").performClick()
        tagged(chapters, "loopChapter:1").performClick()
        assertTrue(tagged(chapters, "loopChapter:3").isSelected)
        assertFalse(PlaybackLoopStore(activity).load("VIE1925").enabled)
        chapters.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(PlaybackLoopSelection(true, listOf(3, 1)), PlaybackLoopStore(activity).load("VIE1925"))
        assertEquals(3, snap.currentOrder)
        assertFalse(snap.playWhenReady)
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedService)
    }

    @Test fun loopWholeBooksAppendInChosenOrderAndCancelDoesNotSave() = withReader { activity ->
        val dialog = loopDialog(activity)
        (tagged(dialog, "loopBook:EXO") as CheckBox).performClick()
        (tagged(dialog, "loopBook:GEN") as CheckBox).performClick()
        assertEquals("50/50 ▾", (tagged(dialog, "loopChapters:GEN") as Button).text.toString())
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(PlaybackLoopStore(activity).load("VIE1925").orders.isEmpty())
        val reopened = loopDialog(activity)
        tagged(reopened, "loopBook:EXO").performClick()
        tagged(reopened, "loopBook:GEN").performClick()
        reopened.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals((51..90).toList() + (1..50).toList(), PlaybackLoopStore(activity).load("VIE1925").orders)
        assertEquals("Evening", PlaybackLoopStore(activity).presets("VIE1925").single().name)
        assertEquals(51, snap.currentOrder)
        assertFalse(snap.playWhenReady)
    }

    @Test fun emptyLoopCannotBeAppliedAsEnabled() = withReader { activity ->
        val dialog = loopDialog(activity)
        val toggle = views(dialog.window!!.decorView).filterIsInstance<Switch>().single()
        assertTrue(toggle.isChecked)
        assertFalse(dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled)
        toggle.performClick()
        assertFalse(dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled)
        dialog.dismiss()
    }

    @Test fun applyingLoopUsesActualPlayerOrderWhenDisplayedChapterHasNotCaughtUp() = withReader { activity ->
        val dialog = loopDialog(activity)
        tagged(dialog, "loopChapters:GEN").performClick()
        val chapters = ShadowAlertDialog.getLatestAlertDialog()
        tagged(chapters, "loopChapter:1").performClick()
        tagged(chapters, "loopChapter:3").performClick()
        chapters.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        seedPlayback(order = 2, playing = true)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(1, snap.currentOrder)
        assertTrue(snap.playWhenReady)
    }

    @Test fun collapsedLoopArrowsWrapAtBibleBoundariesWithoutAutoplay() {
        preferences.edit().putInt("lastOrder", 1189).putBoolean("playerPanelVisible", false).commit()
        PlaybackLoopStore(RuntimeEnvironment.getApplication())
            .save("VIE1925", PlaybackLoopSelection(true, listOf(1189, 1)))
        withReader { activity ->
            assertTrue(control(activity, "Chương sau").isEnabled)
            control(activity, "Chương sau").performClick()
            assertEquals(1, snap.currentOrder)
            assertTrue(control(activity, "Chương trước").isEnabled)
            control(activity, "Chương trước").performClick()
            assertEquals(1189, snap.currentOrder)
            assertTrue(PlaybackLoopStore(activity).load("VIE1925").enabled)
            assertFalse(snap.playWhenReady)
        }
    }

    @Test fun singleChapterLoopArrowRestartsPositionWithoutAutoplay() {
        PlaybackLoopStore(RuntimeEnvironment.getApplication()).save("VIE1925", PlaybackLoopSelection(true, listOf(1)))
        seedPlayback(order = 1, positionMs = 20_000, playing = false)
        withReader { activity ->
            control(activity, "Chương sau").performClick()
            assertEquals(1, snap.currentOrder)
            assertEquals(0, snap.positionMs)
            assertFalse(snap.playWhenReady)
            assertTrue(PlaybackLoopStore(activity).load("VIE1925").enabled)
        }
    }

    @Test fun manualChapterPickerOutsideLoopTurnsLoopOffAndRetainsChoices() {
        PlaybackLoopStore(RuntimeEnvironment.getApplication()).save("VIE1925", PlaybackLoopSelection(true, listOf(1, 2)))
        withReader { activity ->
            control(activity, "Chọn chương").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            views(dialog.window!!.decorView).filterIsInstance<Button>().single { it.text.toString() == "3" }.performClick()
            assertEquals(PlaybackLoopSelection(false, listOf(1, 2)), PlaybackLoopStore(activity).load("VIE1925"))
            assertEquals(3, snap.currentOrder)
            assertFalse(snap.playWhenReady)
        }
    }

    @Test fun timerCountdownUpdatesInWholeMinutesInPlayerAndDialog() {
        session.setSleepMinutes(15)
        withReader { activity ->
            assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString() == "15 ph" })
            control(activity, "Hẹn giờ tắt").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val countdown = views(dialog.window!!.decorView).single { it.tag == "sleepCountdown" } as TextView
            assertEquals("15 ph", countdown.text.toString())
            val choices = views(dialog.window!!.decorView).filterIsInstance<Button>()
            assertTrue(choices.any { it.text.toString() == "4 giờ" })
            assertTrue(choices.any { it.text.toString() == "8 giờ" })
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertEquals("15 ph", countdown.text.toString())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
            shadowOf(Looper.getMainLooper()).idle()
            val remaining = snap.sleep.countdown(activity)
            assertEquals("14 ph", remaining)
            assertEquals(remaining, countdown.text.toString())
            assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString() == remaining })
            session.setSleepMinutes(30)
            assertEquals("30 ph", countdown.text.toString())
            assertTrue(choices.single { it.text.toString() == "30 phút" }.isSelected)
            dialog.dismiss()
            val stoppedText = countdown.text.toString()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
            assertEquals("Dismissed dialog must stop ticking", stoppedText, countdown.text.toString())
        }
    }

    @Test fun timerDialogStopsRefreshingOffScreenAndCatchesUpOnResume() {
        session.setSleepMinutes(15)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            control(activity, "Hẹn giờ tắt").performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            val countdown = views(dialog.window!!.decorView).single { it.tag == "sleepCountdown" } as TextView
            controller.pause()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
            assertEquals("15 ph", countdown.text.toString())
            controller.resume()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(snap.sleep.countdown(activity), countdown.text.toString())
            assertTrue(snap.sleep.remainingMs() < 900_000)
            dialog.dismiss()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun sepiaThemeAndKeepScreenOnApplyImmediatelyWithoutRestartingAudio() {
        seedPlayback(order = 1, playing = true)
        withReader { activity ->
            val (popup, rows) = menuRows(activity, "Cài đặt")
            views(rows[1]).single { it.contentDescription == "Giấy ấm" }.performClick()
            assertTrue(popup.isShowing)
            assertEquals("sepia", preferences.getString("themeMode", null))
            assertTrue(snap.isPlaying)
            val keepRow = (popup.contentView as LinearLayout)
                .let { container -> (0 until container.childCount).map { container.getChildAt(it) } }
                .single { it.contentDescription == "Giữ sáng màn hình" }
            assertFalse(keepRow.isSelected)
            keepRow.performClick()
            assertTrue(preferences.getBoolean("keepScreenOn", false))
            assertTrue(shadowOf(activity.window).getFlag(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON))
            val updatedKeepRow = (popup.contentView as LinearLayout)
                .let { container -> (0 until container.childCount).map { container.getChildAt(it) } }
                .single { it.contentDescription == "Giữ sáng màn hình" }
            assertTrue(updatedKeepRow.isSelected)
            updatedKeepRow.performClick()
            assertFalse(preferences.getBoolean("keepScreenOn", true))
            assertFalse(shadowOf(activity.window).getFlag(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON))
        }
    }

    @Test fun bilingualModeDisplaysSecondaryTranslationAndClearsWhenPrimaryMatches() = withReader { activity ->
        control(activity, "Chọn bản dịch").performClick()
        val versionDialog = ShadowAlertDialog.getLatestAlertDialog()
        tagged(versionDialog, "bilingualChoiceButton").performClick()
        val secondaryDialog = ShadowAlertDialog.getLatestAlertDialog()
        // Options: Off (0), VIE2010 (1), NIV (2)
        shadowOf(secondaryDialog).clickOnItem(2)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("NIV", preferences.getString("secondaryTextVersion", null))
        assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString().contains("VIE1925 + NIV") })
        assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString().contains("In the beginning") })
        assertFalse(snap.playWhenReady)

        // Switching primary to NIV clears duplicate secondary cleanly.
        control(activity, "Chọn bản dịch").performClick()
        val reopened = ShadowAlertDialog.getLatestAlertDialog()
        views(reopened.window!!.decorView).single { it.contentDescription == "NIV" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(preferences.getString("secondaryTextVersion", null))
        assertFalse(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString().contains("+ NIV") })
    }

    @Test fun multiVerseTapHighlightsCopiesRangeSwapsPlayerBarAndClearsSelection() = withReader { activity ->
        assertFalse(views(root(activity)).any { it.tag == "verseSelectionBar" })
        assertTrue(views(root(activity)).any { it.contentDescription == "Phát hoặc tạm dừng" })

        // Select verses 1, 2, 3 in non-sequential tap order: selection bar swaps into player bar slot.
        views(root(activity)).single { it.tag == "verse:3" }.performClick()
        views(root(activity)).single { it.tag == "verse:1" }.performClick()
        views(root(activity)).single { it.tag == "verse:2" }.performClick()
        assertTrue(views(root(activity)).any { it.tag == "verseSelectionBar" })
        assertFalse("Player bar must swap out while selecting verses",
            views(root(activity)).any { it.contentDescription == "Phát hoặc tạm dừng" })
        val summary = views(root(activity)).single { it.tag == "verseSelectionSummary" } as TextView
        assertTrue(summary.text.toString().endsWith("1:1-3"))

        // Color swatches are wordless (no color names rendered inside the dot views).
        val yellowSwatch = views(root(activity)).single { it.tag == "verseHighlight:YELLOW" }
        assertEquals("", ((yellowSwatch as ViewGroup).getChildAt(0) as TextView).text.toString())

        views(root(activity)).single { it.tag == "verseCopy" }.performClick()
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val copied = clipboard.primaryClip!!.getItemAt(0).text.toString()
        assertTrue(copied.contains("1:1-3"))
        assertTrue(copied.contains("VIE1925"))
        assertFalse("Copying must clear selection and restore player bar",
            views(root(activity)).any { it.tag == "verseSelectionBar" })
        assertTrue(views(root(activity)).any { it.contentDescription == "Phát hoặc tạm dừng" })

        // Multi-verse highlight updates both verses in place without dialogs.
        views(root(activity)).single { it.tag == "verse:1" }.performClick()
        views(root(activity)).single { it.tag == "verse:3" }.performClick()
        views(root(activity)).single { it.tag == "verseHighlight:YELLOW" }.performClick()
        val store = ReaderDataStore(activity)
        assertEquals(VerseHighlight.YELLOW, store.markFor("GEN", 1, "1")!!.highlight)
        assertEquals(VerseHighlight.YELLOW, store.markFor("GEN", 1, "3")!!.highlight)
        assertNull(store.markFor("GEN", 1, "2"))
        assertNotNull(views(root(activity)).single { it.tag == "verse:1" }.background)
        assertNotNull(views(root(activity)).single { it.tag == "verse:3" }.background)
        assertFalse(views(root(activity)).any { it.tag == "verseSelectionBar" })

        // Re-selecting a yellow verse shows checkmark on active swatch; clear swatch removes highlight.
        views(root(activity)).single { it.tag == "verse:1" }.performClick()
        val activeYellow = views(root(activity)).single { it.tag == "verseHighlight:YELLOW" } as ViewGroup
        assertTrue(activeYellow.isSelected)
        assertEquals("✓", (activeYellow.getChildAt(0) as TextView).text.toString())
        views(root(activity)).single { it.tag == "verseHighlight:NONE" }.performClick()
        assertNull(store.markFor("GEN", 1, "1"))

        // Tapping the clear-selection button dismisses selection without modifying highlights.
        views(root(activity)).single { it.tag == "verse:2" }.performClick()
        assertTrue(views(root(activity)).single { it.tag == "verse:2" }.isSelected)
        views(root(activity)).single { it.tag == "verseClearSelection" }.performClick()
        assertFalse(views(root(activity)).single { it.tag == "verse:2" }.isSelected)
        assertFalse(views(root(activity)).any { it.tag == "verseSelectionBar" })
        assertTrue(views(root(activity)).any { it.contentDescription == "Phát hoặc tạm dừng" })
    }

    @Test fun endOfChapterAndEndOfBookTimerButtonsUpdateUiWithoutIdlePolling() = withReader { activity ->
        control(activity, "Hẹn giờ tắt").performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        tagged(dialog, "sleepEndOfChapter").performClick()
        assertTrue(snap.sleep.endOfChapter)
        assertFalse(snap.sleep.endOfBook)
        assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString() == "Hết ch." })
        assertTrue(tagged(dialog, "sleepEndOfChapter").isSelected)

        tagged(dialog, "sleepEndOfBook").performClick()
        assertTrue(snap.sleep.endOfBook)
        assertFalse(snap.sleep.endOfChapter)
        assertTrue(views(root(activity)).filterIsInstance<TextView>().any { it.text.toString() == "Hết sách" })
        assertTrue(tagged(dialog, "sleepEndOfBook").isSelected)
        assertFalse(tagged(dialog, "sleepEndOfChapter").isSelected)
        dialog.dismiss()

        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Duration.ZERO, shadowOf(Looper.getMainLooper()).nextScheduledTaskTime)
    }

    @Test fun readingTimeTracksScreenOpenCapsSilentIdleAndLivesQuietlyInAbout() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            // Read actively for 4 minutes (touch at 2 min keeps segment continuous).
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
            val touch = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
            try { activity.dispatchTouchEvent(touch) } finally { touch.recycle() }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
            controller.pause()

            val store = ReaderDataStore(activity)
            assertEquals(240L, store.bookReadingSeconds("GEN"))
            assertEquals(240L, store.todayReadingSeconds())

            // Walk away silently for 20 minutes without touching screen — capped at 5 minutes (300s).
            controller.resume()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(20))
            controller.pause()
            assertEquals(540L, store.bookReadingSeconds("GEN"))
            assertEquals(540L, store.totalReadingSeconds())

            // Reopen: Book Picker and Highlights stay uncluttered (no reading time displayed there).
            controller.resume()
            control(activity, "Chọn sách").performClick()
            val picker = ShadowAlertDialog.getLatestAlertDialog()
            assertFalse(views(picker.window!!.decorView).any { it.tag == "bookPickerSummary" })
            picker.dismiss()

            // Highlights has a clean Backup button and no reading-time card clutter.
            val (popup, rows) = menuRows(activity, "Cài đặt")
            rows.single { it.contentDescription == "Tô màu" }.performClick()
            val highlights = ShadowAlertDialog.getLatestAlertDialog()
            assertFalse(views(highlights.window!!.decorView).any { it.tag == "readingTimeSummary" })
            highlights.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val backupDialog = ShadowAlertDialog.getLatestAlertDialog()
            assertNotNull(tagged(backupDialog, "backupExport"))
            assertNotNull(tagged(backupDialog, "backupImport"))
            backupDialog.dismiss()

            // Reading time lives quietly under Settings > About > Reading time.
            assertFalse(popup.isShowing)
            val (_, refreshedRows) = menuRows(activity, "Cài đặt")
            refreshedRows.last().performClick()
            val about = ShadowAlertDialog.getLatestAlertDialog()
            about.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val stats = ShadowAlertDialog.getLatestAlertDialog()
            val card = tagged(stats, "readingTimeSummary")
            assertTrue(views(card).filterIsInstance<TextView>().any { it.text.toString().contains("9 ph") })
            assertEquals("9 ph", (tagged(stats, "bookReadingTime:GEN") as TextView).text.toString())
            stats.dismiss()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun pausedReaderHasZeroIdlePollingCallbacks() = withReader { _ ->
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Duration.ZERO, shadowOf(Looper.getMainLooper()).nextScheduledTaskTime)
    }

    @Test fun bookPickerShowsSearchRecentChaptersAndTestamentJumpsWithoutReadClutter() = withReader { activity ->
        assertFalse(views(root(activity)).any { it.tag == "chapterReadToggle" })
        control(activity, "Chương sau").performClick()
        assertEquals(2, snap.currentOrder)

        control(activity, "Chọn sách").performClick()
        val picker = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(tagged(picker, "bookPickerSearch"))
        assertNotNull(tagged(picker, "recentChapter:1"))
        assertNotNull(tagged(picker, "jumpNewTestament"))
        assertNotNull(tagged(picker, "jumpOldTestament"))
        tagged(picker, "recentChapter:1").performClick()
        assertEquals(1, snap.currentOrder)
        assertFalse(snap.playWhenReady)
    }

    @Test fun downloadsDialogPersistsWifiOnlySwitch() = withReader { activity ->
        control(activity, "Tải xuống").performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val wifiSwitch = tagged(dialog, "wifiOnlySwitch") as Switch
        assertFalse(wifiSwitch.isChecked)
        wifiSwitch.performClick()
        assertTrue(AudioDownloadStore(activity).isWifiOnly())
        dialog.dismiss()
    }
}
