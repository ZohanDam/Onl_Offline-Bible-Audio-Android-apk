package com.zohan.nghekinhthanh1925

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

object SleepTimer {
    const val END_OF_CHAPTER = -1

    private fun state(context: Context) = context.getSharedPreferences("state", Context.MODE_PRIVATE)
    private fun boot(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun restore(context: Context) {
        val state = state(context)
        val deadline = state.getLong("sleepDeadlineElapsed", 0)
        val endOfChapter = state.getBoolean("sleepEndOfChapter", false)
        if ((deadline > 0 || endOfChapter) && state.getInt("sleepBoot", -1) != boot(context)) {
            cancel(context)
            state.edit().putBoolean("wasPlaying", false).apply()
            return
        }
        PlaybackStateStore.sleepDeadlineElapsed = deadline
        PlaybackStateStore.sleepEndOfChapter = endOfChapter && deadline == 0L
        PlaybackStateStore.sleepMinutes = if (PlaybackStateStore.sleepEndOfChapter) END_OF_CHAPTER
            else state.getInt("sleepMinutes", 0)
    }

    fun start(context: Context, minutes: Int) {
        if (minutes == END_OF_CHAPTER) {
            startEndOfChapter(context)
            return
        }
        val duration = minutes.coerceIn(0, 480)
        if (duration == 0) {
            cancel(context)
            return
        }
        val deadline = SystemClock.elapsedRealtime() + duration * 60_000L
        PlaybackStateStore.sleepDeadlineElapsed = deadline
        PlaybackStateStore.sleepMinutes = duration
        PlaybackStateStore.sleepEndOfChapter = false
        state(context).edit()
            .putLong("sleepDeadlineElapsed", deadline)
            .putInt("sleepMinutes", duration)
            .putBoolean("sleepEndOfChapter", false)
            .putInt("sleepBoot", boot(context))
            .apply()
    }

    fun startEndOfChapter(context: Context) {
        PlaybackStateStore.sleepDeadlineElapsed = 0
        PlaybackStateStore.sleepMinutes = END_OF_CHAPTER
        PlaybackStateStore.sleepEndOfChapter = true
        state(context).edit()
            .remove("sleepDeadlineElapsed")
            .putInt("sleepMinutes", END_OF_CHAPTER)
            .putBoolean("sleepEndOfChapter", true)
            .putInt("sleepBoot", boot(context))
            .apply()
    }

    fun cancel(context: Context) {
        PlaybackStateStore.sleepDeadlineElapsed = 0
        PlaybackStateStore.sleepMinutes = 0
        PlaybackStateStore.sleepEndOfChapter = false
        state(context).edit()
            .remove("sleepDeadlineElapsed")
            .remove("sleepMinutes")
            .remove("sleepEndOfChapter")
            .remove("sleepBoot")
            .apply()
    }

    fun isEndOfChapter(): Boolean = PlaybackStateStore.sleepEndOfChapter

    fun isActive(): Boolean = remainingMs() > 0 || PlaybackStateStore.sleepEndOfChapter

    fun remainingMs(): Long = if (PlaybackStateStore.sleepDeadlineElapsed > 0) {
        (PlaybackStateStore.sleepDeadlineElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    } else 0

    fun remainingMinutes(): Long = (remainingMs() + 59_999) / 60_000

    fun countdown(context: Context): String {
        if (PlaybackStateStore.sleepEndOfChapter) {
            return UiLanguage.text(context, "Hết chương", "End of ch.")
        }
        val minutes = remainingMinutes()
        return UiLanguage.text(context, "$minutes ph", "$minutes min")
    }

    fun shortLabel(context: Context): String {
        if (PlaybackStateStore.sleepEndOfChapter) {
            return UiLanguage.text(context, "Hết ch.", "End ch.")
        }
        return countdown(context)
    }

    fun nextDisplayDelayMs(): Long {
        val remaining = remainingMs()
        if (remaining == 0L) return 60_000
        return ((remaining - 1) % 60_000) + 1
    }
}
