package com.zohan.nghekinhthanh1925

import android.graphics.Color

enum class ReaderThemeMode(val key: String) {
    LIGHT("light"),
    SEPIA("sepia"),
    DARK("dark");

    val isDark: Boolean get() = this == DARK

    companion object {
        fun parse(raw: String?): ReaderThemeMode = when (raw) {
            "dark" -> DARK
            "sepia" -> SEPIA
            else -> LIGHT
        }
    }
}

data class ReaderPalette(
    val mode: ReaderThemeMode,
    val background: Int,
    val surface: Int,
    val text: Int,
    val muted: Int,
    val border: Int,
    val selection: Int,
    val accent: Int,
    val emphasis: Int,
    val highlightYellow: Int,
    val highlightGreen: Int,
    val highlightBlue: Int,
    val swatchYellow: Int,
    val swatchGreen: Int,
    val swatchBlue: Int
) {
    fun highlightColor(highlight: VerseHighlight): Int = when (highlight) {
        VerseHighlight.YELLOW -> highlightYellow
        VerseHighlight.GREEN -> highlightGreen
        VerseHighlight.BLUE -> highlightBlue
        VerseHighlight.NONE -> Color.TRANSPARENT
    }

    fun swatchColor(highlight: VerseHighlight): Int = when (highlight) {
        VerseHighlight.YELLOW -> swatchYellow
        VerseHighlight.GREEN -> swatchGreen
        VerseHighlight.BLUE -> swatchBlue
        VerseHighlight.NONE -> Color.TRANSPARENT
    }

    companion object {
        fun forTheme(mode: ReaderThemeMode): ReaderPalette = when (mode) {
            ReaderThemeMode.DARK -> ReaderPalette(
                mode = mode,
                background = Color.rgb(18, 18, 18),
                surface = Color.rgb(30, 30, 30),
                text = Color.rgb(238, 238, 238),
                muted = Color.rgb(183, 183, 183),
                border = Color.rgb(66, 66, 66),
                selection = Color.rgb(65, 65, 65),
                accent = Color.rgb(190, 40, 45),
                emphasis = Color.rgb(255, 156, 159),
                highlightYellow = Color.rgb(74, 66, 26),
                highlightGreen = Color.rgb(30, 61, 38),
                highlightBlue = Color.rgb(28, 52, 77),
                swatchYellow = Color.rgb(240, 198, 68),
                swatchGreen = Color.rgb(102, 187, 118),
                swatchBlue = Color.rgb(94, 166, 236)
            )
            ReaderThemeMode.SEPIA -> ReaderPalette(
                mode = mode,
                background = Color.rgb(246, 239, 226),
                surface = Color.rgb(239, 230, 213),
                text = Color.rgb(43, 33, 24),
                muted = Color.rgb(110, 93, 78),
                border = Color.rgb(216, 204, 184),
                selection = Color.rgb(228, 215, 192),
                accent = Color.rgb(168, 50, 45),
                emphasis = Color.rgb(168, 50, 45),
                highlightYellow = Color.rgb(239, 224, 168),
                highlightGreen = Color.rgb(220, 232, 206),
                highlightBlue = Color.rgb(216, 228, 235),
                swatchYellow = Color.rgb(234, 190, 56),
                swatchGreen = Color.rgb(106, 178, 114),
                swatchBlue = Color.rgb(96, 158, 218)
            )
            ReaderThemeMode.LIGHT -> ReaderPalette(
                mode = mode,
                background = Color.rgb(250, 250, 250),
                surface = Color.WHITE,
                text = Color.rgb(31, 31, 31),
                muted = Color.rgb(103, 103, 103),
                border = Color.rgb(226, 226, 226),
                selection = Color.rgb(230, 230, 230),
                accent = Color.rgb(190, 40, 45),
                emphasis = Color.rgb(190, 40, 45),
                highlightYellow = Color.rgb(255, 243, 184),
                highlightGreen = Color.rgb(222, 244, 220),
                highlightBlue = Color.rgb(220, 238, 255),
                swatchYellow = Color.rgb(242, 198, 58),
                swatchGreen = Color.rgb(104, 188, 118),
                swatchBlue = Color.rgb(94, 164, 234)
            )
        }
    }
}
