package com.zohan.nghekinhthanh1925

import java.text.Normalizer
import java.util.Locale

data class ReferenceMatch(
    val bookCode: String,
    val bookName: String,
    val chapter: Int,
    val verseNumber: String? = null
)

data class VerseSearchResult(
    val bookCode: String,
    val bookName: String,
    val chapter: Int,
    val verseNumber: String,
    val text: String
)

data class ParallelVerse(
    val primary: BibleVerse,
    val secondaryText: String?
)

object BibleSearch {
    private val REFERENCE_PATTERN = Regex("^(.+?)\\s+(\\d+)(?:\\s*[:.\\s]\\s*(\\d+))?\\s*$")

    private val EXTRA_ALIASES: Map<String, List<String>> = mapOf(
        "GEN" to listOf("stk", "sang the", "sang the ky", "gen", "ge"),
        "EXO" to listOf("xuat", "xuat e", "ex", "exo"),
        "LEV" to listOf("le vi", "lv", "lev"),
        "NUM" to listOf("dan so", "ds", "num", "nu"),
        "DEU" to listOf("phuc truyen", "ptl", "deut", "dt"),
        "JOS" to listOf("gio sue", "gs", "josh"),
        "JDG" to listOf("cac quan xet", "quan xet", "judg"),
        "RUT" to listOf("ru to", "ruth"),
        "1SA" to listOf("1sa", "1 sa", "1 sam", "1 samuen"),
        "2SA" to listOf("2sa", "2 sa", "2 sam", "2 samuen"),
        "1KI" to listOf("1vua", "1 vua", "1kgs", "1 kgs", "1 ki"),
        "2KI" to listOf("2vua", "2 vua", "2kgs", "2 kgs", "2 ki"),
        "1CH" to listOf("1sk", "1 su ky", "1chr", "1 chr"),
        "2CH" to listOf("2sk", "2 su ky", "2chr", "2 chr"),
        "EZR" to listOf("exo ra", "exora", "ezra"),
        "NEH" to listOf("ne he mi", "nehemi", "neh"),
        "EST" to listOf("e xo te", "exote", "esth"),
        "JOB" to listOf("giop", "job"),
        "PSA" to listOf("tv", "tt", "thi", "thi thien", "ps", "psa", "psalm", "psalms"),
        "PRO" to listOf("cn", "cham ngon", "prov", "pr"),
        "ECC" to listOf("truyen dao", "td", "eccl", "ecc"),
        "SNG" to listOf("nha ca", "nc", "song", "sos"),
        "ISA" to listOf("esai", "e sai", "isa"),
        "JER" to listOf("gieremi", "gie re mi", "jer"),
        "LAM" to listOf("ca thuong", "lam"),
        "EZK" to listOf("exechien", "e xe chien", "ezek"),
        "DAN" to listOf("danien", "da ni en", "dan"),
        "HOS" to listOf("hose", "ho se", "hos"),
        "JOL" to listOf("gioen", "gio en", "joel"),
        "AMO" to listOf("amot", "a mot", "amos"),
        "OBA" to listOf("apdia", "ap dia", "obad"),
        "JON" to listOf("giona", "gio na", "jonah"),
        "MIC" to listOf("miche", "mi che", "mic"),
        "NAM" to listOf("nahum", "na hum", "nah"),
        "HAB" to listOf("habacuc", "ha ba cuc", "hab"),
        "ZEP" to listOf("sophoni", "so pho ni", "zeph"),
        "HAG" to listOf("aghai", "a ghai", "hag"),
        "ZEC" to listOf("xachari", "xa cha ri", "zech"),
        "MAL" to listOf("malachi", "ma la chi", "mal"),
        "MAT" to listOf("mt", "mathio", "ma thi o", "matt", "mat"),
        "MRK" to listOf("mc", "mac", "mk", "mark"),
        "LUK" to listOf("lc", "luca", "lu ca", "lk", "luke"),
        "JHN" to listOf("ga", "giang", "jn", "john"),
        "ACT" to listOf("cv", "cong vu", "acts"),
        "ROM" to listOf("rm", "roma", "ro ma", "rom"),
        "1CO" to listOf("1cr", "1co", "1 cor", "1 corintho", "1 co rinh to"),
        "2CO" to listOf("2cr", "2co", "2 cor", "2 corintho", "2 co rinh to"),
        "GAL" to listOf("gl", "galati", "ga la ti", "gal"),
        "EPH" to listOf("ep", "epheso", "e phe so", "eph"),
        "PHP" to listOf("ph", "philip", "phi lip", "phil"),
        "COL" to listOf("cl", "colose", "co lo se", "col"),
        "1TH" to listOf("1tx", "1th", "1 thess", "1 tesalonica", "1 te sa lo ni ca"),
        "2TH" to listOf("2tx", "2th", "2 thess", "2 tesalonica", "2 te sa lo ni ca"),
        "1TI" to listOf("1ti", "1 tim", "1 timothe", "1 ti mo the"),
        "2TI" to listOf("2ti", "2 tim", "2 timothe", "2 ti mo the"),
        "TIT" to listOf("tit", "titus"),
        "PHM" to listOf("phm", "philemon", "phi le mon", "phlm"),
        "HEB" to listOf("heb", "heboro", "he bo ro"),
        "JAS" to listOf("gia co", "giaco", "jas", "james"),
        "1PE" to listOf("1phi", "1ph", "1pe", "1 pet", "1 phiero", "1 phie ro"),
        "2PE" to listOf("2phi", "2ph", "2pe", "2 pet", "2 phiero", "2 phie ro"),
        "1JN" to listOf("1ga", "1jn", "1 john", "1 giang"),
        "2JN" to listOf("2ga", "2jn", "2 john", "2 giang"),
        "3JN" to listOf("3ga", "3jn", "3 john", "3 giang"),
        "JUD" to listOf("giude", "giu de", "jude"),
        "REV" to listOf("kh", "khai huyen", "rev", "revelation")
    )

