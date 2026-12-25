// SPDX-License-Identifier: GPL-3.0-only

package com.monoboard.app.latin.common

import com.monoboard.app.latin.common.StringUtils.mightBeEmoji
import com.monoboard.app.latin.common.StringUtils.newSingleCodePointString
import com.monoboard.app.latin.settings.SpacingAndPunctuations
import com.monoboard.app.latin.utils.ScriptUtils
import com.monoboard.app.latin.utils.SpacedTokens
import com.monoboard.app.latin.utils.SpannableStringUtils
import com.monoboard.app.latin.utils.TextRange
import java.math.BigInteger
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.max
import kotlin.text.indexOfFirst

fun CharSequence.codePointAt(offset: Int) = Character.codePointAt(this, offset)
fun CharSequence.codePointBefore(offset: Int) = Character.codePointBefore(this, offset)

/** Loops over the codepoints in [text]. Exits when [loop] returns true */
inline fun loopOverCodePoints(text: CharSequence, loop: (cp: Int, charCount: Int) -> Boolean) {
    var offset = 0
    while (offset < text.length) {
        val cp = text.codePointAt(offset)
        val charCount = Character.charCount(cp)
        if (loop(cp, charCount)) return
        offset += charCount
    }
}

/** Loops backwards over the codepoints in [text]. Exits when [loop] returns true */
inline fun loopOverCodePointsBackwards(text: CharSequence, loop: (cp: Int, charCount: Int) -> Boolean) {
    var offset = text.length
    while (offset > 0) {
        val cp = text.codePointBefore(offset)
        val charCount = Character.charCount(cp)
        if (loop(cp, charCount)) return
        offset -= charCount
    }
}

fun nonWordCodePointAndNoSpaceBeforeCursor(text: CharSequence, spacingAndPunctuations: SpacingAndPunctuations): Boolean {
    var space = false
    var nonWordCodePoint = false
    loopOverCodePointsBackwards(text) { cp, _ ->
        if (!space && Character.isWhitespace(cp)) space = true
        // treat double quote like a word codepoint for this function (not great, maybe clarify name or extend list of chars?)
        if (!nonWordCodePoint && !spacingAndPunctuations.isWordCodePoint(cp) && cp != '"'.code) {
            nonWordCodePoint = true
        }
        space && nonWordCodePoint // stop if both are found
    }
    return nonWordCodePoint && !space // return true if a non-word codepoint and no space was found
}

fun hasLetterBeforeLastSpaceBeforeCursor(text: CharSequence): Boolean {
    loopOverCodePointsBackwards(text) { cp, _ ->
        if (Character.isWhitespace(cp)) return false
        else if (Character.isLetter(cp)) return true
        false // continue
    }
    return false
}

/** get the complete emoji at end of [text], considering that emojis can be joined with ZWJ resulting in different emojis */
// todo: this is now only used for tests, do we actually need it?
fun getFullEmojiAtEnd(text: CharSequence): String {
    val lastGrapheme = text.toString().lastGrapheme
    return if (isEmoji(lastGrapheme)) lastGrapheme else ""
}

/**
 *  Returns whether the [text] ends with word codepoint, ignoring all word connectors.
 *  If the [text] is empty (after ignoring word connectors), the method returns false.
 */
fun endsWithWordCodepoint(text: String, spacingAndPunctuations: SpacingAndPunctuations): Boolean {
    if (text.isEmpty()) return false
    var codePoint = Constants.NOT_A_CODE
    loopOverCodePointsBackwards(text) { cp, _ ->
        val isNotWordConnector = !spacingAndPunctuations.isWordConnector(cp)
        if (isNotWordConnector)
            codePoint = cp
        isNotWordConnector
    }
    return codePoint != Constants.NOT_A_CODE && spacingAndPunctuations.isWordCodePoint(codePoint)
}

