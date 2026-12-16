package com.zohan.nghekinhthanh1925

import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderFeaturesTest {
    private lateinit var context: Context
    private lateinit var repository: BibleRepository
    private lateinit var store: ReaderDataStore
    private lateinit var loops: PlaybackLoopStore

    @Before fun setup() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(ReaderDataStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(PlaybackLoopStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        repository = BibleRepository(context)
        store = ReaderDataStore(context)
        loops = PlaybackLoopStore(context)
    }

    @Test fun foldVietnameseStripsDiacriticsAndHandlesDWithStroke() {
        assertEquals("duc chua troi", BibleSearch.foldVietnamese("Đức Chúa Trời"))
        assertEquals("giang 3:16", BibleSearch.foldVietnamese("Giăng 3:16"))
        assertEquals("1 co rinh to", BibleSearch.foldVietnamese("1 Cô-rinh-tô"))
    }

    @Test fun parseReferenceHandlesVietnameseAccentlessEnglishAndAbbreviations() {
        val viBooks = repository.books("VIE1925")
        val allNames = repository.allBookNames()

        val johnVi = BibleSearch.parseReference("Giăng 3:16", viBooks, allNames)!!
        assertEquals("JHN", johnVi.bookCode)
        assertEquals(3, johnVi.chapter)
        assertEquals("16", johnVi.verseNumber)

        val johnPlain = BibleSearch.parseReference("giang 3 16", viBooks, allNames)!!
        assertEquals("JHN", johnPlain.bookCode)
        assertEquals(3, johnPlain.chapter)
        assertEquals("16", johnPlain.verseNumber)

        val psalm = BibleSearch.parseReference("Ps 23", viBooks, allNames)!!
        assertEquals("PSA", psalm.bookCode)
        assertEquals(23, psalm.chapter)
        assertNull(psalm.verseNumber)

        val cor = BibleSearch.parseReference("1 Cor 13:4", viBooks, allNames)!!
        assertEquals("1CO", cor.bookCode)
        assertEquals(13, cor.chapter)
        assertEquals("4", cor.verseNumber)

        assertNull(BibleSearch.parseReference("Giăng 999", viBooks, allNames))
        assertNull(BibleSearch.parseReference("   ", viBooks, allNames))
    }

    @Test fun offlineSearchSupportsAccentInsensitiveVietnameseAndEnglishAndCancellation() {
        val viMatches = repository.searchVerses("VIE1925", "chan giu", maxResults = 10)
        assertTrue("Accentless Vietnamese query must find Psalm 23 / verses", viMatches.isNotEmpty())
        assertTrue(viMatches.any { it.bookCode == "PSA" && it.chapter == 23 })

        val viCase = repository.searchVerses("VIE1925", "đức chúa trời", maxResults = 5)
        assertEquals(5, viCase.size)
        assertEquals("GEN", viCase.first().bookCode)

        val enMatches = repository.searchVerses("NIV", "shepherd", maxResults = 10)
        assertTrue(enMatches.isNotEmpty())

        val cancelled = repository.searchVerses("VIE1925", "chua", maxResults = 10, isCancelled = { true })
        assertTrue(cancelled.isEmpty())
    }

    @Test fun alignParallelVersesHandlesExactAndCombinedVerses() {
        val primary = listOf(
            BibleVerse("1-2", "Combined first and second"),
            BibleVerse("3", "Third")
        )
        val secondary = listOf(
            BibleVerse("1", "First"),
            BibleVerse("2", "Second"),
            BibleVerse("3", "Three")
        )
        val aligned = BibleSearch.alignParallelVerses(primary, secondary)
        assertEquals("First Second", aligned[0].secondaryText)
        assertEquals("Three", aligned[1].secondaryText)
    }

    @Test fun readerDataStorePersistsMarksProgressRecentsAndBackupRoundTrip() {
        assertTrue(store.toggleBookmark("JHN", 3, "16", 1000, "For God so loved the world"))
        store.setHighlight("JHN", 3, "16", 1000, "For God so loved the world", VerseHighlight.BLUE)
        store.markRead(1, true)
        store.markRead(50, true)
        store.markRead(1189, true)
        assertTrue(store.isRead(1))
        assertTrue(store.isRead(1189))
        assertFalse(store.isRead(2))
        assertEquals(3, store.readCount())
        assertEquals(2, store.readCountInRange(1, 50))

        for (i in 1..15) store.recordVisit(i, "GEN", i)
        val recents = store.recentChapters()
        assertEquals(12, recents.size)
        assertEquals(15, recents.first().globalOrder)

        loops.savePreset("VIE1925", "Morning", listOf(1, 2, 3))
        val backupJson = store.exportBackup(loops)

        // Wipe and restore
        context.getSharedPreferences(ReaderDataStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(PlaybackLoopStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val restoredStore = ReaderDataStore(context)
        val restoredLoops = PlaybackLoopStore(context)
        val summary = restoredStore.importBackup(backupJson, restoredLoops)
        assertEquals(1, summary.marks)
        assertEquals(3, summary.readChapters)
        assertEquals(1, summary.loopPresets)

        val mark = restoredStore.markFor("JHN", 3, "16")!!
        assertTrue(mark.bookmarked)
        assertEquals(VerseHighlight.BLUE, mark.highlight)
        assertTrue(restoredStore.isRead(1189))
        assertEquals(listOf(1, 2, 3), restoredLoops.presets("VIE1925").single().orders)

        var rejected = false
        try {
            restoredStore.importBackup("{\"schema\":999}", restoredLoops)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Unsupported schema must be rejected", rejected)
    }

    @Test fun formatVerseRangeAndSelectionQuoteHandleSingleRangesAndBilingual() {
        assertEquals("16", BibleSearch.formatVerseRange(listOf("16")))
        assertEquals("16-18", BibleSearch.formatVerseRange(listOf("18", "16", "17")))
        assertEquals("1-2, 5, 7-8", BibleSearch.formatVerseRange(listOf("1", "2", "5", "7", "8")))

        val single = BibleSearch.formatSelectionQuote(
            bookName = "Giăng",
            chapter = 3,
            versionCode = "VIE1925",
            secondaryVersionCode = "NIV",
            entries = listOf(ParallelVerse(BibleVerse("16", "Vì Đức Chúa Trời..."), "For God so loved..."))
        )
        assertTrue(single.contains("\"Vì Đức Chúa Trời...\"\n— Giăng 3:16 (VIE1925)"))
        assertTrue(single.contains("\"For God so loved...\"\n— Giăng 3:16 (NIV)"))

        val multi = BibleSearch.formatSelectionQuote(
            bookName = "Giăng",
            chapter = 3,
            versionCode = "VIE1925",
            secondaryVersionCode = null,
            entries = listOf(
                ParallelVerse(BibleVerse("16", "Câu 16"), null),
                ParallelVerse(BibleVerse("17", "Câu 17"), null)
            )
        )
        assertTrue(multi.contains("16  Câu 16"))
        assertTrue(multi.contains("17  Câu 17"))
        assertTrue(multi.endsWith("— Giăng 3:16-17 (VIE1925)"))
    }

    @Test fun batchHighlightsAndReadingTimePersistRollOverAndBackupRoundTrip() {
        store.setHighlights(
            bookCode = "GEN",
            chapter = 1,
            globalOrder = 1,
            verses = listOf("1" to "Ban đầu", "2" to "Vả, đất", "3" to "Đức Chúa Trời phán"),
            highlight = VerseHighlight.GREEN
        )
        assertEquals(3, store.marksForChapter("GEN", 1).size)
        assertEquals(VerseHighlight.GREEN, store.markFor("GEN", 1, "2")!!.highlight)

        // Clearing highlight removes unbookmarked entries atomically.
        store.setHighlights("GEN", 1, 1, listOf("1" to "Ban đầu", "3" to "Đức Chúa Trời phán"), VerseHighlight.NONE)
        assertEquals(1, store.marksForChapter("GEN", 1).size)
        assertNotNull(store.markFor("GEN", 1, "2"))

        // Reading time accumulates per book and rolls Today cleanly on date change.
        store.recordReadingSeconds("GEN", 180L, todayKey = "2026-12-16")
        store.recordReadingSeconds("PSA", 120L, todayKey = "2026-12-16")
        assertEquals(300L, store.totalReadingSeconds())
        assertEquals(300L, store.todayReadingSeconds("2026-12-16"))
        assertEquals(0L, store.todayReadingSeconds("2026-12-17"))
        store.recordReadingSeconds("GEN", 60L, todayKey = "2026-12-17")
        assertEquals(360L, store.totalReadingSeconds())
        assertEquals(60L, store.todayReadingSeconds("2026-12-17"))
        assertEquals(240L, store.bookReadingSeconds("GEN"))
        assertEquals(120L, store.bookReadingSeconds("PSA"))

        // Duration formatting in VN and EN.
        UiLanguage.set(context, false)
        assertEquals("0 ph", ReaderDataStore.formatReadingDuration(context, 0L))
        assertEquals("< 1 ph", ReaderDataStore.formatReadingDuration(context, 45L))
        assertEquals("4 ph", ReaderDataStore.formatReadingDuration(context, 240L))
        assertEquals("2g", ReaderDataStore.formatReadingDuration(context, 7200L))
        assertEquals("1g 5p", ReaderDataStore.formatReadingDuration(context, 3900L))
        UiLanguage.set(context, true)
        assertEquals("0 min", ReaderDataStore.formatReadingDuration(context, 0L))
        assertEquals("< 1 min", ReaderDataStore.formatReadingDuration(context, 45L))
        assertEquals("1h 5m", ReaderDataStore.formatReadingDuration(context, 3900L))

        // Backup/restore preserves reading time and stays backwards-compatible with v2.29/v2.30 backups.
        val json = store.exportBackup(loops)
        context.getSharedPreferences(ReaderDataStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val restored = ReaderDataStore(context)
        restored.importBackup(json, loops)
        assertEquals(360L, restored.totalReadingSeconds())
        assertEquals(240L, restored.bookReadingSeconds("GEN"))
        assertEquals(120L, restored.bookReadingSeconds("PSA"))

        // Legacy backup without reading-time keys still imports cleanly without wiping local time.
        restored.importBackup("{\"schema\":1,\"marks\":[],\"readOrders\":[1]}", loops)
        assertEquals(360L, restored.totalReadingSeconds())
        assertTrue(restored.isRead(1))
    }
}
