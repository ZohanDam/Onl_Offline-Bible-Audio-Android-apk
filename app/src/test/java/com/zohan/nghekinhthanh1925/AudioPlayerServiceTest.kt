package com.zohan.nghekinhthanh1925

import android.content.Context
import android.content.Intent
import android.media.session.PlaybackState
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class AudioPlayerServiceTest {
    private lateinit var controller: ServiceController<AudioPlayerService>
    private lateinit var service: AudioPlayerService

    @Before fun setup() {
        PlaybackSession.resetForTests()
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(PlaybackSession.STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("audio_downloads_v2", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(PlaybackLoopStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(ReaderDataStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        controller = Robolectric.buildService(AudioPlayerService::class.java).create()
        service = controller.get()
    }

    @After fun cleanup() {
        controller.destroy()
        PlaybackSession.resetForTests()
    }

    @Test fun android14SessionAndNotificationExposeRewindPlayNextAndForward() {
        val session = PlaybackSession.shared(service)
        session.selectChapter(1, "VIE1925", autoPlay = false)
        val state = service.buildMediaPlaybackState(session.snapshot)
        assertEquals(0L, state.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS)
        assertNotEquals(0L, state.actions and PlaybackState.ACTION_SKIP_TO_NEXT)
        assertNotEquals(0L, state.actions and PlaybackState.ACTION_FAST_FORWARD)
        assertEquals(
            listOf(AudioPlayerService.ACTION_REWIND_15, AudioPlayerService.ACTION_FORWARD_15),
            state.customActions.map { it.action }
        )

        val notification = service.buildNotification(session.snapshot)
        assertEquals(
            listOf(
                AudioPlayerService.ACTION_REWIND_15,
                AudioPlayerService.ACTION_TOGGLE,
                AudioPlayerService.ACTION_NEXT,
                AudioPlayerService.ACTION_FORWARD_15
            ),
            notification.actions.map { shadowOf(it.actionIntent).savedIntent.action }
        )
    }

    @Test fun syncIntentStopsIdleServiceWithoutAutoplay() {
        service.onStartCommand(Intent(service, AudioPlayerService::class.java).setAction(AudioPlayerService.ACTION_SYNC), 0, 1)
        assertFalse(PlaybackSession.shared(service).snapshot.playWhenReady)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun nullRestartIntentRespectsSavedPausedState() {
        service.onStartCommand(null, 0, 1)
        assertFalse(PlaybackSession.shared(service).snapshot.playWhenReady)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }
}
