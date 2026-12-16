package com.zohan.nghekinhthanh1925

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class MainActivityStartupTest {
    @Before fun reset() {
        PlaybackSession.resetForTests()
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("state", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("audio_downloads_v2", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(PlaybackLoopStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(ReaderDataStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun launch(expectedVersion: String) {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            val activity = controller.setup().get()
            val texts = textViews(activity.findViewById(android.R.id.content))
            assertTrue("Edition selector must be visible", texts.any { it.contains(expectedVersion) })
            assertTrue("Chapter text must be visible", texts.sumOf { it.length } > 500)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun textViews(view: View): List<String> = buildList {
        if (view is TextView) add(view.text.toString())
        if (view is ViewGroup) for (index in 0 until view.childCount) addAll(textViews(view.getChildAt(index)))
    }

    @Test fun freshInstallOpensReader() = launch("VIE1925")

    @Test fun savedNivSelectionOpensReader() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("state", Context.MODE_PRIVATE)
            .edit().putString("textVersion", "NIV").putInt("lastOrder", 929).commit()
        launch("NIV")
        assertEquals("NIVUK", PlaybackSession.shared(context).snapshot.audioVersion)
    }

    @Test fun savedMaxMcLeanChoiceStillOpensReader() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("state", Context.MODE_PRIVATE)
            .edit().putString("textVersion", "NIV").putString("englishAudioVersion", "NIV").commit()
        launch("NIV")
        assertEquals("NIV", PlaybackSession.shared(context).snapshot.audioVersion)
    }

    @Test fun activeNivukAudioOpensWithNivTextRatherThanANonexistentNivukTextVersion() {
        val context = RuntimeEnvironment.getApplication()
        PlaybackSession.shared(context).selectChapter(929, "NIVUK", autoPlay = true)
        launch("NIV")
        assertEquals("NIVUK", PlaybackSession.shared(context).snapshot.audioVersion)
        assertTrue(PlaybackSession.shared(context).snapshot.playWhenReady)
    }

    @Test fun savedDarkModeOpensReader() {
        RuntimeEnvironment.getApplication().getSharedPreferences("state", Context.MODE_PRIVATE)
            .edit().putString("themeMode", "dark").putString("textVersion", "VIE2010").commit()
        launch("VIE2010")
    }
}
