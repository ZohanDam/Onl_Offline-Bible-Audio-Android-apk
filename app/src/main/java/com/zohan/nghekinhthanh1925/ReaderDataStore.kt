package com.zohan.nghekinhthanh1925

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class VerseHighlight {
    NONE, YELLOW, GREEN, BLUE;

    companion object {
        fun parse(raw: String?): VerseHighlight = entries.firstOrNull { it.name == raw } ?: NONE
    }
}

data class VerseMark(
    val bookCode: String,
    val chapter: Int,
    val verseNumber: String,
    val globalOrder: Int,
    val bookmarked: Boolean,
    val highlight: VerseHighlight,
    val preview: String,
    val updatedAt: Long
) {
    val key: String get() = "$bookCode:$chapter:$verseNumber"
    val isEmpty: Boolean get() = !bookmarked && highlight == VerseHighlight.NONE
}

data class RecentChapter(
    val globalOrder: Int,
    val bookCode: String,
    val chapter: Int
)

data class BackupSummary(
    val marks: Int,
    val readChapters: Int,
    val loopPresets: Int
)

class ReaderDataStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private var cachedMarksRaw: String? = null
    private var cachedMarks: Map<String, VerseMark> = emptyMap()

    fun markFor(bookCode: String, chapter: Int, verseNumber: String): VerseMark? =
        loadMarks()["$bookCode:$chapter:$verseNumber"]

    fun marksForChapter(bookCode: String, chapter: Int): Map<String, VerseMark> {
        val prefix = "$bookCode:$chapter:"
        val result = HashMap<String, VerseMark>()
        loadMarks().values.forEach { mark ->
            if (mark.key.startsWith(prefix)) result[mark.verseNumber] = mark
        }
        return result
    }

    fun allMarks(): List<VerseMark> = loadMarks().values.sortedByDescending { it.updatedAt }

    fun toggleBookmark(
        bookCode: String,
        chapter: Int,
        verseNumber: String,
        globalOrder: Int,
        preview: String
    ): Boolean {
        val marks = LinkedHashMap(loadMarks())
        val key = "$bookCode:$chapter:$verseNumber"
        val existing = marks[key]
        val nextBookmarked = !(existing?.bookmarked ?: false)
        val updated = VerseMark(
            bookCode = bookCode,
            chapter = chapter,
            verseNumber = verseNumber,
            globalOrder = globalOrder,
            bookmarked = nextBookmarked,
            highlight = existing?.highlight ?: VerseHighlight.NONE,
            preview = trimPreview(preview),
            updatedAt = System.currentTimeMillis()
        )
        if (updated.isEmpty) marks.remove(key) else marks[key] = updated
        saveMarks(marks)
        return nextBookmarked
    }

    fun setHighlight(
        bookCode: String,
        chapter: Int,
        verseNumber: String,
        globalOrder: Int,
        preview: String,
        highlight: VerseHighlight
    ) {
        setHighlights(bookCode, chapter, globalOrder, listOf(verseNumber to preview), highlight)
    }

    fun setHighlights(
        bookCode: String,
        chapter: Int,
        globalOrder: Int,
        verses: List<Pair<String, String>>,
        highlight: VerseHighlight
    ) {
        if (verses.isEmpty()) return
        val marks = LinkedHashMap(loadMarks())
        val now = System.currentTimeMillis()
        verses.forEachIndexed { offset, (verseNumber, preview) ->
            val key = "$bookCode:$chapter:$verseNumber"
            val existing = marks[key]
            val updated = VerseMark(
                bookCode = bookCode,
                chapter = chapter,
                verseNumber = verseNumber,
                globalOrder = globalOrder,
                bookmarked = existing?.bookmarked ?: false,
                highlight = highlight,
                preview = trimPreview(preview),
                updatedAt = now + offset
            )
            if (updated.isEmpty) marks.remove(key) else marks[key] = updated
        }
        saveMarks(marks)
    }

    fun recordReadingSeconds(
        bookCode: String,
        seconds: Long,
        todayKey: String = currentDateKey()
    ) {
        if (bookCode.isBlank() || seconds <= 0L) return
        synchronized(TIME_LOCK) {
            val total = preferences.getLong(KEY_TOTAL_READ_SECONDS, 0L) + seconds
            val savedDate = preferences.getString(KEY_TODAY_DATE, null)
            val todayTotal = if (savedDate == todayKey) {
                preferences.getLong(KEY_TODAY_READ_SECONDS, 0L) + seconds
            } else {
                seconds
            }
            val bookMap = loadBookSecondsMap()
            bookMap[bookCode] = (bookMap[bookCode] ?: 0L) + seconds
            val obj = JSONObject()
            bookMap.forEach { (code, secs) -> if (secs > 0L) obj.put(code, secs) }
            preferences.edit()
                .putLong(KEY_TOTAL_READ_SECONDS, total)
                .putString(KEY_TODAY_DATE, todayKey)
                .putLong(KEY_TODAY_READ_SECONDS, todayTotal)
                .putString(KEY_BOOK_READ_SECONDS, obj.toString())
                .apply()
        }
    }

    fun totalReadingSeconds(): Long = preferences.getLong(KEY_TOTAL_READ_SECONDS, 0L)

    fun todayReadingSeconds(todayKey: String = currentDateKey()): Long {
        return if (preferences.getString(KEY_TODAY_DATE, null) == todayKey) {
            preferences.getLong(KEY_TODAY_READ_SECONDS, 0L)
        } else {
            0L
        }
    }

    fun bookReadingSeconds(bookCode: String): Long = loadBookSecondsMap()[bookCode] ?: 0L

    fun allBookReadingSeconds(): Map<String, Long> = loadBookSecondsMap()

    fun removeMark(bookCode: String, chapter: Int, verseNumber: String) {
        val marks = LinkedHashMap(loadMarks())
        if (marks.remove("$bookCode:$chapter:$verseNumber") != null) saveMarks(marks)
    }

    fun isRead(globalOrder: Int): Boolean {
        if (globalOrder !in 1..TOTAL_CHAPTERS) return false
        val bits = loadReadBits()
        val index = globalOrder - 1
        return (bits[index / 8].toInt() and (1 shl (index % 8))) != 0
    }

    fun markRead(globalOrder: Int, read: Boolean) {
        if (globalOrder !in 1..TOTAL_CHAPTERS) return
        synchronized(BIT_LOCK) {
            val bits = loadReadBits()
            val index = globalOrder - 1
            val mask = 1 shl (index % 8)
            val current = (bits[index / 8].toInt() and mask) != 0
            if (current == read) return
            bits[index / 8] = if (read) {
                (bits[index / 8].toInt() or mask).toByte()
            } else {
                (bits[index / 8].toInt() and mask.inv()).toByte()
            }
            saveReadBits(bits)
        }
    }

    fun readCount(): Int {
        val bits = loadReadBits()
        var total = 0
        for (order in 1..TOTAL_CHAPTERS) {
            val index = order - 1
            if ((bits[index / 8].toInt() and (1 shl (index % 8))) != 0) total++
        }
        return total
    }

    fun readCountInRange(startOrder: Int, count: Int): Int {
        if (count <= 0) return 0
        val bits = loadReadBits()
        var total = 0
        val end = (startOrder + count - 1).coerceAtMost(TOTAL_CHAPTERS)
        for (order in startOrder.coerceAtLeast(1)..end) {
            val index = order - 1
            if ((bits[index / 8].toInt() and (1 shl (index % 8))) != 0) total++
        }
        return total
    }

    fun readOrders(): List<Int> {
        val bits = loadReadBits()
        return buildList {
            for (order in 1..TOTAL_CHAPTERS) {
                val index = order - 1
                if ((bits[index / 8].toInt() and (1 shl (index % 8))) != 0) add(order)
            }
        }
    }

    fun recordVisit(globalOrder: Int, bookCode: String, chapter: Int) {
        if (globalOrder !in 1..TOTAL_CHAPTERS || bookCode.isBlank() || chapter <= 0) return
        val current = recentChapters().filterNot { it.globalOrder == globalOrder }
        val updated = (listOf(RecentChapter(globalOrder, bookCode, chapter)) + current).take(MAX_RECENT)
        val array = JSONArray()
        updated.forEach { item ->
            array.put(
                JSONObject()
                    .put("o", item.globalOrder)
                    .put("b", item.bookCode)
                    .put("c", item.chapter)
            )
        }
        preferences.edit().putString(KEY_RECENT, array.toString()).apply()
    }

    fun recentChapters(): List<RecentChapter> = try {
        val array = JSONArray(preferences.getString(KEY_RECENT, "[]"))
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val order = item.optInt("o", 0)
                val book = item.optString("b")
                val chapter = item.optInt("c", 0)
                if (order in 1..TOTAL_CHAPTERS && book.isNotBlank() && chapter > 0) {
                    add(RecentChapter(order, book, chapter))
                }
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun exportBackup(loops: PlaybackLoopStore): String {
        val root = JSONObject().put("schema", BACKUP_SCHEMA)
        val marksArray = JSONArray()
        allMarks().forEach { mark ->
            marksArray.put(
                JSONObject()
                    .put("book", mark.bookCode)
                    .put("chapter", mark.chapter)
                    .put("verse", mark.verseNumber)
                    .put("order", mark.globalOrder)
                    .put("bookmarked", mark.bookmarked)
                    .put("highlight", mark.highlight.name)
                    .put("preview", mark.preview)
                    .put("updatedAt", mark.updatedAt)
            )
        }
        root.put("marks", marksArray)
        root.put("readOrders", JSONArray(readOrders()))
        val totalSeconds = totalReadingSeconds()
        if (totalSeconds > 0L) root.put("totalReadSeconds", totalSeconds)
        val bookSeconds = allBookReadingSeconds()
        if (bookSeconds.isNotEmpty()) {
            val bookObj = JSONObject()
            bookSeconds.forEach { (code, secs) -> if (secs > 0L) bookObj.put(code, secs) }
            root.put("bookReadSeconds", bookObj)
        }
        val loopsObject = JSONObject()
        AUDIO_VERSIONS.forEach { version ->
            val presetsArray = JSONArray()
            loops.presets(version).forEach { preset ->
                presetsArray.put(
                    JSONObject()
                        .put("name", preset.name)
                        .put("orders", JSONArray(preset.orders))
                )
            }
            if (presetsArray.length() > 0) loopsObject.put(version, presetsArray)
        }
        root.put("loops", loopsObject)
        return root.toString(2)
    }

    fun importBackup(jsonText: String, loops: PlaybackLoopStore): BackupSummary {
        require(jsonText.length <= MAX_BACKUP_CHARS) { "Backup file is too large" }
        val root = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid backup file")
        }
        val schema = root.optInt("schema", 0)
        require(schema == BACKUP_SCHEMA) { "Unsupported backup format" }

        val mergedMarks = LinkedHashMap(loadMarks())
        var importedMarks = 0
        root.optJSONArray("marks")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val book = item.optString("book").trim()
                val chapter = item.optInt("chapter", 0)
                val verse = item.optString("verse").trim()
                val order = item.optInt("order", 0)
                val bookmarked = item.optBoolean("bookmarked", false)
                val highlight = VerseHighlight.parse(item.optString("highlight"))
                val preview = trimPreview(item.optString("preview"))
                val updatedAt = item.optLong("updatedAt", System.currentTimeMillis())
                if (book.isBlank() || chapter <= 0 || verse.isBlank() || order !in 1..TOTAL_CHAPTERS) continue
                val mark = VerseMark(book, chapter, verse, order, bookmarked, highlight, preview, updatedAt)
                if (!mark.isEmpty) {
                    mergedMarks[mark.key] = mark
                    importedMarks++
                }
            }
        }
        saveMarks(mergedMarks)

        var importedRead = 0
        synchronized(BIT_LOCK) {
            val bits = loadReadBits()
            root.optJSONArray("readOrders")?.let { array ->
                for (i in 0 until array.length()) {
                    val order = array.optInt(i, 0)
                    if (order in 1..TOTAL_CHAPTERS) {
                        val index = order - 1
                        bits[index / 8] = (bits[index / 8].toInt() or (1 shl (index % 8))).toByte()
                        importedRead++
                    }
                }
            }
            saveReadBits(bits)
        }

        synchronized(TIME_LOCK) {
            val importedTotal = root.optLong("totalReadSeconds", 0L).coerceAtLeast(0L)
            val currentTotal = preferences.getLong(KEY_TOTAL_READ_SECONDS, 0L)
            val mergedBooks = loadBookSecondsMap()
            root.optJSONObject("bookReadSeconds")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val code = keys.next().trim()
                    val secs = obj.optLong(code, 0L)
                    if (code.isNotBlank() && secs > 0L) {
                        mergedBooks[code] = maxOf(mergedBooks[code] ?: 0L, secs)
                    }
                }
            }
            val mergedBookSum = mergedBooks.values.sum()
            val finalTotal = maxOf(currentTotal, importedTotal, mergedBookSum)
            val bookObj = JSONObject()
            mergedBooks.forEach { (code, secs) -> if (secs > 0L) bookObj.put(code, secs) }
            if (finalTotal > 0L || mergedBooks.isNotEmpty()) {
                preferences.edit()
                    .putLong(KEY_TOTAL_READ_SECONDS, finalTotal)
                    .putString(KEY_BOOK_READ_SECONDS, bookObj.toString())
                    .apply()
            }
        }

        var importedLoops = 0
        root.optJSONObject("loops")?.let { loopsObj ->
            AUDIO_VERSIONS.forEach { version ->
                val presetsArray = loopsObj.optJSONArray(version) ?: return@forEach
                val existingByName = loops.presets(version).associateBy { it.name.lowercase() }
                for (i in 0 until presetsArray.length()) {
                    val item = presetsArray.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    val ordersJson = item.optJSONArray("orders") ?: continue
                    val orders = (0 until ordersJson.length())
                        .map { ordersJson.optInt(it, 0) }
                        .filter { it in 1..TOTAL_CHAPTERS }
                        .distinct()
                    if (name.isEmpty() || name.length > PlaybackLoopStore.MAX_NAME_LENGTH || orders.isEmpty()) continue
                    val existing = existingByName[name.lowercase()]
                    loops.savePreset(version, name, orders, id = existing?.id)
                    importedLoops++
                }
            }
        }
        return BackupSummary(importedMarks, importedRead, importedLoops)
    }

    private fun loadMarks(): Map<String, VerseMark> {
        val raw = preferences.getString(KEY_MARKS, "[]") ?: "[]"
        if (raw == cachedMarksRaw) return cachedMarks
        val parsed = LinkedHashMap<String, VerseMark>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val book = item.optString("b")
                val chapter = item.optInt("c", 0)
                val verse = item.optString("v")
                val order = item.optInt("o", 0)
                val bookmarked = item.optBoolean("bm", false)
                val highlight = VerseHighlight.parse(item.optString("hl"))
                val preview = item.optString("p")
                val updatedAt = item.optLong("t", 0L)
                if (book.isBlank() || chapter <= 0 || verse.isBlank() || order !in 1..TOTAL_CHAPTERS) continue
                val mark = VerseMark(book, chapter, verse, order, bookmarked, highlight, preview, updatedAt)
                if (!mark.isEmpty) parsed[mark.key] = mark
            }
        } catch (_: Exception) {
        }
        cachedMarksRaw = raw
        cachedMarks = parsed
        return parsed
    }

    private fun saveMarks(marks: Map<String, VerseMark>) {
        val array = JSONArray()
        marks.values.forEach { mark ->
            array.put(
                JSONObject()
                    .put("b", mark.bookCode)
                    .put("c", mark.chapter)
                    .put("v", mark.verseNumber)
                    .put("o", mark.globalOrder)
                    .put("bm", mark.bookmarked)
                    .put("hl", mark.highlight.name)
                    .put("p", mark.preview)
                    .put("t", mark.updatedAt)
            )
        }
        val encoded = array.toString()
        cachedMarksRaw = encoded
        cachedMarks = LinkedHashMap(marks)
        preferences.edit().putString(KEY_MARKS, encoded).apply()
    }

    private fun loadReadBits(): ByteArray {
        val encoded = preferences.getString(KEY_READ_BITS, null) ?: return ByteArray(BITSET_BYTES)
        return try {
            val decoded = Base64.decode(encoded, Base64.DEFAULT)
            if (decoded.size == BITSET_BYTES) decoded else decoded.copyOf(BITSET_BYTES)
        } catch (_: Exception) {
            ByteArray(BITSET_BYTES)
        }
    }

    private fun saveReadBits(bits: ByteArray) {
        val encoded = Base64.encodeToString(bits, Base64.NO_WRAP)
        preferences.edit().putString(KEY_READ_BITS, encoded).apply()
    }

    private fun loadBookSecondsMap(): MutableMap<String, Long> {
        val raw = preferences.getString(KEY_BOOK_READ_SECONDS, "{}") ?: "{}"
        val result = LinkedHashMap<String, Long>()
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val code = keys.next()
                val secs = obj.optLong(code, 0L)
                if (code.isNotBlank() && secs > 0L) result[code] = secs
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun trimPreview(text: String): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        return if (clean.length <= MAX_PREVIEW_LENGTH) clean else clean.take(MAX_PREVIEW_LENGTH).trimEnd() + "…"
    }

    companion object {
        const val PREFERENCES = "reader_data"
        const val TOTAL_CHAPTERS = 1189
        private const val BITSET_BYTES = (TOTAL_CHAPTERS + 7) / 8
        private const val MAX_RECENT = 12
        private const val MAX_PREVIEW_LENGTH = 160
        private const val MAX_BACKUP_CHARS = 2 * 1024 * 1024
        private const val BACKUP_SCHEMA = 1
        private const val KEY_MARKS = "marks"
        private const val KEY_READ_BITS = "read_bits"
        private const val KEY_RECENT = "recent"
        private const val KEY_TOTAL_READ_SECONDS = "total_read_seconds"
        private const val KEY_TODAY_DATE = "today_date"
        private const val KEY_TODAY_READ_SECONDS = "today_read_seconds"
        private const val KEY_BOOK_READ_SECONDS = "book_read_seconds"
        private val AUDIO_VERSIONS = listOf("VIE1925", "NIVUK", "NIV")
        private val BIT_LOCK = Any()
        private val TIME_LOCK = Any()

        fun currentDateKey(nowMs: Long = System.currentTimeMillis()): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

        fun formatReadingDuration(context: Context, seconds: Long): String {
            if (seconds <= 0L) return UiLanguage.text(context, "0 ph", "0 min")
            if (seconds < 60L) return UiLanguage.text(context, "< 1 ph", "< 1 min")
            val totalMinutes = seconds / 60L
            val hours = totalMinutes / 60L
            val minutes = totalMinutes % 60L
            return when {
                hours <= 0L -> UiLanguage.text(context, "$minutes ph", "$minutes min")
                minutes == 0L -> UiLanguage.text(context, "${hours}g", "${hours}h")
                else -> UiLanguage.text(context, "${hours}g ${minutes}p", "${hours}h ${minutes}m")
            }
        }
    }
}
