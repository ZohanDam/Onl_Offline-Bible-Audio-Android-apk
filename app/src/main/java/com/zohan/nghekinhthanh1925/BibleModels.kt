package com.zohan.nghekinhthanh1925

data class BibleBook(
    val order: Int,
    val code: String,
    val name: String,
    val testament: String,
    val chapterCount: Int
)

data class BibleChapter(
    val globalOrder: Int,
    val bookCode: String,
    val bookName: String,
    val chapter: Int,
    val filename: String,
    val url: String,
    val audioVersion: String = "VIE1925"
) {
    val downloadKey: Int get() = when (audioVersion) {
        "NIV" -> 1_000_000 + globalOrder
        "NIVUK" -> 2_000_000 + globalOrder
        else -> globalOrder
    }
    val positionKey: String get() = if (audioVersion == "VIE1925") "position_$globalOrder"
        else "position_${audioVersion}_$globalOrder"
}

val ENGLISH_AUDIO_VERSIONS = listOf("NIVUK", "NIV")

fun audioVersionForText(textVersion: String, englishAudioVersion: String = "NIVUK"): String =
    if (textVersion == "NIV") englishAudioVersion.takeIf { it in ENGLISH_AUDIO_VERSIONS } ?: "NIVUK" else "VIE1925"

fun audioMatchesText(textVersion: String, audioVersion: String): Boolean =
    if (textVersion == "NIV") audioVersion in ENGLISH_AUDIO_VERSIONS else audioVersion == "VIE1925"

fun textVersionForAudio(audioVersion: String): String = if (audioVersion in ENGLISH_AUDIO_VERSIONS) "NIV" else "VIE1925"

fun audioRecordingName(audioVersion: String): String = when (audioVersion) {
    "NIVUK" -> "NIVUK · David Suchet"
    "NIV" -> "NIV · Max McLean"
    else -> "VIE1925"
}

data class BibleVerse(
    val number: String,
    val text: String
)

data class BibleTextVersion(
    val code: String,
    val title: String,
    val copyrightNotice: String,
    val sourceUrl: String
)

data class DownloadSummary(
    val downloaded: Int,
    val queued: Int,
    val running: Int,
    val failed: Int,
    val downloadedBytes: Long
)
