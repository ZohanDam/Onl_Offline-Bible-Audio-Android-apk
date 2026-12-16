package com.zohan.nghekinhthanh1925

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import java.io.Closeable
import java.util.concurrent.CopyOnWriteArraySet

enum class AudioFocusChange {
    LOSS,
    LOSS_TRANSIENT,
    LOSS_TRANSIENT_CAN_DUCK,
    GAIN
}

data class SleepTimerState(
    val deadlineElapsedMs: Long = 0L,
    val minutes: Int = 0,
    val endOfChapter: Boolean = false,
    val endOfBook: Boolean = false
) {
    fun remainingMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long =
        if (deadlineElapsedMs > 0L) (deadlineElapsedMs - nowElapsedMs).coerceAtLeast(0L) else 0L

    fun isActive(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean =
        endOfChapter || endOfBook || remainingMs(nowElapsedMs) > 0L

    fun remainingMinutes(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long =
        (remainingMs(nowElapsedMs) + 59_999L) / 60_000L

    fun nextDisplayDelayMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val remaining = remainingMs(nowElapsedMs)
        return if (remaining == 0L) 60_000L else ((remaining - 1L) % 60_000L) + 1L
    }

    fun countdown(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): String {
        if (endOfBook) return UiLanguage.text(context, "Hết sách", "End of book")
        if (endOfChapter) return UiLanguage.text(context, "Hết chương", "End of ch.")
        val remaining = remainingMinutes(nowElapsedMs)
        return UiLanguage.text(context, "$remaining ph", "$remaining min")
    }

    fun shortLabel(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()): String {
        if (endOfBook) return UiLanguage.text(context, "Hết sách", "End bk.")
        if (endOfChapter) return UiLanguage.text(context, "Hết ch.", "End ch.")
        return countdown(context, nowElapsedMs)
    }
}

data class PlaybackSnapshot(
    val chapter: BibleChapter? = null,
    val audioVersion: String = "VIE1925",
    val currentOrder: Int = 1,
    val playWhenReady: Boolean = false,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Int = 0,
    val positionUpdatedElapsedMs: Long = 0L,
    val durationMs: Int = 0,
    val speed: Float = 1.0f,
    val sleep: SleepTimerState = SleepTimerState()
) {
    fun displayPositionMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Int {
        if (!isPlaying || positionUpdatedElapsedMs == 0L) return positionMs
        val elapsed = (nowElapsedMs - positionUpdatedElapsedMs).coerceAtLeast(0L)
        return (positionMs.toLong() + (elapsed * speed).toLong())
            .coerceIn(0L, durationMs.coerceAtLeast(0).toLong())
            .toInt()
    }
}

interface PlaybackPlayer {
    val currentPositionMs: Int
    val durationMs: Int
    val isPlaying: Boolean
    fun start()
    fun pause()
    fun seekTo(positionMs: Int)
    fun setSpeed(speed: Float)
    fun setVolume(volume: Float)
    fun release()
}

interface PlaybackPlayerCallbacks {
    fun onPrepared(player: PlaybackPlayer)
    fun onSeekComplete(player: PlaybackPlayer)
    fun onBufferingChanged(player: PlaybackPlayer, buffering: Boolean)
    fun onCompletion(player: PlaybackPlayer)
    fun onError(player: PlaybackPlayer)
}

interface PlaybackHost {
    fun elapsedRealtimeMs(): Long
    fun bootCount(): Int
    fun openPlayer(source: String, callbacks: PlaybackPlayerCallbacks): PlaybackPlayer
    fun requestAudioFocus(): Boolean
    fun abandonAudioFocus()
    fun ensureForeground()
    fun leaveForeground(removeNotification: Boolean)
    fun syncPresentation(snapshot: PlaybackSnapshot, updateNotification: Boolean)
    fun scheduleProgressTick(delayMs: Long)
    fun cancelProgressTick()
    fun scheduleSleepExpiry(delayMs: Long)
    fun cancelSleepExpiry()
    fun showMessage(vietnamese: String, english: String, longDuration: Boolean = false)
    fun stopHostIfIdle()
}

class PlaybackSession(
    private val repository: BibleRepository,
    private val downloads: AudioDownloadStore,
    private val loops: PlaybackLoopStore,
    private val readerData: ReaderDataStore,
    private val preferences: SharedPreferences,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val bootCountProvider: () -> Int = { 0 },
    private val onRequestHostStart: () -> Unit = {},
    initialHost: PlaybackHost? = null
) : Closeable {
    private val listeners = CopyOnWriteArraySet<(PlaybackSnapshot) -> Unit>()
    private var host: PlaybackHost? = initialHost
    private var chapters: List<BibleChapter> = emptyList()
    private var activePlayer: PlaybackPlayer? = null
    private var prepared = false
    private var buffering = false
    private var resumeAfterFocusGain = false
    private var playbackGeneration = 0
    private var lastPositionSaveElapsedMs = 0L
    private var pendingStartFromBeginning = false
    private var screenVisible = false
    private var backgroundListenStartMs = 0L
    private var backgroundListenBookCode: String? = null

    @Volatile
    var snapshot: PlaybackSnapshot = PlaybackSnapshot()
        private set

    init {
        restoreFromPreferences()
        if (host != null && !checkSleepExpiry()) {
            scheduleSleepCheck()
        }
    }

    fun addListener(listener: (PlaybackSnapshot) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (PlaybackSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    fun setScreenVisible(visible: Boolean) {
        if (screenVisible == visible) return
        if (visible) {
            flushBackgroundListenTime()
            screenVisible = true
        } else {
            screenVisible = false
            updateBackgroundListenTracker()
        }
    }

    fun attachHost(newHost: PlaybackHost) {
        host = newHost
        if (checkSleepExpiry()) {
            newHost.syncPresentation(snapshot, updateNotification = true)
            return
        }
        scheduleSleepCheck()
        if (snapshot.playWhenReady && activePlayer == null) {
            startPlayerForCurrentChapter(pendingStartFromBeginning)
        } else {
            newHost.syncPresentation(snapshot, updateNotification = true)
        }
    }

    fun detachHost(leavingHost: PlaybackHost) {
        if (host !== leavingHost) return
        flushBackgroundListenTime()
        savePlaybackPosition(force = true)
        leavingHost.cancelProgressTick()
        leavingHost.cancelSleepExpiry()
        playbackGeneration += 1
        releasePlayer()
        leavingHost.abandonAudioFocus()
        host = null
        snapshot = snapshot.copy(
            playWhenReady = false,
            isPlaying = false,
            buffering = false,
            positionUpdatedElapsedMs = 0L
        )
        notifyListeners()
    }

    fun onHostStartedWithSync() {
        checkSleepExpiry()
        val currentHost = host ?: return
        if (snapshot.playWhenReady && activePlayer == null) {
            startPlayerForCurrentChapter(pendingStartFromBeginning)
        } else if (!snapshot.playWhenReady && activePlayer == null) {
            currentHost.stopHostIfIdle()
        }
    }

    fun onHostRestartedWithoutIntent() {
        restoreSleepState()
        if (checkSleepExpiry()) {
            host?.stopHostIfIdle()
            return
        }
        if (preferences.getBoolean(KEY_WAS_PLAYING, false)) {
            resume()
        } else {
            host?.stopHostIfIdle()
        }
    }

    fun selectChapter(
        order: Int,
        audioVersion: String = snapshot.audioVersion,
        autoPlay: Boolean = snapshot.playWhenReady || snapshot.isPlaying,
        startFromBeginning: Boolean = true
    ) {
        loops.onManualSelection(snapshot.chapter?.audioVersion ?: snapshot.audioVersion, audioVersion, order)
        playOrderInternal(order, audioVersion, autoPlay, startFromBeginning)
    }

    fun togglePlayPause() {
        if (snapshot.playWhenReady || snapshot.isPlaying) pause() else resume()
    }

    fun resume() {
        if (checkSleepExpiry()) return
        resumeAfterFocusGain = false
        val player = activePlayer
        if (player == null) {
            val order = snapshot.chapter?.globalOrder ?: preferences.getInt(KEY_LAST_ORDER, 1)
            val loop = loops.load(snapshot.audioVersion)
            val target = if (loop.enabled && order !in loop.orders) loop.orders.first() else order
            playOrderInternal(
                order = target,
                audioVersion = snapshot.audioVersion,
                autoPlay = true,
                startFromBeginning = target != order
            )
            return
        }
        snapshot = snapshot.copy(playWhenReady = true)
        persistWasPlaying(true)
        if (!prepared) {
            publish(syncSession = true, updateNotification = true)
            return
        }
        val currentHost = host ?: run {
            publish(syncSession = false, updateNotification = false)
            onRequestHostStart()
            return
        }
        try {
            currentHost.ensureForeground()
            if (!currentHost.requestAudioFocus()) {
                snapshot = snapshot.copy(playWhenReady = false)
                persistWasPlaying(false)
                publish(syncSession = true, updateNotification = true)
                return
            }
            player.start()
            applySpeedIfPlaying(player)
            syncFromPlayer(syncSession = true, updateNotification = true)
            startProgressTicker()
        } catch (_: IllegalStateException) {
            snapshot.chapter?.let(::handlePlaybackError)
        }
    }

    fun pause() {
        resumeAfterFocusGain = false
        host?.cancelProgressTick()
        snapshot = snapshot.copy(playWhenReady = false)
        persistWasPlaying(false)
        try {
            if (prepared) activePlayer?.pause()
            host?.abandonAudioFocus()
            savePlaybackPosition(force = true)
            syncFromPlayer(syncSession = true, updateNotification = true)
        } catch (_: IllegalStateException) {
            snapshot.chapter?.let(::handlePlaybackError)
        }
    }

    fun stop() {
        pause()
        persistWasPlaying(false)
        host?.leaveForeground(removeNotification = false)
    }

    fun playRelative(
        offset: Int,
        autoPlay: Boolean = snapshot.playWhenReady || snapshot.isPlaying
    ) {
        val order = snapshot.chapter?.globalOrder ?: preferences.getInt(KEY_LAST_ORDER, 1)
        val target = loops.load(snapshot.audioVersion).relativeOrder(order, offset) ?: order + offset
        ensureChaptersLoaded(snapshot.audioVersion)
        chapters.firstOrNull { it.globalOrder == target }?.let {
            playOrderInternal(it.globalOrder, snapshot.audioVersion, autoPlay, startFromBeginning = true)
        }
    }

    fun playPrevious() {
        val player = activePlayer
        try {
            if (player != null && prepared && player.currentPositionMs > PREVIOUS_RESTART_THRESHOLD_MS) {
                seekTo(0)
                return
            }
        } catch (_: IllegalStateException) {
        }
        playRelative(-1)
    }

    fun seekTo(positionMs: Int) {
        if (!prepared) return
        try {
            activePlayer?.let { player ->
                val clamped = positionMs.coerceIn(0, player.durationMs.coerceAtLeast(0))
                player.seekTo(clamped)
            }
            syncFromPlayer(syncSession = true, updateNotification = false)
        } catch (_: IllegalStateException) {
        }
    }

    fun rewindFifteenSeconds() {
        if (!prepared) return
        try {
            activePlayer?.let { seekTo((it.currentPositionMs - SKIP_STEP_MS).coerceAtLeast(0)) }
        } catch (_: IllegalStateException) {
        }
    }

    fun forwardFifteenSeconds() {
        if (!prepared) return
        try {
            activePlayer?.let { seekTo((it.currentPositionMs + SKIP_STEP_MS).coerceAtMost(it.durationMs.coerceAtLeast(0))) }
        } catch (_: IllegalStateException) {
        }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        preferences.edit().putFloat(KEY_SPEED, clamped).apply()
        snapshot = snapshot.copy(speed = clamped)
        activePlayer?.let(::applySpeedIfPlaying)
        syncFromPlayer(syncSession = true, updateNotification = true)
    }

    fun setSleepMinutes(minutes: Int) {
        if (minutes == SLEEP_END_OF_CHAPTER || minutes == SLEEP_END_OF_BOOK) {
            val isBook = minutes == SLEEP_END_OF_BOOK
            val sleep = SleepTimerState(
                deadlineElapsedMs = 0L,
                minutes = minutes,
                endOfChapter = !isBook,
                endOfBook = isBook
            )
            preferences.edit()
                .remove(KEY_SLEEP_DEADLINE)
                .putInt(KEY_SLEEP_MINUTES, minutes)
                .putBoolean(KEY_SLEEP_END_OF_CHAPTER, !isBook)
                .putBoolean(KEY_SLEEP_END_OF_BOOK, isBook)
                .putInt(KEY_SLEEP_BOOT, currentBootCount())
                .apply()
            host?.cancelSleepExpiry()
            snapshot = snapshot.copy(sleep = sleep)
            notifyListeners()
            return
        }
        val duration = minutes.coerceIn(0, MAX_SLEEP_MINUTES)
        if (duration == 0) {
            clearSleepState()
            notifyListeners()
            return
        }
        val deadline = currentElapsedMs() + duration * 60_000L
        val sleep = SleepTimerState(deadlineElapsedMs = deadline, minutes = duration, endOfChapter = false, endOfBook = false)
        preferences.edit()
            .putLong(KEY_SLEEP_DEADLINE, deadline)
            .putInt(KEY_SLEEP_MINUTES, duration)
            .putBoolean(KEY_SLEEP_END_OF_CHAPTER, false)
            .putBoolean(KEY_SLEEP_END_OF_BOOK, false)
            .putInt(KEY_SLEEP_BOOT, currentBootCount())
            .apply()
        snapshot = snapshot.copy(sleep = sleep)
        scheduleSleepCheck()
        notifyListeners()
    }

    fun checkSleepExpiry(): Boolean {
        val sleep = snapshot.sleep
        if (sleep.deadlineElapsedMs == 0L || sleep.remainingMs(currentElapsedMs()) > 0L) return false
        clearSleepState()
        pause()
        host?.showMessage("Đã hết giờ nghe.", "Sleep timer finished.")
        return true
    }

    fun restoreSleepState() {
        val deadline = preferences.getLong(KEY_SLEEP_DEADLINE, 0L)
        val endOfChapter = preferences.getBoolean(KEY_SLEEP_END_OF_CHAPTER, false)
        val endOfBook = preferences.getBoolean(KEY_SLEEP_END_OF_BOOK, false)
        if ((deadline > 0L || endOfChapter || endOfBook) && preferences.getInt(KEY_SLEEP_BOOT, -1) != currentBootCount()) {
            clearSleepState()
            persistWasPlaying(false)
            notifyListeners()
            return
        }
        val effectiveEndOfBook = endOfBook && deadline == 0L
        val effectiveEndOfChapter = !effectiveEndOfBook && endOfChapter && deadline == 0L
        val minutes = when {
            effectiveEndOfBook -> SLEEP_END_OF_BOOK
            effectiveEndOfChapter -> SLEEP_END_OF_CHAPTER
            else -> preferences.getInt(KEY_SLEEP_MINUTES, 0)
        }
        snapshot = snapshot.copy(
            sleep = SleepTimerState(
                deadlineElapsedMs = deadline,
                minutes = minutes,
                endOfChapter = effectiveEndOfChapter,
                endOfBook = effectiveEndOfBook
            )
        )
        notifyListeners()
    }

    fun onProgressTick() {
        if (checkSleepExpiry()) return
        syncFromPlayer(syncSession = false, updateNotification = false)
        savePlaybackPosition(force = false)
        if (snapshot.isPlaying) {
            host?.scheduleProgressTick(PROGRESS_INTERVAL_MS)
        }
    }

    fun onSleepExpiryTick() {
        if (!checkSleepExpiry()) scheduleSleepCheck()
    }

    fun onAudioBecomingNoisy() {
        pause()
    }

    fun onAudioFocusChange(change: AudioFocusChange) {
        when (change) {
            AudioFocusChange.LOSS -> {
                resumeAfterFocusGain = false
                pauseForFocusLoss()
            }
            AudioFocusChange.LOSS_TRANSIENT -> {
                resumeAfterFocusGain = snapshot.playWhenReady || snapshot.isPlaying
                pauseForFocusLoss()
            }
            AudioFocusChange.LOSS_TRANSIENT_CAN_DUCK -> {
                try {
                    activePlayer?.setVolume(0.25f)
                } catch (_: IllegalStateException) {
                }
            }
            AudioFocusChange.GAIN -> {
                try {
                    activePlayer?.setVolume(1f)
                } catch (_: IllegalStateException) {
                }
                if (resumeAfterFocusGain) {
                    resumeAfterFocusGain = false
                    resume()
                }
            }
        }
    }

    override fun close() {
        host?.let(::detachHost)
        listeners.clear()
        repository.close()
    }

    private fun restoreFromPreferences() {
        val audioVersion = preferences.getString(KEY_AUDIO_VERSION, "VIE1925") ?: "VIE1925"
        ensureChaptersLoaded(audioVersion)
        val order = preferences.getInt(KEY_LAST_ORDER, 1)
        val chapter = chapters.firstOrNull { it.globalOrder == order } ?: chapters.firstOrNull()
        val speed = preferences.getFloat(KEY_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
        snapshot = PlaybackSnapshot(
            chapter = chapter,
            audioVersion = audioVersion,
            currentOrder = chapter?.globalOrder ?: order,
            speed = speed
        )
        restoreSleepState()
    }

    private fun playOrderInternal(
        order: Int,
        audioVersion: String,
        autoPlay: Boolean,
        startFromBeginning: Boolean
    ) {
        ensureChaptersLoaded(audioVersion)
        val chapter = chapters.firstOrNull { it.globalOrder == order } ?: return
        flushBackgroundListenTime()
        playbackGeneration += 1
        host?.cancelProgressTick()
        savePlaybackPosition(force = true)
        releasePlayer()
        resumeAfterFocusGain = false
        pendingStartFromBeginning = startFromBeginning

        snapshot = snapshot.copy(
            chapter = chapter,
            audioVersion = chapter.audioVersion,
            currentOrder = chapter.globalOrder,
            playWhenReady = autoPlay,
            isPlaying = false,
            buffering = false,
            positionMs = 0,
            positionUpdatedElapsedMs = 0L,
            durationMs = 0
        )

        val editor = preferences.edit()
            .putInt(KEY_LAST_ORDER, chapter.globalOrder)
            .putString(KEY_AUDIO_VERSION, chapter.audioVersion)
            .putBoolean(KEY_WAS_PLAYING, autoPlay)
        if (startFromBeginning) editor.putLong(chapter.positionKey, 0L)
        editor.apply()

        if (!autoPlay) {
            host?.abandonAudioFocus()
            publish(syncSession = true, updateNotification = true)
            return
        }

        val currentHost = host
        if (currentHost == null) {
            publish(syncSession = false, updateNotification = false)
            onRequestHostStart()
            return
        }
        notifyListeners()
        startPlayerForCurrentChapter(startFromBeginning)
    }

    private fun startPlayerForCurrentChapter(startFromBeginning: Boolean) {
        val currentHost = host ?: return
        val chapter = snapshot.chapter ?: return
        val generation = playbackGeneration
        currentHost.ensureForeground()
        val source = downloads.availableFile(chapter)?.absolutePath ?: chapter.url
        val callbacks = object : PlaybackPlayerCallbacks {
            override fun onPrepared(player: PlaybackPlayer) {
                if (generation != playbackGeneration || activePlayer !== player) {
                    try {
                        player.release()
                    } catch (_: Exception) {
                    }
                    return
                }
                try {
                    val savedPosition = if (startFromBeginning) 0 else preferences.getLong(chapter.positionKey, 0L).toInt()
                    if (savedPosition in 1 until player.durationMs) player.seekTo(savedPosition)
                    prepared = true
                    lastPositionSaveElapsedMs = currentElapsedMs()
                    if (snapshot.playWhenReady && currentHost.requestAudioFocus()) {
                        player.start()
                        applySpeedIfPlaying(player)
                    } else {
                        snapshot = snapshot.copy(playWhenReady = false)
                        persistWasPlaying(false)
                    }
                    syncFromPlayer(syncSession = true, updateNotification = true)
                    startProgressTicker()
                } catch (_: Exception) {
                    handlePlaybackError(chapter)
                }
            }

            override fun onSeekComplete(player: PlaybackPlayer) {
                if (generation != playbackGeneration || activePlayer !== player) return
                savePlaybackPosition(force = true)
                syncFromPlayer(syncSession = true, updateNotification = false)
            }

            override fun onBufferingChanged(player: PlaybackPlayer, buffering: Boolean) {
                if (generation != playbackGeneration || activePlayer !== player) return
                this@PlaybackSession.buffering = buffering
                syncFromPlayer(syncSession = true, updateNotification = true)
            }

            override fun onCompletion(player: PlaybackPlayer) {
                if (generation != playbackGeneration || activePlayer !== player || !snapshot.playWhenReady) return
                flushBackgroundListenTime()
                readerData.markRead(chapter.globalOrder, true)
                val next = loops.load(chapter.audioVersion).relativeOrder(chapter.globalOrder, 1)
                    ?: chapters.firstOrNull { it.globalOrder == chapter.globalOrder + 1 }?.globalOrder
                val nextChapter = next?.let { target -> chapters.firstOrNull { it.globalOrder == target } }
                val nextSequential = chapters.firstOrNull { it.globalOrder == chapter.globalOrder + 1 }
                val isLastChapterOfBook = nextSequential == null || nextSequential.bookCode != chapter.bookCode
                val stopForBook = snapshot.sleep.endOfBook &&
                    (isLastChapterOfBook || nextChapter == null || nextChapter.bookCode != chapter.bookCode)
                if (snapshot.sleep.endOfChapter || stopForBook) {
                    clearSleepState()
                    pause()
                    seekTo(0)
                    preferences.edit().putLong(chapter.positionKey, 0L).apply()
                    currentHost.showMessage("Đã hết giờ nghe.", "Sleep timer finished.")
                    return
                }
                if (next == null) {
                    pause()
                    seekTo(0)
                } else {
                    playOrderInternal(next, chapter.audioVersion, autoPlay = true, startFromBeginning = true)
                }
                // playOrderInternal saves the previous player's position before releasing it.
                preferences.edit().putLong(chapter.positionKey, 0L).apply()
            }

            override fun onError(player: PlaybackPlayer) {
                if (generation != playbackGeneration || activePlayer !== player) return
                handlePlaybackError(chapter)
            }
        }
        try {
            activePlayer = currentHost.openPlayer(source, callbacks)
        } catch (_: Exception) {
            handlePlaybackError(chapter)
        }
    }

    private fun handlePlaybackError(chapter: BibleChapter) {
        flushBackgroundListenTime()
        snapshot = snapshot.copy(
            playWhenReady = false,
            isPlaying = false,
            buffering = false,
            positionUpdatedElapsedMs = 0L
        )
        persistWasPlaying(false)
        releasePlayer()
        host?.leaveForeground(removeNotification = true)
        host?.showMessage(
            "Không thể phát ${chapter.bookName} ${chapter.chapter}.",
            "Could not play ${chapter.bookName} ${chapter.chapter}.",
            longDuration = true
        )
        publish(syncSession = true, updateNotification = true)
    }

    private fun pauseForFocusLoss() {
        host?.cancelProgressTick()
        snapshot = snapshot.copy(playWhenReady = false)
        persistWasPlaying(false)
        try {
            if (prepared) activePlayer?.pause()
            savePlaybackPosition(force = true)
            syncFromPlayer(syncSession = true, updateNotification = true)
        } catch (_: IllegalStateException) {
        }
    }

    private fun savePlaybackPosition(force: Boolean) {
        val chapter = snapshot.chapter ?: return
        val player = activePlayer ?: return
        if (!prepared) return
        val now = currentElapsedMs()
        if (!force && now - lastPositionSaveElapsedMs < POSITION_SAVE_INTERVAL_MS) return
        try {
            if (player.durationMs > 0) {
                preferences.edit().putLong(chapter.positionKey, player.currentPositionMs.toLong()).apply()
                lastPositionSaveElapsedMs = now
            }
        } catch (_: IllegalStateException) {
        }
    }

    private fun applySpeedIfPlaying(player: PlaybackPlayer) {
        try {
            // Setting playbackParams can start MediaPlayer; never apply it while paused.
            if (!prepared || !snapshot.playWhenReady || !player.isPlaying) return
            player.setSpeed(snapshot.speed)
        } catch (_: Exception) {
        }
    }

    private fun syncFromPlayer(syncSession: Boolean, updateNotification: Boolean) {
        val player = activePlayer
        val order = snapshot.chapter?.globalOrder ?: preferences.getInt(KEY_LAST_ORDER, 1)
        var playing = false
        var position = 0
        var duration = 0
        try {
            playing = prepared && player?.isPlaying == true
            position = if (prepared) player?.currentPositionMs ?: 0 else 0
            duration = if (prepared) player?.durationMs?.takeIf { it > 0 } ?: 0 else 0
        } catch (_: IllegalStateException) {
        }
        val updatedAt = if (buffering) 0L else currentElapsedMs()
        snapshot = snapshot.copy(
            currentOrder = order,
            isPlaying = playing,
            buffering = buffering,
            positionMs = position,
            positionUpdatedElapsedMs = updatedAt,
            durationMs = duration
        )
        persistWasPlaying(snapshot.playWhenReady)
        updateBackgroundListenTracker()
        publish(syncSession = syncSession, updateNotification = updateNotification)
    }

    private fun updateBackgroundListenTracker() {
        val currentBook = snapshot.chapter?.bookCode
        if (!screenVisible && snapshot.isPlaying && !snapshot.buffering && currentBook != null) {
            if (backgroundListenStartMs == 0L) {
                backgroundListenStartMs = currentElapsedMs()
                backgroundListenBookCode = currentBook
            } else if (backgroundListenBookCode != currentBook) {
                flushBackgroundListenTime()
                backgroundListenStartMs = currentElapsedMs()
                backgroundListenBookCode = currentBook
            }
        } else {
            flushBackgroundListenTime()
        }
    }

    private fun flushBackgroundListenTime() {
        val start = backgroundListenStartMs
        val book = backgroundListenBookCode
        backgroundListenStartMs = 0L
        backgroundListenBookCode = null
        if (start <= 0L || book.isNullOrBlank()) return
        val elapsedSec = ((currentElapsedMs() - start) / 1_000L).coerceIn(0L, MAX_LISTEN_CHUNK_SECONDS)
        if (elapsedSec >= MIN_TRACKED_SECONDS) {
            readerData.recordReadingSeconds(book, elapsedSec)
        }
    }

    private fun publish(syncSession: Boolean, updateNotification: Boolean) {
        if (syncSession || updateNotification) {
            host?.syncPresentation(snapshot, updateNotification = updateNotification)
        }
        notifyListeners()
    }

    private fun notifyListeners() {
        val current = snapshot
        listeners.forEach { it(current) }
    }

    private fun startProgressTicker() {
        val currentHost = host ?: return
        currentHost.cancelProgressTick()
        onProgressTick()
    }

    private fun scheduleSleepCheck() {
        val currentHost = host ?: return
        currentHost.cancelSleepExpiry()
        val remaining = snapshot.sleep.remainingMs(currentElapsedMs())
        if (snapshot.sleep.deadlineElapsedMs == 0L) return
        currentHost.scheduleSleepExpiry(remaining)
    }

    private fun clearSleepState() {
        host?.cancelSleepExpiry()
        snapshot = snapshot.copy(sleep = SleepTimerState())
        preferences.edit()
            .remove(KEY_SLEEP_DEADLINE)
            .remove(KEY_SLEEP_MINUTES)
            .remove(KEY_SLEEP_END_OF_CHAPTER)
            .remove(KEY_SLEEP_END_OF_BOOK)
            .remove(KEY_SLEEP_BOOT)
            .apply()
    }

    private fun releasePlayer() {
        prepared = false
        buffering = false
        try {
            activePlayer?.release()
        } catch (_: Exception) {
        }
        activePlayer = null
    }

    private fun ensureChaptersLoaded(audioVersion: String) {
        if (chapters.firstOrNull()?.audioVersion != audioVersion) {
            chapters = repository.chapters(audioVersion)
        }
    }

    private fun persistWasPlaying(wasPlaying: Boolean) {
        if (preferences.getBoolean(KEY_WAS_PLAYING, false) != wasPlaying) {
            preferences.edit().putBoolean(KEY_WAS_PLAYING, wasPlaying).apply()
        }
    }

    private fun currentElapsedMs(): Long = host?.elapsedRealtimeMs() ?: clock()
    private fun currentBootCount(): Int = host?.bootCount() ?: bootCountProvider()

    companion object {
        const val SLEEP_END_OF_CHAPTER = -1
        const val SLEEP_END_OF_BOOK = -2
        const val STATE_PREFERENCES = "state"
        const val KEY_LAST_ORDER = "lastOrder"
        const val KEY_AUDIO_VERSION = "audioVersion"
        const val KEY_SPEED = "speed"
        const val KEY_WAS_PLAYING = "wasPlaying"
        private const val KEY_SLEEP_DEADLINE = "sleepDeadlineElapsed"
        private const val KEY_SLEEP_MINUTES = "sleepMinutes"
        private const val KEY_SLEEP_END_OF_CHAPTER = "sleepEndOfChapter"
        private const val KEY_SLEEP_END_OF_BOOK = "sleepEndOfBook"
        private const val KEY_SLEEP_BOOT = "sleepBoot"
        private const val MAX_SLEEP_MINUTES = 480
        private const val MIN_TRACKED_SECONDS = 3L
        private const val MAX_LISTEN_CHUNK_SECONDS = 4 * 3600L
        private const val SKIP_STEP_MS = 15_000
        private const val PREVIOUS_RESTART_THRESHOLD_MS = 5_000
        private const val PROGRESS_INTERVAL_MS = 5_000L
        private const val POSITION_SAVE_INTERVAL_MS = 15_000L

        private val SHARED_LOCK = Any()
        @Volatile
        private var sharedInstance: PlaybackSession? = null

        fun shared(context: Context): PlaybackSession {
            val appContext = context.applicationContext
            return sharedInstance ?: synchronized(SHARED_LOCK) {
                sharedInstance ?: PlaybackSession(
                    repository = BibleRepository(appContext),
                    downloads = AudioDownloadStore(appContext),
                    loops = PlaybackLoopStore(appContext),
                    readerData = ReaderDataStore(appContext),
                    preferences = appContext.getSharedPreferences(STATE_PREFERENCES, Context.MODE_PRIVATE),
                    clock = { SystemClock.elapsedRealtime() },
                    bootCountProvider = {
                        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, 0)
                    },
                    onRequestHostStart = {
                        val intent = Intent(appContext, AudioPlayerService::class.java)
                            .setAction(AudioPlayerService.ACTION_SYNC)
                        appContext.startForegroundService(intent)
                    }
                ).also { sharedInstance = it }
            }
        }

        internal fun resetForTests() {
            synchronized(SHARED_LOCK) {
                sharedInstance?.close()
                sharedInstance = null
            }
        }
    }
}
