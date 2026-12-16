package com.zohan.nghekinhthanh1925

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import java.security.MessageDigest

class BibleRepository(private val context: Context) : Closeable {
    private val database: SQLiteDatabase by lazy { openDatabase() }

    fun textVersions(): List<BibleTextVersion> {
        return database.rawQuery(
            "SELECT code, title, copyright, source_url FROM text_versions ORDER BY display_order",
            null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(BibleTextVersion(
                        cursor.getString(0), cursor.getString(1),
                        cursor.getString(2), cursor.getString(3)
                    ))
                }
            }
        }
    }

    fun books(versionCode: String = "VIE1925"): List<BibleBook> {
        return database.rawQuery(
            """
            SELECT b.book_order, b.code, v.name, b.testament, b.chapter_count
            FROM books b
            JOIN version_books v ON v.book_code = b.code
            WHERE v.version_code = ?
            ORDER BY b.book_order
            """.trimIndent(),
            arrayOf(versionCode)
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        BibleBook(
                            order = cursor.getInt(0),
                            code = cursor.getString(1),
                            name = cursor.getString(2),
                            testament = cursor.getString(3),
                            chapterCount = cursor.getInt(4)
                        )
                    )
                }
            }
        }
    }

    fun chapters(audioVersion: String = "VIE1925"): List<BibleChapter> {
        if (audioVersion in ENGLISH_AUDIO_VERSIONS) {
            return database.rawQuery(
                """
                SELECT c.global_order, c.book_code, b.name,
                       c.chapter_number, c.audio_filename, c.audio_url
                FROM audio_chapters c
                JOIN version_books b ON b.book_code = c.book_code AND b.version_code = 'NIV'
                WHERE c.version_code = ? ORDER BY c.global_order
                """.trimIndent(), arrayOf(audioVersion)
            ).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.toChapter().copy(audioVersion = audioVersion)) }
            }
        }
        return database.rawQuery(
            """
            SELECT c.global_order, c.book_code, b.name,
                   c.chapter_number, c.audio_filename, c.audio_url
            FROM chapters c
            JOIN books b ON b.code = c.book_code
            ORDER BY c.global_order
            """.trimIndent(),
            null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.toChapter())
                }
            }
        }
    }

    fun allAudioChapters(): List<BibleChapter> = chapters() + ENGLISH_AUDIO_VERSIONS.flatMap { chapters(it) }

    fun audioSizeBytes(audioVersion: String): Long? = database.rawQuery(
        "SELECT value FROM metadata WHERE key = ?", arrayOf("${audioVersion.lowercase(java.util.Locale.ROOT)}_audio_bytes")
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).toLongOrNull() else null }

    fun chapter(globalOrder: Int, audioVersion: String = "VIE1925"): BibleChapter? {
        if (audioVersion in ENGLISH_AUDIO_VERSIONS) return englishChapter(
            audioVersion, "c.global_order = ?", arrayOf(globalOrder.toString())
        )
        return database.rawQuery(
            """
            SELECT c.global_order, c.book_code, b.name,
                   c.chapter_number, c.audio_filename, c.audio_url
            FROM chapters c
            JOIN books b ON b.code = c.book_code
            WHERE c.global_order = ?
            """.trimIndent(),
            arrayOf(globalOrder.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toChapter() else null
        }
    }

    fun chapter(bookCode: String, chapterNumber: Int, audioVersion: String = "VIE1925"): BibleChapter? {
        if (audioVersion in ENGLISH_AUDIO_VERSIONS) return englishChapter(
            audioVersion, "c.book_code = ? AND c.chapter_number = ?", arrayOf(bookCode, chapterNumber.toString())
        )
        return database.rawQuery(
            """
            SELECT c.global_order, c.book_code, b.name,
                   c.chapter_number, c.audio_filename, c.audio_url
            FROM chapters c
            JOIN books b ON b.code = c.book_code
            WHERE c.book_code = ? AND c.chapter_number = ?
            """.trimIndent(),
            arrayOf(bookCode, chapterNumber.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toChapter() else null
        }
    }

    fun verses(
        bookCode: String,
        chapterNumber: Int,
        versionCode: String = "VIE1925"
    ): List<BibleVerse> {
        return database.rawQuery(
            """
            SELECT verse_number, text
            FROM version_verses
            WHERE book_code = ? AND chapter_number = ? AND version_code = ?
            ORDER BY verse_order
            """.trimIndent(),
            arrayOf(bookCode, chapterNumber.toString(), versionCode)
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(BibleVerse(cursor.getString(0), cursor.getString(1)))
                }
            }
        }
    }

    fun allBookNames(): Map<String, List<String>> {
        val result = HashMap<String, MutableList<String>>()
        database.rawQuery("SELECT book_code, name FROM version_books", null).use { cursor ->
            while (cursor.moveToNext()) {
                result.getOrPut(cursor.getString(0)) { mutableListOf() }.add(cursor.getString(1))
            }
        }
        return result
    }

    fun searchVerses(
        versionCode: String,
        rawQuery: String,
        maxResults: Int = 80,
        isCancelled: () -> Boolean = { false }
    ): List<VerseSearchResult> {
        val query = rawQuery.trim()
        if (query.length < 2) return emptyList()
        val bookNames = books(versionCode).associate { it.code to it.name }
        val useDirectLike = versionCode == "NIV"
        val results = ArrayList<VerseSearchResult>(minOf(maxResults, 32))
        if (useDirectLike) {
            val escaped = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            val lowerQuery = query.lowercase(java.util.Locale.ROOT)
            database.rawQuery(
                """
                SELECT v.book_code, v.chapter_number, v.verse_number, v.text
                FROM version_verses v
                JOIN books b ON b.code = v.book_code
                WHERE v.version_code = ? AND v.text LIKE ? ESCAPE '\'
                ORDER BY b.book_order, v.chapter_number, v.verse_order
                LIMIT ?
                """.trimIndent(),
                arrayOf(versionCode, "%$escaped%", (maxResults * 2).toString())
            ).use { cursor ->
                while (cursor.moveToNext() && results.size < maxResults) {
                    if (isCancelled()) return emptyList()
                    val text = cursor.getString(3)
                    if (!text.lowercase(java.util.Locale.ROOT).contains(lowerQuery)) continue
                    val code = cursor.getString(0)
                    results.add(
                        VerseSearchResult(
                            bookCode = code,
                            bookName = bookNames[code] ?: code,
                            chapter = cursor.getInt(1),
                            verseNumber = cursor.getString(2),
                            text = text
                        )
                    )
                }
            }
            return results
        }
        val foldedQuery = BibleSearch.foldVietnamese(query)
        if (foldedQuery.length < 2) return emptyList()
        database.rawQuery(
            """
            SELECT v.book_code, v.chapter_number, v.verse_number, v.text
            FROM version_verses v
            JOIN books b ON b.code = v.book_code
            WHERE v.version_code = ?
            ORDER BY b.book_order, v.chapter_number, v.verse_order
            """.trimIndent(),
            arrayOf(versionCode)
        ).use { cursor ->
            while (cursor.moveToNext() && results.size < maxResults) {
                if (isCancelled()) return emptyList()
                val text = cursor.getString(3)
                if (!BibleSearch.foldVietnamese(text).contains(foldedQuery)) continue
                val code = cursor.getString(0)
                results.add(
                    VerseSearchResult(
                        bookCode = code,
                        bookName = bookNames[code] ?: code,
                        chapter = cursor.getInt(1),
                        verseNumber = cursor.getString(2),
                        text = text
                    )
                )
            }
        }
        return results
    }

    private fun englishChapter(audioVersion: String, selection: String, arguments: Array<String>): BibleChapter? {
        return database.rawQuery(
            """
            SELECT c.global_order, c.book_code, b.name, c.chapter_number, c.audio_filename, c.audio_url
            FROM audio_chapters c
            JOIN version_books b ON b.book_code = c.book_code AND b.version_code = 'NIV'
            WHERE c.version_code = ? AND $selection LIMIT 1
            """.trimIndent(), arrayOf(audioVersion, *arguments)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toChapter().copy(audioVersion = audioVersion) else null }
    }

    override fun close() {
        if (database.isOpen) database.close()
    }

    private fun openDatabase(): SQLiteDatabase {
        synchronized(DATABASE_LOCK) { return openDatabaseLocked() }
    }

    private fun openDatabaseLocked(): SQLiteDatabase {
        val target = context.getDatabasePath(DATABASE_NAME)
        val assetSize = context.assets.open(DATABASE_ASSET).use { it.available().toLong() }
        val databasePreferences = context.getSharedPreferences("bibleDatabase", Context.MODE_PRIVATE)
        val installed = context.packageManager.getPackageInfo(context.packageName, 0)
        val assetIdentity = "${installed.lastUpdateTime}:${installed.applicationInfo?.sourceDir}:$assetSize"
        val cachedHash = databasePreferences.getString("assetHash", null)
        val assetHash = if (databasePreferences.getString("assetIdentity", null) == assetIdentity &&
            cachedHash?.matches(Regex("[a-f0-9]{64}")) == true) cachedHash else {
            // Packaged assets cannot change without an APK update. Hash once per installation.
            val digest = MessageDigest.getInstance("SHA-256")
            context.assets.open(DATABASE_ASSET).use { input ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (!target.exists() || target.length() != assetSize ||
            databasePreferences.getString("assetHash", null) != assetHash) {
            target.parentFile?.mkdirs()
            val temporary = File(target.parentFile, "$DATABASE_NAME.tmp")
            context.assets.open(DATABASE_ASSET).use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            if (target.exists() && !target.delete()) {
                throw IllegalStateException("Cannot replace Bible database")
            }
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
        }
        if (cachedHash != assetHash || databasePreferences.getString("assetIdentity", null) != assetIdentity) {
            databasePreferences.edit().putString("assetHash", assetHash).putString("assetIdentity", assetIdentity).apply()
        }
        return SQLiteDatabase.openDatabase(
            target.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
    }

    private fun android.database.Cursor.toChapter(): BibleChapter {
        return BibleChapter(
            globalOrder = getInt(0),
            bookCode = getString(1),
            bookName = getString(2),
            chapter = getInt(3),
            filename = getString(4),
            url = getString(5)
        )
    }

    companion object {
        private const val DATABASE_ASSET = "bible.db"
        private const val DATABASE_NAME = "vie1925.db"
        private val DATABASE_LOCK = Any()
    }
}