    fun foldVietnamese(input: String): String {
        val out = StringBuilder(input.length)
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        for (i in decomposed.indices) {
            val ch = decomposed[i]
            when {
                ch == 'đ' || ch == 'Đ' -> out.append('d')
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
                ch == '-' || ch == '–' || ch == '—' -> out.append(' ')
                else -> out.append(ch.lowercaseChar())
            }
        }
        return collapseSpaces(out.toString())
    }

    fun hasNonAscii(input: String): Boolean {
        for (i in input.indices) {
            if (input[i].code > 127) return true
        }
        return false
    }

    fun parseReference(
        rawQuery: String,
        books: List<BibleBook>,
        allBookNames: Map<String, List<String>>
    ): ReferenceMatch? {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return null

        val match = REFERENCE_PATTERN.matchEntire(trimmed)
        val bookQuery: String
        val chapterNumber: Int
        val verseNumber: String?

        if (match != null) {
            bookQuery = match.groupValues[1].trim()
            chapterNumber = match.groupValues[2].toIntOrNull() ?: return null
            verseNumber = match.groupValues[3].takeIf { it.isNotEmpty() }
        } else {
            bookQuery = trimmed
            chapterNumber = 1
            verseNumber = null
        }

        val normalizedQuery = foldVietnamese(bookQuery)
        if (normalizedQuery.isEmpty()) return null
        val compactQuery = normalizedQuery.replace(" ", "")

        var prefixCandidate: BibleBook? = null
        for (book in books) {
            val aliases = buildList {
                add(book.code.lowercase(Locale.ROOT))
                add(foldVietnamese(book.name))
                allBookNames[book.code]?.forEach { add(foldVietnamese(it)) }
                EXTRA_ALIASES[book.code]?.forEach { add(it) }
            }
            for (alias in aliases) {
                val compactAlias = alias.replace(" ", "")
                if (alias == normalizedQuery || compactAlias == compactQuery) {
                    if (chapterNumber !in 1..book.chapterCount) return null
                    return ReferenceMatch(book.code, book.name, chapterNumber, verseNumber)
                }
                if (prefixCandidate == null && normalizedQuery.length >= 2 &&
                    (alias.startsWith(normalizedQuery) || compactAlias.startsWith(compactQuery))
                ) {
                    prefixCandidate = book
                }
            }
        }

        val fallback = prefixCandidate ?: return null
        if (chapterNumber !in 1..fallback.chapterCount) return null
        return ReferenceMatch(fallback.code, fallback.name, chapterNumber, verseNumber)
    }