// todo: simplify... maybe compare with original code?
// todo: this breaks at e.g. э́, but should not
fun getTouchedWordRange(before: CharSequence, after: CharSequence, script: String, spacingAndPunctuations: SpacingAndPunctuations): TextRange {
    // Going backward, find the first breaking point (separator)
    var startIndexInBefore = before.length
    var endIndexInAfter = -1 // todo: clarify why might we want to set it when checking before
    loopOverCodePointsBackwards(before) { codePoint, cpLength ->
        if (!isPartOfCompositionForScript(codePoint, spacingAndPunctuations, script)) {
            if (Character.isWhitespace(codePoint) || !spacingAndPunctuations.mCurrentLanguageHasSpaces)
                return@loopOverCodePointsBackwards true
            // continue to the next whitespace and see whether this contains a sometimesWordConnector
            for (i in startIndexInBefore - 1 downTo 0) {
                val c = before[i]
                if (spacingAndPunctuations.isSometimesWordConnector(c.code)) {
                    // if yes -> whitespace is the index
                    startIndexInBefore = max(StringUtils.charIndexOfLastWhitespace(before).toDouble(), 0.0).toInt()
                    val firstSpaceAfter = StringUtils.charIndexOfFirstWhitespace(after)
                    endIndexInAfter = if (firstSpaceAfter == -1) after.length else firstSpaceAfter - 1
                    return@loopOverCodePointsBackwards true
                } else if (Character.isWhitespace(c)) {
                    // if no, just break normally
                    return@loopOverCodePointsBackwards true
                }
            }
            return@loopOverCodePointsBackwards true
        }
        startIndexInBefore -= cpLength
        false
    }

    // Find last word separator after the cursor
    if (endIndexInAfter == -1) {
        endIndexInAfter = 0
        loopOverCodePoints(after) { codePoint, cpLength ->
            if (!isPartOfCompositionForScript(codePoint, spacingAndPunctuations, script)) {
                if (Character.isWhitespace(codePoint) || !spacingAndPunctuations.mCurrentLanguageHasSpaces)
                    return@loopOverCodePoints true
                // continue to the next whitespace and see whether this contains a sometimesWordConnector
                for (i in endIndexInAfter..<after.length) {
                    val c = after[i]
                    if (spacingAndPunctuations.isSometimesWordConnector(c.code)) {
                        // if yes -> whitespace is next to the index
                        startIndexInBefore = max(StringUtils.charIndexOfLastWhitespace(before), 0)
                        val firstSpaceAfter = StringUtils.charIndexOfFirstWhitespace(after)
                        endIndexInAfter = if (firstSpaceAfter == -1) after.length else firstSpaceAfter - 1
                        return@loopOverCodePoints true
                    } else if (Character.isWhitespace(c)) {
                        // if no, just break normally
                        return@loopOverCodePoints true
                    }
                }
                return@loopOverCodePoints true
            }
            endIndexInAfter += cpLength
            false
        }
    }

    // strip text before "//" (i.e. ignore http and other protocols)
    val beforeConsideringStart = before.substring(startIndexInBefore, before.length)
    val protocolEnd = beforeConsideringStart.lastIndexOf("//")
    if (protocolEnd != -1) startIndexInBefore += protocolEnd + 1

    // we don't want the end characters to be word separators
    while (endIndexInAfter > 0 && spacingAndPunctuations.isWordSeparator(after[endIndexInAfter - 1].code)) {
        --endIndexInAfter
    }
    while (startIndexInBefore < before.length && spacingAndPunctuations.isWordSeparator(before[startIndexInBefore].code)) {
        ++startIndexInBefore
    }

    val hasUrlSpans = SpannableStringUtils.hasUrlSpans(before, startIndexInBefore, before.length)
        || SpannableStringUtils.hasUrlSpans(after, 0, endIndexInAfter)

    // We don't use TextUtils#concat because it copies all spans without respect to their
    // nature. If the text includes a PARAGRAPH span and it has been split, then
    // TextUtils#concat will crash when it tries to concat both sides of it.
    return TextRange(
        SpannableStringUtils.concatWithNonParagraphSuggestionSpansOnly(before, after),
        startIndexInBefore, before.length + endIndexInAfter, before.length,
        hasUrlSpans
    )
}

// actually this should not be in STRING Utils, but only used for getTouchedWordRange
private fun isPartOfCompositionForScript(codePoint: Int, spacingAndPunctuations: SpacingAndPunctuations, script: String) =
    spacingAndPunctuations.isWordConnector(codePoint) // We always consider word connectors part of compositions.
        // Otherwise, it's part of composition if it's part of script and not a separator.
        || (!spacingAndPunctuations.isWordSeparator(codePoint) && ScriptUtils.isLetterPartOfScript(codePoint, script))

