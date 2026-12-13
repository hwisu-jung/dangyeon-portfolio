package com.example.ui.screens.report

private const val ZERO_WIDTH_BREAK = '\u200B'

/**
 * Adds invisible break opportunities between Korean syllables so narrow report
 * columns can wrap cleanly without stretching the spaces between words.
 */
internal fun String.withFlexibleKoreanLineBreaks(): String = buildString(length * 2) {
    this@withFlexibleKoreanLineBreaks.forEach { character ->
        append(character)
        if (character.code in 0xAC00..0xD7A3) {
            append(ZERO_WIDTH_BREAK)
        }
    }
}