    fun alignParallelVerses(
        primary: List<BibleVerse>,
        secondary: List<BibleVerse>
    ): List<ParallelVerse> {
        if (secondary.isEmpty()) return primary.map { ParallelVerse(it, null) }
        val byExact = secondary.associateBy { it.number }
        val secondaryRanges = secondary.map { it to parseVerseNumbers(it.number) }
        return primary.map { verse ->
            val exact = byExact[verse.number]
            if (exact != null) {
                ParallelVerse(verse, exact.text)
            } else {
                val numbers = parseVerseNumbers(verse.number)
                val matched = if (numbers.isEmpty()) emptyList() else {
                    secondaryRanges.filter { (_, range) -> range.any { it in numbers } }.map { it.first }
                }
                val text = matched.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.text }
                ParallelVerse(verse, text)
            }
        }
    }

    fun matchesVerseNumber(verseNumber: String, requested: String): Boolean {
        if (verseNumber == requested) return true
        val target = requested.toIntOrNull() ?: return false
        return target in parseVerseNumbers(verseNumber)
    }

    fun formatVerseRange(verseNumbers: List<String>): String {
        if (verseNumbers.isEmpty()) return ""
        if (verseNumbers.size == 1) return verseNumbers.first()
        val parsed = verseNumbers.map { it.toIntOrNull() }
        if (parsed.any { it == null }) return verseNumbers.joinToString(", ")
        val nums = parsed.filterNotNull().distinct().sorted()
        val ranges = mutableListOf<String>()
        var start = nums.first()
        var prev = start
        for (i in 1 until nums.size) {
            val current = nums[i]
            if (current == prev + 1) {
                prev = current
            } else {
                ranges.add(if (start == prev) "$start" else "$start-$prev")
                start = current
                prev = current
            }
        }
        ranges.add(if (start == prev) "$start" else "$start-$prev")
        return ranges.joinToString(", ")
    }

    fun formatSelectionQuote(
        bookName: String,
        chapter: Int,
        versionCode: String,
        secondaryVersionCode: String?,
        entries: List<ParallelVerse>
    ): String {
        if (entries.isEmpty()) return ""
        val range = formatVerseRange(entries.map { it.primary.number })
        val reference = "$bookName $chapter:$range"
        if (entries.size == 1) {
            val entry = entries.first()
            return buildString {
                append("\"${entry.primary.text}\"\n— $reference ($versionCode)")
                if (!secondaryVersionCode.isNullOrBlank() && !entry.secondaryText.isNullOrBlank()) {
                    append("\n\n\"${entry.secondaryText}\"\n— $reference ($secondaryVersionCode)")
                }
            }
        }
        return buildString {
            entries.forEachIndexed { index, entry ->
                append("${entry.primary.number}  ${entry.primary.text}")
                if (!secondaryVersionCode.isNullOrBlank() && !entry.secondaryText.isNullOrBlank()) {
                    append("\n${entry.secondaryText}")
                }
                if (index != entries.lastIndex) append("\n\n")
            }
            val versionTag = if (!secondaryVersionCode.isNullOrBlank()) "$versionCode / $secondaryVersionCode" else versionCode
            append("\n— $reference ($versionTag)")
        }
    }

    private fun parseVerseNumbers(label: String): Set<Int> {
        val result = LinkedHashSet<Int>()
        label.split(',').forEach { part ->
            val piece = part.trim()
            val dash = piece.indexOf('-')
            if (dash > 0) {
                val start = piece.substring(0, dash).trim().toIntOrNull()
                val end = piece.substring(dash + 1).trim().toIntOrNull()
                if (start != null && end != null && start <= end && end - start <= 20) {
                    for (n in start..end) result.add(n)
                }
            } else {
                piece.toIntOrNull()?.let(result::add)
            }
        }
        return result
    }

    private fun collapseSpaces(input: String): String {
        val out = StringBuilder(input.length)
        var lastSpace = true
        for (i in input.indices) {
            val ch = input[i]
            if (ch.isWhitespace()) {
                if (!lastSpace) {
                    out.append(' ')
                    lastSpace = true
                }
            } else {
                out.append(ch)
                lastSpace = false
            }
        }
        if (out.isNotEmpty() && out[out.length - 1] == ' ') out.setLength(out.length - 1)
        return out.toString()
    }
}