/** split the string on the first of consecutive space only, further consecutive spaces are added to the next split */
fun String.splitOnFirstSpacesOnly(): List<String> {
    val out = mutableListOf<String>()
    val sb = StringBuilder()
    var previousSpace = false
    for (c in this) {
        if (c != ' ') {
            sb.append(c)
            previousSpace = false
            continue
        }
        if (!previousSpace) {
            out.add(sb.toString())
            sb.clear()
            previousSpace = true
        } else {
            sb.append(c)
        }
    }
    if (sb.isNotBlank()) out.add(sb.toString())
    return out
}

fun CharSequence.isValidNumber(): Boolean {
    return this.toString().toDoubleOrNull() != null
}

fun String.decapitalize(locale: Locale): String {
    if (isEmpty() || !this[0].isUpperCase()) return this
    return replaceFirstChar { it.lowercase(locale) }
}

fun encodeBase36(string: String): String = BigInteger(string.toByteArray()).toString(36)

fun decodeBase36(string: String) = BigInteger(string, 36).toByteArray().decodeToString()

fun containsValueWhenSplit(string: String?, value: String, split: String): Boolean {
    if (string == null) return false
    return string.split(split).contains(value)
}

/** converts comma-separates character pairs into a list of codepoint-pair-arrays (sorted by first codepoint) */
fun toSortedCodepointArrays(string: String): List<IntArray> {
    val split = string.split(",")
    val list = split.mapTo(mutableListOf()) {
        intArrayOf(it[0].code, it[1].code)
    }
    list.sortBy { it[0] }
    return list
}

/** returns the paired codepoint in the sorted list of pairs, or Constants.NOT_A_CODE */
fun getSecondInSymbolPair(pairs: List<IntArray>, codePoint: Int): Int {
    val i = pairs.binarySearch { it[0].compareTo(codePoint) }
    if (i >= 0) return pairs[i][1]
    return Constants.NOT_A_CODE
}

/** returns whether the text contains a codepoint that might be an emoji */
fun mightBeEmoji(text: CharSequence): Boolean {
    loopOverCodePoints(text) { cp, _ ->
        if (mightBeEmoji(cp)) return true
        false
    }
    return false
}

fun isEmoji(c: Int): Boolean = mightBeEmoji(c) && isEmoji(newSingleCodePointString(c))

/** returns whether the text is a single emoji or a single regional indicator */
fun isEmoji(text: CharSequence): Boolean = text.isSingleRegionalIndicator // not recognized by singleEmojiRegex
        || (text.toString().isSingleGrapheme && mightBeEmoji(text) && text.matches(singleEmojiRegex))

private val CharSequence.isSingleRegionalIndicator: Boolean
    get() = length == 2 && Character.codePointAt(this, 0) in 0x1F1E6..0x1F1FF

// from https://github.com/chattymin/Pebble/blob/main/pebble/src/main/java/com/chattymin/pebble/LocalBreakIterator.kt, Apache-2.0 license
// there is more potentially useful code like String.graphemeLength (should be graphemeCount though)
private val LocalBreakIterator = ThreadLocal<BreakIterator>().apply {
    // this is always Locale.ROOT, but (Android Studio) testing on all available key labels showed no difference by locale
    // maybe this works better with android.icu.text.BreakIterator, but that one requires API24
    set(BreakIterator.getCharacterInstance(Locale.ROOT))
}

private val localBreakIterator: BreakIterator = LocalBreakIterator.get() ?: initBreakIterator()

private fun initBreakIterator() = BreakIterator.getCharacterInstance(Locale.ROOT).also {
    LocalBreakIterator.set(it)
}

val String.isSingleGrapheme: Boolean get() {
    if (isEmpty()) return false
    if (length == 1) return true

    val result = runCatching<Boolean> {
        val iterator = localBreakIterator
        iterator.setText(this)
        iterator.next()
        if (iterator.next() != BreakIterator.DONE) return false
        // we have a single grapheme, but " 🏼" is detected as single grapheme which we don't want
        return if (isSingleRegionalIndicator) true // standalone regional indicator (🇦–🇿): one code point
        else if ('\uD83C' !in this) true // does not contain skin tone
        else singleEmojiRegex.matches(this) // single grapheme only if it's a single emoji
    }
    // got IllegalArgumentException: Invalid index on iterator.next()
    return result.getOrDefault(false)
}

