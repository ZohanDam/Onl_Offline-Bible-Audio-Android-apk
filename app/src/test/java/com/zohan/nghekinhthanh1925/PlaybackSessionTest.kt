package com.zohan.nghekinhthanh1925

import android.content.Context
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackSessionTest {
    private lateinit var context: Context
    private lateinit var repository: BibleRepository
    private lateinit var downloads: AudioDownloadStore
    private lateinit var loops: PlaybackLoopStore
    private lateinit var readerData: ReaderDataStore
    private lateinit var preferences: android.content.SharedPreferences
    private lateinit var host: FakePlaybackHost
    private lateinit var session: PlaybackSession

    @Before fun setup() {
        PlaybackSession.resetForTests()
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(PlaybackSession.STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("audio_downloads_v2", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(PlaybackLoopStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(ReaderDataStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        repository = BibleRepository(context)
        downloads = AudioDownloadStore(context)
        loops = PlaybackLoopStore(context)
        readerData = ReaderDataStore(context)
        preferences = context.getSharedPreferences(PlaybackSession.STATE_PREFERENCES, Context.MODE_PRIVATE)
        host = FakePlaybackHost()
        session = createSession(attachHost = true)
    }

    @After fun cleanup() {
        session.close()
        PlaybackSession.resetForTests()
    }

    private fun createSession(attachHost: Boolean = true): PlaybackSession {
        val repo = BibleRepository(context)
        return PlaybackSession(
            repository = repo,
            downloads = downloads,
            loops = loops,
            readerData = readerData,
            preferences = preferences,
            clock = { host.nowMs },
            bootCountProvider = { host.boot },
            onRequestHostStart = { host.hostStartRequests++ },
            initialHost = if (attachHost) host else null
        )
    }

    private class FakePlaybackPlayer(
        val source: String,
        val callbacks: PlaybackPlayerCallbacks,
        override val durationMs: Int = 60_000
    ) : PlaybackPlayer {
        override var currentPositionMs: Int = 0
        override var isPlaying: Boolean = false
        var appliedSpeed: Float = 1.0f
        var appliedVolume: Float = 1.0f
        var released: Boolean = false

        override fun start() {
            isPlaying = true
        }

        override fun pause() {
            isPlaying = false
        }

        override fun seekTo(positionMs: Int) {
            currentPositionMs = positionMs
            callbacks.onSeekComplete(this)
        }

        override fun setSpeed(speed: Float) {
            appliedSpeed = speed
        }

        override fun setVolume(volume: Float) {
            appliedVolume = volume
        }

        override fun release() {
            isPlaying = false
            released = true
        }

        fun completePrepare() = callbacks.onPrepared(this)
        fun completePlayback() = callbacks.onCompletion(this)
        fun triggerBuffering(buffering: Boolean) = callbacks.onBufferingChanged(this, buffering)
        fun triggerError() = callbacks.onError(this)
    }

    private class FakePlaybackHost : PlaybackHost {
        var nowMs: Long = 1_000L
        var boot: Int = 0
        var defaultDurationMs: Int = 60_000
        var grantFocus: Boolean = true
        var focusHeld: Boolean = false
        var foreground: Boolean = false
        var stoppedByIdle: Boolean = false
        var hostStartRequests: Int = 0
        var scheduledProgressDelayMs: Long? = null
        var scheduledSleepAtMs: Long? = null
        val players = mutableListOf<FakePlaybackPlayer>()
        val messages = mutableListOf<Pair<String, String>>()
        val snapshots = mutableListOf<PlaybackSnapshot>()

        val currentPlayer: FakePlaybackPlayer? get() = players.lastOrNull { !it.released }

        override fun elapsedRealtimeMs(): Long = nowMs
        override fun bootCount(): Int = boot

        override fun openPlayer(source: String, callbacks: PlaybackPlayerCallbacks): PlaybackPlayer {
            return FakePlaybackPlayer(source, callbacks, defaultDurationMs).also { players.add(it) }
        }

        override fun requestAudioFocus(): Boolean {
            if (!grantFocus) return false
            focusHeld = true
            return true
        }

        override fun abandonAudioFocus() {
            focusHeld = false
        }

        override fun ensureForeground() {
            foreground = true
        }

        override fun leaveForeground(removeNotification: Boolean) {
            foreground = false
        }

        override fun syncPresentation(snapshot: PlaybackSnapshot, updateNotification: Boolean) {
            snapshots.add(snapshot)
        }

        override fun scheduleProgressTick(delayMs: Long) {
            scheduledProgressDelayMs = delayMs
        }

        override fun cancelProgressTick() {
            scheduledProgressDelayMs = null
        }

        override fun scheduleSleepExpiry(delayMs: Long) {
            scheduledSleepAtMs = nowMs + delayMs
        }

        override fun cancelSleepExpiry() {
            scheduledSleepAtMs = null
        }

        override fun showMessage(vietnamese: String, english: String, longDuration: Boolean) {
            messages.add(vietnamese to english)
        }

        override fun stopHostIfIdle() {
            foreground = false
            stoppedByIdle = true
        }

        fun advanceMs(deltaMs: Long, session: PlaybackSession) {
            nowMs += deltaMs
            currentPlayer?.let { player ->
                if (player.isPlaying) {
                    player.currentPositionMs = (player.currentPositionMs + (deltaMs * player.appliedSpeed).toInt())
                        .coerceAtMost(player.durationMs)
                }
            }
            val sleepAt = scheduledSleepAtMs
            if (sleepAt != null && nowMs >= sleepAt) {
                scheduledSleepAtMs = null
                session.onSleepExpiryTick()
            }
        }
    }

    @Test fun allThreeRecordingsHaveIndependentFilesQueuesAndPositions() {
        val all = repository.allAudioChapters()
        assertEquals(3567, all.size)
        assertEquals(3567, all.map { it.downloadKey }.toSet().size)
        assertEquals(3567, all.map { it.filename }.toSet().size)
        assertEquals(3567, all.map { it.positionKey }.toSet().size)
        val uk = repository.chapters("NIVUK")
        assertEquals(1189, uk.size)
        assertEquals(66, uk.map { it.bookCode }.toSet().size)
        assertEquals(2_000_001, uk.first().downloadKey)
        assertTrue(uk.all { it.url.startsWith("https://stream.biblegateway.com/bibles/32/nivuk-suchet/") })
        assertTrue(uk.all { it.filename.startsWith("NIVUK_") && it.audioVersion == "NIVUK" })
        assertEquals("NIVUK", repository.chapter("MAT", 1, "NIVUK")!!.audioVersion)
        assertTrue(repository.audioSizeBytes("NIVUK")!! > 100_000_000L)
        assertEquals("VIE1925", audioVersionForText("VIE2010"))
        assertEquals("NIVUK", audioVersionForText("NIV"))
        assertEquals("NIV", audioVersionForText("NIV", "NIV"))
    }

    @Test fun selectingAndSkippingWhilePausedNeverCreatesPlayer() {
        session.selectChapter(1, "NIV", autoPlay = false)
        session.playRelative(1)
        assertEquals(2, session.snapshot.currentOrder)
        assertEquals("NIV", session.snapshot.audioVersion)
        assertFalse(session.snapshot.playWhenReady)
        assertFalse(session.snapshot.isPlaying)
        assertNull(host.currentPlayer)
        session.playPrevious()
        assertEquals(1, session.snapshot.currentOrder)
        assertNull(host.currentPlayer)
        session.selectChapter(1, "VIE1925", autoPlay = false)
        assertEquals("VIE1925", session.snapshot.audioVersion)
        assertFalse(session.snapshot.playWhenReady)
        assertNull(host.currentPlayer)
    }

    @Test fun pauseDuringPreparationPreventsDelayedAutoplayAndSpeedDoesNotStartPausedAudio() {
        session.selectChapter(1, "NIV", autoPlay = true)
        session.pause()
        host.currentPlayer!!.completePrepare()
        assertFalse(host.currentPlayer!!.isPlaying)
        assertFalse(session.snapshot.playWhenReady)
        session.setSpeed(1.5f)
        assertFalse(host.currentPlayer!!.isPlaying)
        assertEquals(1.5f, session.snapshot.speed, 0.001f)
        assertEquals(1.0f, host.currentPlayer!!.appliedSpeed, 0.001f)
    }

    @Test fun playingNextContinuesInNivFromZeroAndPausedNextStaysPaused() {
        session.selectChapter(1, "NIV", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        assertTrue(host.currentPlayer!!.isPlaying)
        session.playRelative(1)
        assertEquals(2, session.snapshot.currentOrder)
        assertTrue(session.snapshot.playWhenReady)
        assertEquals(0, session.snapshot.positionMs)
        host.currentPlayer!!.completePrepare()
        assertTrue(host.currentPlayer!!.isPlaying)
        assertEquals("NIV", session.snapshot.audioVersion)

        session.pause()
        session.playRelative(1)
        assertEquals(3, session.snapshot.currentOrder)
        assertFalse(session.snapshot.playWhenReady)
        assertFalse(session.snapshot.isPlaying)
        assertNull(host.currentPlayer)
    }

    @Test fun stalePreparedCallbackCannotStartPreviousChapter() {
        session.selectChapter(1, "NIV", autoPlay = true)
        val stalePlayer = host.currentPlayer!!
        session.selectChapter(2, "NIV", autoPlay = false)
        stalePlayer.completePrepare()
        assertEquals(2, session.snapshot.currentOrder)
        assertFalse(session.snapshot.playWhenReady)
        assertTrue(stalePlayer.released)
        assertNull(host.currentPlayer)
    }

    @Test fun downloadedLocalFilesAreUsedPerRecordingAndDeletionIsIsolated() {
        val niv = repository.chapter(1, "NIV")!!
        val uk = repository.chapter(1, "NIVUK")!!
        val vi = repository.chapter(1)!!
        val files = listOf(niv, uk, vi).map { downloads.targetFile(it) }
        try {
            downloads.targetFile(niv).writeText("original NIV audio")
            downloads.targetFile(vi).writeText("original VIE audio")
            assertNull(downloads.availableFile(uk))
            downloads.targetFile(uk).writeText("new Suchet audio")

            session.selectChapter(1, "NIVUK", autoPlay = true)
            assertEquals(downloads.targetFile(uk).absolutePath, host.currentPlayer!!.source)
            host.currentPlayer!!.completePrepare()
            assertTrue(session.snapshot.isPlaying)

            assertEquals(1, downloads.delete(listOf(uk)))
            assertEquals("original NIV audio", downloads.availableFile(niv)!!.readText())
            assertEquals("original VIE audio", downloads.availableFile(vi)!!.readText())
            assertNull(downloads.availableFile(uk))
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test fun switchingBetweenEnglishRecordingsPreservesIndependentPositions() {
        session.selectChapter(1, "NIV", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.seekTo(25_000)
        session.pause()

        session.selectChapter(1, "NIVUK", autoPlay = false, startFromBeginning = true)
        assertEquals("NIVUK", session.snapshot.audioVersion)
        assertFalse(session.snapshot.playWhenReady)
        assertNull(host.currentPlayer)
        assertEquals(25_000L, preferences.getLong("position_NIV_1", -1))
        assertEquals(0L, preferences.getLong("position_NIVUK_1", -1))

        session.resume()
        host.currentPlayer!!.completePrepare()
        session.seekTo(10_000)
        session.pause()
        assertEquals(10_000L, preferences.getLong("position_NIVUK_1", -1))
        assertEquals(25_000L, preferences.getLong("position_NIV_1", -1))
    }

    @Test fun rewindAndForwardMoveFifteenSecondsWithoutChangingChapterOrPauseState() {
        session.selectChapter(2, "NIV", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.pause()
        session.seekTo(25_000)
        session.rewindFifteenSeconds()
        assertEquals(10_000, session.snapshot.positionMs)
        assertFalse(session.snapshot.isPlaying)
        assertEquals(2, session.snapshot.currentOrder)
        session.rewindFifteenSeconds()
        assertEquals(0, session.snapshot.positionMs)

        session.seekTo(20_000)
        session.forwardFifteenSeconds()
        assertEquals(35_000, session.snapshot.positionMs)
        assertFalse(session.snapshot.playWhenReady)
        session.seekTo(55_000)
        session.forwardFifteenSeconds()
        assertEquals(60_000, session.snapshot.positionMs)

        session.resume()
        session.seekTo(25_000)
        session.rewindFifteenSeconds()
        assertEquals(10_000, session.snapshot.positionMs)
        assertTrue(session.snapshot.isPlaying)
    }

    @Test fun timerExpiryReplaceCancelRebootAndRestartBehaveSafely() {
        host.defaultDurationMs = 600_000
        session.selectChapter(1, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.setSleepMinutes(1)
        assertEquals("1 ph", session.snapshot.sleep.countdown(context, host.nowMs))
        host.advanceMs(60_000L, session)
        assertFalse(session.snapshot.isPlaying)
        assertFalse(session.snapshot.playWhenReady)
        assertEquals(0L, session.snapshot.sleep.deadlineElapsedMs)
        assertFalse(preferences.getBoolean("wasPlaying", true))

        session.resume()
        session.setSleepMinutes(15)
        session.setSleepMinutes(480)
        assertEquals(480, session.snapshot.sleep.minutes)
        assertEquals("480 ph", session.snapshot.sleep.countdown(context, host.nowMs))
        session.setSleepMinutes(0)
        assertFalse(session.snapshot.sleep.isActive(host.nowMs))
        assertTrue(session.snapshot.isPlaying)

        // Reboot invalidates saved timer.
        session.setSleepMinutes(15)
        host.boot = 123
        session.restoreSleepState()
        assertFalse(session.snapshot.sleep.isActive(host.nowMs))

        // Expired saved timer never restarts audio after process/host recreation.
        session.setSleepMinutes(1)
        preferences.edit()
            .putLong("sleepDeadlineElapsed", host.nowMs - 1)
            .putBoolean("wasPlaying", true)
            .commit()
        session.close()
        host = FakePlaybackHost().apply { nowMs = host.nowMs; boot = 123 }
        session = createSession(attachHost = true)
        session.onHostRestartedWithoutIntent()
        assertFalse(session.snapshot.playWhenReady)
        assertNull(host.currentPlayer)
        assertTrue(host.stoppedByIdle)
    }

    @Test fun checkpointsThrottleWhilePlayingAndSaveImmediatelyOnPause() {
        session.selectChapter(1, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        host.advanceMs(10_000L, session)
        session.onProgressTick()
        assertEquals(0L, preferences.getLong("position_1", -1))

        host.advanceMs(5_000L, session)
        session.onProgressTick()
        val checkpoint = preferences.getLong("position_1", -1)
        assertTrue(checkpoint >= 15_000L)

        host.advanceMs(2_000L, session)
        session.pause()
        assertEquals(17_000L, preferences.getLong("position_1", -1))
    }

    @Test fun progressEstimationRespectsSpeedDurationPauseAndBuffering() {
        session.selectChapter(1, "NIV", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.setSpeed(1.5f)
        session.seekTo(1_000)
        assertEquals(4_000, session.snapshot.displayPositionMs(host.nowMs + 2_000L))
        assertEquals(60_000, session.snapshot.displayPositionMs(host.nowMs + 60_000L))

        host.currentPlayer!!.triggerBuffering(true)
        assertTrue(session.snapshot.buffering)
        assertEquals(0L, session.snapshot.positionUpdatedElapsedMs)
        assertEquals(session.snapshot.positionMs, session.snapshot.displayPositionMs(host.nowMs + 5_000L))

        host.currentPlayer!!.triggerBuffering(false)
        assertFalse(session.snapshot.buffering)
        assertTrue(session.snapshot.positionUpdatedElapsedMs > 0L)

        session.pause()
        val pausedPos = session.snapshot.displayPositionMs(host.nowMs + 5_000L)
        assertEquals(session.snapshot.positionMs, pausedPos)
    }

    @Test fun minuteDisplayRoundsUpAndSchedulesExactNextBoundary() {
        session.setSleepMinutes(480)
        assertEquals(480L, session.snapshot.sleep.remainingMinutes(host.nowMs))
        assertEquals(60_000L, session.snapshot.sleep.nextDisplayDelayMs(host.nowMs))
        host.nowMs += 20_000L
        assertEquals(480L, session.snapshot.sleep.remainingMinutes(host.nowMs))
        assertEquals(40_000L, session.snapshot.sleep.nextDisplayDelayMs(host.nowMs))
        host.nowMs += 40_000L
        assertEquals(479L, session.snapshot.sleep.remainingMinutes(host.nowMs))
        UiLanguage.set(context, true)
        assertEquals("479 min", session.snapshot.sleep.countdown(context, host.nowMs))
    }

    @Test fun loopCompletionWrapsManualOutsideDisablesAndHostRestartResumesSequence() {
        session.selectChapter(3, "VIE1925", autoPlay = false)
        loops.save("VIE1925", PlaybackLoopSelection(true, listOf(3, 1, 2)))
        session.selectChapter(3, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()

        for (expected in listOf(1, 2, 3)) {
            host.currentPlayer!!.completePlayback()
            assertEquals(expected, session.snapshot.currentOrder)
            assertEquals(0, session.snapshot.positionMs)
            assertTrue(session.snapshot.playWhenReady)
            host.currentPlayer!!.completePrepare()
        }
        assertEquals(0L, preferences.getLong("position_2", -1))

        // Manual chapter inside loop keeps loop enabled; outside disables it.
        session.selectChapter(1, "VIE1925", autoPlay = false)
        assertTrue(loops.load("VIE1925").enabled)
        session.selectChapter(10, "VIE1925", autoPlay = false)
        assertFalse(loops.load("VIE1925").enabled)
        assertEquals(listOf(3, 1, 2), loops.load("VIE1925").orders)

        // NIVUK loop survives host recreation.
        session.selectChapter(3, "NIVUK", autoPlay = false)
        loops.save("NIVUK", PlaybackLoopSelection(true, listOf(3, 1)))
        session.selectChapter(3, "NIVUK", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.close()
        host = FakePlaybackHost()
        session = createSession(attachHost = true)
        session.onHostRestartedWithoutIntent()
        host.currentPlayer!!.completePrepare()
        assertEquals("NIVUK", session.snapshot.audioVersion)
        assertTrue(session.snapshot.isPlaying)
        session.playRelative(1)
        assertEquals(1, session.snapshot.currentOrder)
    }

    @Test fun endOfChapterTimerStopsLoopMarksChapterReadAndClearsOnReboot() {
        loops.save("VIE1925", PlaybackLoopSelection(true, listOf(1, 2)))
        session.selectChapter(1, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.setSleepMinutes(PlaybackSession.SLEEP_END_OF_CHAPTER)
        assertTrue(session.snapshot.sleep.endOfChapter)
        assertTrue(session.snapshot.sleep.isActive(host.nowMs))

        host.currentPlayer!!.completePlayback()
        assertEquals(1, session.snapshot.currentOrder)
        assertFalse(session.snapshot.isPlaying)
        assertFalse(session.snapshot.playWhenReady)
        assertFalse(session.snapshot.sleep.endOfChapter)
        assertTrue(readerData.isRead(1))

        session.setSleepMinutes(PlaybackSession.SLEEP_END_OF_CHAPTER)
        host.boot = 456
        session.restoreSleepState()
        assertFalse(session.snapshot.sleep.endOfChapter)
        assertFalse(session.snapshot.sleep.isActive(host.nowMs))
    }

    @Test fun endOfBookTimerContinuesWithinBookStopsAtBookEndAndClearsOnReboot() {
        // Genesis has 50 chapters (orders 1..50); Exodus starts at order 51.
        session.selectChapter(49, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.setSleepMinutes(PlaybackSession.SLEEP_END_OF_BOOK)
        assertTrue(session.snapshot.sleep.endOfBook)
        assertFalse(session.snapshot.sleep.endOfChapter)
        assertEquals("Hết sách", session.snapshot.sleep.shortLabel(context, host.nowMs))

        // Completing Genesis 49 continues into Genesis 50 with End-of-book still active.
        host.currentPlayer!!.completePlayback()
        assertEquals(50, session.snapshot.currentOrder)
        assertTrue(session.snapshot.playWhenReady)
        assertTrue(session.snapshot.sleep.endOfBook)
        host.currentPlayer!!.completePrepare()

        // Even with a same-book loop enabled, reaching Genesis 50 stops at end of book.
        loops.save("VIE1925", PlaybackLoopSelection(true, listOf(49, 50)))
        host.currentPlayer!!.completePlayback()
        assertEquals(50, session.snapshot.currentOrder)
        assertFalse(session.snapshot.isPlaying)
        assertFalse(session.snapshot.playWhenReady)
        assertFalse(session.snapshot.sleep.endOfBook)
        assertTrue(readerData.isRead(50))

        // Cross-book loop stops before jumping into another book.
        loops.save("VIE1925", PlaybackLoopSelection(true, listOf(1, 51)))
        session.selectChapter(1, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        session.setSleepMinutes(PlaybackSession.SLEEP_END_OF_BOOK)
        host.currentPlayer!!.completePlayback()
        assertEquals(1, session.snapshot.currentOrder)
        assertFalse(session.snapshot.isPlaying)
        assertFalse(session.snapshot.sleep.endOfBook)

        // Reboot invalidates End-of-book sleep state.
        session.setSleepMinutes(PlaybackSession.SLEEP_END_OF_BOOK)
        host.boot = 789
        session.restoreSleepState()
        assertFalse(session.snapshot.sleep.endOfBook)
        assertFalse(session.snapshot.sleep.isActive(host.nowMs))
    }

    @Test fun backgroundAudioTracksListeningTimeOnlyWhenScreenIsHidden() {
        // While screen is visible, MainActivity owns reading time — PlaybackSession must not double-count.
        session.setScreenVisible(true)
        session.selectChapter(1, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        host.advanceMs(120_000L, session)
        session.pause()
        assertEquals(0L, readerData.totalReadingSeconds())

        // With screen hidden, background audio listening accrues cleanly per book.
        session.resume()
        session.setScreenVisible(false)
        host.advanceMs(120_000L, session)
        session.pause()
        assertEquals(120L, readerData.totalReadingSeconds())
        assertEquals(120L, readerData.bookReadingSeconds("GEN"))

        // Returning to foreground flushes accumulated background time immediately.
        session.selectChapter(51, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        host.advanceMs(90_000L, session)
        session.setScreenVisible(true)
        assertEquals(90L, readerData.bookReadingSeconds("EXO"))
        assertEquals(210L, readerData.totalReadingSeconds())

        // Errors while screen is hidden flush cleanly and stop counting.
        session.setScreenVisible(false)
        host.advanceMs(30_000L, session)
        host.currentPlayer!!.triggerError()
        assertEquals(120L, readerData.bookReadingSeconds("EXO"))
        host.advanceMs(600_000L, session)
        session.setScreenVisible(true)
        assertEquals(120L, readerData.bookReadingSeconds("EXO"))
    }

    @Test fun audioFocusInterruptionsAndBecomingNoisyPreserveManualPauseIntent() {
        session.selectChapter(1, "VIE1925", autoPlay = true)
        host.currentPlayer!!.completePrepare()
        host.advanceMs(5_000L, session)

        // Transient loss pauses and resumes on GAIN.
        session.onAudioFocusChange(AudioFocusChange.LOSS_TRANSIENT)
        assertFalse(session.snapshot.isPlaying)
        assertEquals(5_000L, preferences.getLong("position_1", -1))
        session.onAudioFocusChange(AudioFocusChange.GAIN)
        assertTrue(session.snapshot.isPlaying)

        // Manual pause during transient loss blocks automatic resume.
        session.onAudioFocusChange(AudioFocusChange.LOSS_TRANSIENT)
        session.pause()
        session.onAudioFocusChange(AudioFocusChange.GAIN)
        assertFalse(session.snapshot.isPlaying)

        // Ducking lowers and restores volume without pausing.
        session.resume()
        session.onAudioFocusChange(AudioFocusChange.LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0.25f, host.currentPlayer!!.appliedVolume, 0.001f)
        assertTrue(session.snapshot.isPlaying)
        session.onAudioFocusChange(AudioFocusChange.GAIN)
        assertEquals(1.0f, host.currentPlayer!!.appliedVolume, 0.001f)

        // Permanent loss and becoming noisy do not auto-resume.
        session.onAudioFocusChange(AudioFocusChange.LOSS)
        session.onAudioFocusChange(AudioFocusChange.GAIN)
        assertFalse(session.snapshot.isPlaying)

        session.resume()
        session.onAudioBecomingNoisy()
        assertFalse(session.snapshot.isPlaying)
    }

    @Test fun detachedSessionRequestsHostOnlyWhenPlaybackStarts() {
        session.close()
        host = FakePlaybackHost()
        session = createSession(attachHost = false)
        session.selectChapter(2, "VIE1925", autoPlay = false)
        assertEquals(0, host.hostStartRequests)
        assertEquals(2, session.snapshot.currentOrder)

        session.togglePlayPause()
        assertEquals(1, host.hostStartRequests)
        assertTrue(session.snapshot.playWhenReady)

        // Pausing before host attaches prevents delayed autoplay.
        session.pause()
        session.attachHost(host)
        session.onHostStartedWithSync()
        assertNull(host.currentPlayer)
        assertTrue(host.stoppedByIdle)
    }
}
