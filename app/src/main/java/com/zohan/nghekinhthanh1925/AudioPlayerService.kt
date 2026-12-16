package com.zohan.nghekinhthanh1925

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast

class AudioPlayerService : Service(), PlaybackHost {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var session: PlaybackSession
    private lateinit var mediaSession: MediaSession
    private lateinit var audioManager: AudioManager
    private lateinit var audioFocusRequest: AudioFocusRequest
    private var foregroundStarted = false

    private val progressTickRunnable = Runnable { session.onProgressTick() }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                session.onAudioBecomingNoisy()
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val mapped = when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> AudioFocusChange.LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> AudioFocusChange.LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> AudioFocusChange.LOSS_TRANSIENT_CAN_DUCK
            AudioManager.AUDIOFOCUS_GAIN -> AudioFocusChange.GAIN
            else -> return@OnAudioFocusChangeListener
        }
        session.onAudioFocusChange(mapped)
    }

    override fun onCreate() {
        super.onCreate()
        session = PlaybackSession.shared(applicationContext)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            .setOnAudioFocusChangeListener(audioFocusListener)
            .setWillPauseWhenDucked(false)
            .build()
        mediaSession = MediaSession(this, "NgheKinhThanh1925").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = session.resume()
                override fun onPause() = session.pause()
                override fun onSkipToNext() = session.playRelative(1)
                override fun onSkipToPrevious() = session.playPrevious()
                override fun onRewind() = session.rewindFifteenSeconds()
                override fun onFastForward() = session.forwardFifteenSeconds()
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        ACTION_REWIND_15 -> session.rewindFifteenSeconds()
                        ACTION_FORWARD_15 -> session.forwardFifteenSeconds()
                    }
                }
                override fun onSeekTo(pos: Long) = session.seekTo(pos.toInt())
                override fun onStop() = session.stop()
            })
            isActive = true
        }
        registerReceiver(
            becomingNoisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        )
        createNotificationChannel()
        session.attachHost(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            session.onHostRestartedWithoutIntent()
            return START_STICKY
        }
        when (intent.action) {
            ACTION_SYNC -> {
                if (!foregroundStarted) ensureForeground()
                session.onHostStartedWithSync()
            }
            ACTION_TOGGLE -> session.togglePlayPause()
            ACTION_PAUSE -> session.pause()
            ACTION_RESUME -> session.resume()
            ACTION_NEXT -> session.playRelative(1)
            ACTION_PREVIOUS -> session.playPrevious()
            ACTION_REWIND_15 -> session.rewindFifteenSeconds()
            ACTION_FORWARD_15 -> session.forwardFifteenSeconds()
            ACTION_STOP -> session.stop()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        session.detachHost(this)
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(becomingNoisyReceiver)
        mediaSession.release()
        super.onDestroy()
    }

    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()

    override fun bootCount(): Int =
        Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0)

    override fun openPlayer(source: String, callbacks: PlaybackPlayerCallbacks): PlaybackPlayer {
        val mediaPlayer = MediaPlayer()
        val adapter = AndroidMediaPlayerAdapter(mediaPlayer)
        try {
            mediaPlayer.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            mediaPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mediaPlayer.setDataSource(source)
            mediaPlayer.setOnPreparedListener { callbacks.onPrepared(adapter) }
            mediaPlayer.setOnSeekCompleteListener { callbacks.onSeekComplete(adapter) }
            mediaPlayer.setOnInfoListener { _, what, _ ->
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                        callbacks.onBufferingChanged(adapter, true)
                        true
                    }
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                        callbacks.onBufferingChanged(adapter, false)
                        true
                    }
                    else -> false
                }
            }
            mediaPlayer.setOnCompletionListener { callbacks.onCompletion(adapter) }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                callbacks.onError(adapter)
                true
            }
            mediaPlayer.prepareAsync()
            return adapter
        } catch (error: Exception) {
            adapter.release()
            throw error
        }
    }

    override fun requestAudioFocus(): Boolean =
        audioManager.requestAudioFocus(audioFocusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    override fun abandonAudioFocus() {
        audioManager.abandonAudioFocusRequest(audioFocusRequest)
    }

    override fun ensureForeground() {
        if (foregroundStarted) return
        startForeground(NOTIFICATION_ID, buildNotification(session.snapshot))
        foregroundStarted = true
    }

    override fun leaveForeground(removeNotification: Boolean) {
        if (!foregroundStarted) return
        stopForeground(if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
        foregroundStarted = false
    }

    override fun syncPresentation(snapshot: PlaybackSnapshot, updateNotification: Boolean) {
        updateMediaSession(snapshot)
        if (!updateNotification || !foregroundStarted) return
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
        } catch (_: SecurityException) {
        }
    }

    override fun scheduleProgressTick(delayMs: Long) {
        handler.removeCallbacks(progressTickRunnable)
        handler.postDelayed(progressTickRunnable, delayMs)
    }

    override fun cancelProgressTick() {
        handler.removeCallbacks(progressTickRunnable)
    }

    override fun scheduleSleepExpiry(delayMs: Long) {
        handler.removeCallbacksAndMessages(SLEEP_TOKEN)
        handler.postAtTime(
            { session.onSleepExpiryTick() },
            SLEEP_TOKEN,
            SystemClock.uptimeMillis() + delayMs
        )
    }

    override fun cancelSleepExpiry() {
        handler.removeCallbacksAndMessages(SLEEP_TOKEN)
    }

    override fun showMessage(vietnamese: String, english: String, longDuration: Boolean) {
        Toast.makeText(
            this,
            UiLanguage.text(this, vietnamese, english),
            if (longDuration) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        ).show()
    }

    override fun stopHostIfIdle() {
        leaveForeground(removeNotification = true)
        stopSelf()
    }

    internal fun buildNotification(snapshot: PlaybackSnapshot = session.snapshot): Notification {
        val chapter = snapshot.chapter
        val title = chapter?.let { "${it.bookName} ${it.chapter}" }
            ?: UiLanguage.text(this, "Kinh Thánh Offline", "Offline Bible")
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText("Audio ${chapter?.audioVersion ?: snapshot.audioVersion}")
            .setContentIntent(openAppIntent())
            .setOnlyAlertOnce(true)
            .addAction(notificationAction(
                R.drawable.ic_rewind_15,
                UiLanguage.text(this, "Lùi 15 giây", "Rewind 15 seconds"),
                ACTION_REWIND_15
            ))
            .addAction(notificationAction(
                if (snapshot.isPlaying) {
                    android.R.drawable.ic_media_pause
                } else {
                    android.R.drawable.ic_media_play
                },
                if (snapshot.isPlaying) UiLanguage.text(this, "Tạm dừng", "Pause") else UiLanguage.text(this, "Phát", "Play"),
                ACTION_TOGGLE
            ))
            .addAction(notificationAction(
                android.R.drawable.ic_media_next,
                UiLanguage.text(this, "Chương sau", "Next chapter"),
                ACTION_NEXT
            ))
            .addAction(notificationAction(
                R.drawable.ic_forward_15,
                UiLanguage.text(this, "Tua tới 15 giây", "Forward 15 seconds"),
                ACTION_FORWARD_15
            ))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .setOngoing(snapshot.isPlaying)
            .build()
    }

    internal fun buildMediaPlaybackState(snapshot: PlaybackSnapshot = session.snapshot): PlaybackState {
        val actions = PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP
        val state = if (snapshot.isPlaying && snapshot.buffering) {
            PlaybackState.STATE_BUFFERING
        } else if (snapshot.isPlaying) {
            PlaybackState.STATE_PLAYING
        } else {
            PlaybackState.STATE_PAUSED
        }
        return PlaybackState.Builder()
            .setActions(actions)
            // Android 13+ fills the previous slot with this custom action.
            .addCustomAction(
                ACTION_REWIND_15,
                UiLanguage.text(this, "Lùi 15 giây", "Rewind 15 seconds"),
                R.drawable.ic_rewind_15
            )
            .addCustomAction(
                ACTION_FORWARD_15,
                UiLanguage.text(this, "Tua tới 15 giây", "Forward 15 seconds"),
                R.drawable.ic_forward_15
            )
            .setState(
                state,
                snapshot.positionMs.toLong(),
                if (state == PlaybackState.STATE_PLAYING) snapshot.speed else 0f
            )
            .build()
    }

    private fun updateMediaSession(snapshot: PlaybackSnapshot) {
        val chapter = snapshot.chapter
        val title = chapter?.let { "${it.bookName} ${it.chapter}" }
            ?: UiLanguage.text(this, "Kinh Thánh Offline", "Offline Bible")
        mediaSession.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, chapter?.audioVersion ?: snapshot.audioVersion)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, snapshot.durationMs.toLong())
                .build()
        )
        mediaSession.setPlaybackState(buildMediaPlaybackState(snapshot))
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                UiLanguage.text(this, "Phát Kinh Thánh", "Bible playback"),
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    private fun notificationAction(
        iconResource: Int,
        title: String,
        action: String
    ): Notification.Action = Notification.Action.Builder(
        Icon.createWithResource(this, iconResource),
        title,
        serviceIntent(action)
    ).build()

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
        return PendingIntent.getActivity(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun serviceIntent(action: String): PendingIntent {
        val intent = Intent(this, AudioPlayerService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private class AndroidMediaPlayerAdapter(private val mediaPlayer: MediaPlayer) : PlaybackPlayer {
        override val currentPositionMs: Int get() = mediaPlayer.currentPosition
        override val durationMs: Int get() = mediaPlayer.duration
        override val isPlaying: Boolean get() = mediaPlayer.isPlaying
        override fun start() = mediaPlayer.start()
        override fun pause() = mediaPlayer.pause()
        override fun seekTo(positionMs: Int) = mediaPlayer.seekTo(positionMs)
        override fun setSpeed(speed: Float) {
            mediaPlayer.playbackParams = mediaPlayer.playbackParams.setSpeed(speed)
        }
        override fun setVolume(volume: Float) = mediaPlayer.setVolume(volume, volume)
        override fun release() {
            try {
                mediaPlayer.reset()
                mediaPlayer.release()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        const val ACTION_SYNC = "com.zohan.nghekinhthanh1925.SYNC"
        const val ACTION_TOGGLE = "com.zohan.nghekinhthanh1925.TOGGLE"
        const val ACTION_PAUSE = "com.zohan.nghekinhthanh1925.PAUSE"
        const val ACTION_RESUME = "com.zohan.nghekinhthanh1925.RESUME"
        const val ACTION_NEXT = "com.zohan.nghekinhthanh1925.NEXT"
        const val ACTION_PREVIOUS = "com.zohan.nghekinhthanh1925.PREVIOUS"
        const val ACTION_REWIND_15 = "com.zohan.nghekinhthanh1925.REWIND_15"
        const val ACTION_FORWARD_15 = "com.zohan.nghekinhthanh1925.FORWARD_15"
        const val ACTION_STOP = "com.zohan.nghekinhthanh1925.STOP"

        private const val CHANNEL_ID = "bible_playback"
        private const val NOTIFICATION_ID = 1925
        private const val SLEEP_TOKEN = "sleep_timer"
    }
}