val String.lastGrapheme: String get() {
    if (length <= 1) return this

    val iterator = localBreakIterator
    iterator.setText(this)
    val res = substring(iterator.preceding(length))
    val tone = res.indexOfFirst { it == '\uD83C' }
    return if (tone == -1 || singleEmojiRegex.matches(res)) res
    else res.substring(tone) // " 🏼" is detected as single grapheme, but we don't want this
}

/** translates a move of [steps] graphemes in [text] to character count */
fun moveStepsToCharCount(text: CharSequence, steps: Int): Int {
    if (steps == 0) return 0
    val iterator = localBreakIterator
    iterator.setText(text.toString())
    if (steps > 0) {
        repeat(steps) { iterator.next() }
        return if (iterator.current() == BreakIterator.DONE) text.length
        else iterator.current()
    } else {
        iterator.last()
        repeat(-steps) { iterator.previous() }
        return if (iterator.current() == BreakIterator.DONE) -text.length
        else iterator.current() - text.length
    }
}

private const val GRAPHEME_LINE_BREAK = 0
private const val GRAPHEME_WHITESPACE = 1
private const val GRAPHEME_WORD = 2
private const val GRAPHEME_PUNCT = 3
private const val GRAPHEME_OTHER = 4

private class Grapheme(val start: Int, val codePoint: Int, val kind: Int)

/**
 * Translates a move of [steps] word units from [fromIndex] in [text] to the resulting index.
 *
 * One step moves over exactly one token, where tokens are recognized the way a regex
 * tokenizer would recognize them (see [getWordStepBoundaries]):
 * - a word: a run of letters/digits/combining marks/`_` (connector punctuation), allowing
 *   an apostrophe or hyphen *between* word characters (`don't`, `well-known`,
 *   `snake_case` stay one word) and a decimal point between digits (`3.14`);
 * - a symbol element: a maximal run of punctuation/symbol graphemes, treated as literal
 *   text and as a step of its own (`**`, `](`, `->`, `##`, `...`, `==`);
 * - any other grapheme (e.g. an emoji sequence): a single grapheme cluster, never torn.
 *
 * So a markdown element or a piece of code is never deleted all at once, and several
 * elements are never merged into one step: `**bold**` steps over `**`, `bold`, `**`;
 * `[text](url)` over `[`, `text`, `](`, `url`, `)`; `func(a, b)` over `func`, `(`, `a`,
 * `,`, `b`, `)`. Whitespace after a token rides along with that token's step (it is not a
 * step of its own). Line starts (the index right after a `\n`/`\r`) are hard boundaries:
 * a step lands on every line start instead of jumping over the start of a line, and no
 * token spans lines.
 */
fun moveWordStepsToIndex(text: CharSequence, fromIndex: Int, steps: Int): Int {
    if (steps == 0 || text.isEmpty()) return fromIndex.coerceIn(0, text.length)
    val boundaries = getWordStepBoundaries(text)
    var index = fromIndex.coerceIn(0, text.length)
    if (steps > 0) {
        repeat(steps) {
            val next = boundaries.firstOrNull { it > index } ?: return index
            index = next
            if (index == text.length) return index
        }
    } else {
        repeat(-steps) {
            val previous = boundaries.lastOrNull { it < index } ?: return index
            index = previous
            if (index == 0) return index
        }
    }
    return index
}

private fun graphemeKind(codePoint: Int): Int {
    val type = Character.getType(codePoint)
    return when {
        codePoint == '\n'.code || codePoint == '\r'.code -> GRAPHEME_LINE_BREAK
        Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) -> GRAPHEME_WHITESPACE
        // emoji grapheme clusters (ZWJ/skin-tone sequences) are single tokens, checked
        // before punctuation/symbol runs because their code points are symbols too
        mightBeEmoji(codePoint) -> GRAPHEME_OTHER
        Character.isLetterOrDigit(codePoint)
            || type == Character.NON_SPACING_MARK.toInt()
            || type == Character.COMBINING_SPACING_MARK.toInt()
            || type == Character.ENCLOSING_MARK.toInt()
            || type == Character.CONNECTOR_PUNCTUATION.toInt() -> GRAPHEME_WORD
        type == Character.DASH_PUNCTUATION.toInt()
            || type == Character.START_PUNCTUATION.toInt()
            || type == Character.END_PUNCTUATION.toInt()
            || type == Character.OTHER_PUNCTUATION.toInt()
            || type == Character.INITIAL_QUOTE_PUNCTUATION.toInt()
            || type == Character.FINAL_QUOTE_PUNCTUATION.toInt()
            || type == Character.MATH_SYMBOL.toInt()
            || type == Character.CURRENCY_SYMBOL.toInt()
            || type == Character.MODIFIER_SYMBOL.toInt()
            || type == Character.OTHER_SYMBOL.toInt() -> GRAPHEME_PUNCT
        else -> GRAPHEME_OTHER
    }
}

/** Whether [cp] may appear *inside* a word token, between the word code points [before] and [after]. */
private fun isIntraWordConnector(cp: Int, before: Int, after: Int): Boolean = when (cp) {
    '\''.code, '’'.code, '-'.code, '‐'.code, '‑'.code -> true // don't, well-known
    '.'.code -> Character.isDigit(before) && Character.isDigit(after) // 3.14
    else -> false
}

private fun getWordStepBoundaries(text: CharSequence): IntArray {
    val fullText = text.toString()
    val boundaries = sortedSetOf(0, fullText.length)

    // Split into grapheme clusters first so emoji sequences are never torn apart, then
    // group clusters into tokens by kind.
    val graphemes = ArrayList<Grapheme>()
    val iterator = localBreakIterator
    iterator.setText(fullText)
    var pos = iterator.first()
    while (pos != BreakIterator.DONE) {
        val end = iterator.next()
        if (end == BreakIterator.DONE) break
        val cp = fullText.codePointAt(pos)
        val kind = graphemeKind(cp)
        graphemes.add(Grapheme(pos, cp, kind))
        if (kind == GRAPHEME_LINE_BREAK
            // don't add a line start between '\r' and '\n' of a CRLF pair if the
            // iterator happened to split them into separate graphemes
            && !(cp == '\r'.code && end < fullText.length && fullText[end] == '\n')
        ) {
            boundaries.add(end)
        }
        pos = end
    }

    var i = 0
    while (i < graphemes.size) {
        val grapheme = graphemes[i]
        when (grapheme.kind) {
            GRAPHEME_WORD -> {
                boundaries.add(grapheme.start)
                i++
                while (true) {
                    while (i < graphemes.size && graphemes[i].kind == GRAPHEME_WORD) i++
                    val connector = graphemes.getOrNull(i)
                    val following = graphemes.getOrNull(i + 1)
                    if (connector == null || following == null || following.kind != GRAPHEME_WORD
                        || !isIntraWordConnector(connector.codePoint, graphemes[i - 1].codePoint, following.codePoint)
                    ) break
                    i++ // consume the intra-word connector; loop then consumes the next word run
                }
            }
            GRAPHEME_PUNCT -> {
                boundaries.add(grapheme.start)
                i++
                while (i < graphemes.size && graphemes[i].kind == GRAPHEME_PUNCT) i++
            }
            GRAPHEME_OTHER -> {
                boundaries.add(grapheme.start)
                i++
            }
            else -> i++ // whitespace/line breaks ride along with the preceding token
        }
    }
    return boundaries.toIntArray()
}

fun String.splitOnWhitespace() = SpacedTokens(this).toList()

fun stripTrailingSeparatorsAndConnectors(word: String, spacingAndPunctuations: SpacingAndPunctuations): String {
    var end = word.length
    loopOverCodePointsBackwards(word) { cp, l ->
        if (!spacingAndPunctuations.isWordSeparator(cp) && !spacingAndPunctuations.isWordConnector(cp))
            return@loopOverCodePointsBackwards true
        end -= l
        false
    }
    return if (end == word.length) word else word.substring(0, end)
}
