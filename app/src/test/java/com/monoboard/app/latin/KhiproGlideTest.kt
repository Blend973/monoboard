// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.latin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.monoboard.app.event.KhiproEngine
import com.monoboard.app.latin.SuggestedWords.SuggestedWordInfo
import com.monoboard.app.latin.common.ComposedData
import com.monoboard.app.latin.dictionary.Dictionary
import com.monoboard.app.latin.settings.Defaults
import com.monoboard.app.latin.settings.SettingsValuesForSuggestion
import com.monoboard.app.latin.utils.DictionaryInfoUtils
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class KhiproGlideTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext<Context>()
    private val specText: String by lazy {
        context.assets.open("bn-khipro.mim").bufferedReader().use { it.readText() }
    }
    private val engine: KhiproEngine by lazy { KhiproEngine(specText) }

    @Test fun engineSpotCases() {
        assertEquals("বাংলাদেশ", engine.convert("baxladesh"))
        assertEquals("এখন", engine.convert("ekhn"))
        assertEquals("এখন", engine.convert("ekhon"))
        assertEquals("ঢাকা", engine.convert("dffaka"))
        assertEquals("র্ক", engine.convert("rqqk"))
        assertEquals("চাঁদ", engine.convert("ca/d"))
        assertEquals("\u09DF", engine.convert("y"))
    }

    @Test fun convertAndDedupeKeepsBestScorePerBengaliWord() {
        val source = TestDict(Locale.forLanguageTag("bn-BD"))
        fun info(word: String, score: Int) = SuggestedWordInfo(
            word, "", score, SuggestedWordInfo.KIND_CORRECTION, source,
            SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE
        )
        val result = DictionaryFacilitatorImpl.convertAndDedupe(
            listOf(info("ekhon", 120), info("baxladesh", 100), info("ekhn", 140)),
            engine
        )
        assertEquals(listOf("এখন", "বাংলাদেশ"), result.map { it.mWord })
        assertEquals(listOf(140, 100), result.map { it.mScore })
    }

    @Test fun khiproCombiningRulesDetection() {
        assertTrue(DictionaryFacilitatorImpl.isKhiproCombiningRules("bn_khipro"))
        assertFalse(DictionaryFacilitatorImpl.isKhiproCombiningRules(null))
        assertFalse(DictionaryFacilitatorImpl.isKhiproCombiningRules(""))
        assertFalse(DictionaryFacilitatorImpl.isKhiproCombiningRules("other"))
    }

    @Test fun gestureDefaultsAreOptInAndSpaceAwareOff() {
        // P4 on-device accuracy gates are pending; Khipro glide typing stays opt-in.
        assertFalse(Defaults.PREF_KHIPRO_GESTURE)
        assertFalse(Defaults.PREF_GESTURE_SPACE_AWARE)
    }

    @Test fun assetsDictionaryListHidesKhiproGlideDictionary() {
        val list = DictionaryInfoUtils.getAssetsDictionaryList(context)
        assertTrue(list != null)
        assertFalse(list!!.contains(DictionaryInfoUtils.KHIPRO_GLIDE_DICT_FILE_NAME))
        assertTrue(list.contains("main_bn.dict"))
    }

    @Test fun shippedGlideDictionaryLoadsAndSampleRoundTrips() {
        val glide = parseStaticDict(context.assets.open("dicts/khipro_bn.dict").use { it.readBytes() })
        assertEquals(202, glide.version)
        assertEquals("bn_BD", glide.attributes["locale"])
        assertEquals("khipro:bn", glide.attributes["dictionary"])
        assertTrue(glide.entries.size > 100_000)

        val main = parseStaticDict(context.assets.open("dicts/main_bn.dict").use { it.readBytes() })
        val mainWords = main.entries.mapTo(HashSet()) { it.first }
        val sample = glide.entries.shuffled(Random(42)).take(2000)
        for ((spelling, _) in sample) {
            assertTrue(spelling.all { it in 'a'..'z' || it == '/' }, "unexpected key in $spelling")
            val converted = engine.convert(spelling)
            assertTrue(converted in mainWords, "$spelling -> $converted is not in main_bn.dict")
        }
    }

    private class TestDict(locale: Locale) : Dictionary(Dictionary.TYPE_MAIN, locale) {
        override fun getSuggestions(
            composedData: ComposedData?,
            ngramContext: NgramContext?,
            proximityInfoHandle: Long,
            settingsValuesForSuggestion: SettingsValuesForSuggestion?,
            sessionId: Int,
            weightForLocale: Float,
            inOutWeightOfLangModelVsSpatialModel: FloatArray?
        ): ArrayList<SuggestedWordInfo> = ArrayList()

        override fun isInDictionary(word: String?): Boolean = false
    }

    private data class ParsedDict(
        val version: Int,
        val attributes: Map<String, String>,
        val entries: List<Pair<String, Int>>
    )

    private fun parseStaticDict(b: ByteArray): ParsedDict {
        fun u8(p: Int) = b[p].toInt() and 0xFF
        fun u16(p: Int) = (u8(p) shl 8) or u8(p + 1)
        fun u24(p: Int) = (u8(p) shl 16) or (u8(p + 1) shl 8) or u8(p + 2)
        fun u32(p: Int) = (u24(p) shl 8) or u8(p + 3)
        require(u32(0) == 0x9BC13AFE.toInt())
        val version = u16(4)
        val headerSize = u32(8)
        fun readString(start: Int, table: IntArray?): Pair<String, Int> {
            val sb = StringBuilder()
            var p = start
            while (true) {
                val first = u8(p)
                if (first < 0x20) {
                    if (first == 0x1F) { p++; break }
                    val cp = (first shl 16) or (u8(p + 1) shl 8) or u8(p + 2)
                    p += 3
                    sb.appendCodePoint(cp)
                } else {
                    val cp = table?.getOrNull(first - 0x20) ?: first
                    p++
                    sb.appendCodePoint(cp)
                }
            }
            return sb.toString() to p
        }
        val attrs = LinkedHashMap<String, String>()
        var pos = 12
        while (pos < headerSize) {
            val kr = readString(pos, null); val key = kr.first; pos = kr.second
            if (pos >= headerSize) break
            val vr = readString(pos, null); val value = vr.first; pos = vr.second
            attrs[key] = value
        }
        val table = attrs["codePointTable"]?.let { s ->
            IntArray(s.length) { s.codePointAt(it) }
        }
        val entries = ArrayList<Pair<String, Int>>()
        val visited = HashSet<Int>()
        fun parseArray(arrayPos: Int, prefix: String) {
            if (!visited.add(arrayPos)) return
            var p = arrayPos
            val first = u8(p++)
            val count = if (first < 0x80) first else ((first and 0x7F) shl 8) or u8(p++)
            repeat(count) {
                val flags = u8(p++)
                val sb = StringBuilder()
                fun readCp(): Int {
                    val fb = u8(p)
                    return if (fb < 0x20) {
                        if (fb == 0x1F) {
                            p++
                            -1
                        } else {
                            val cp = (fb shl 16) or (u8(p + 1) shl 8) or u8(p + 2)
                            p += 3
                            cp
                        }
                    } else {
                        p++
                        table?.getOrNull(fb - 0x20) ?: fb
                    }
                }
                if ((flags and 0x20) != 0) {
                    while (true) {
                        val cp = readCp()
                        if (cp < 0) break
                        sb.appendCodePoint(cp)
                    }
                } else {
                    val cp = readCp()
                    if (cp >= 0) sb.appendCodePoint(cp)
                }
                val word = prefix + sb
                val terminal = (flags and 0x10) != 0
                val freq = if (terminal) u8(p++) else -1
                var childrenPos = -1
                val addrType = flags and 0xC0
                if (addrType != 0) {
                    val base = p
                    val off = when (addrType) {
                        0x40 -> u8(p++)
                        0x80 -> u16(p).also { p += 2 }
                        0xC0 -> u24(p).also { p += 3 }
                        else -> 0
                    }
                    childrenPos = base + off
                }
                if ((flags and 0x08) != 0) {
                    val size = u16(p)
                    p += size
                }
                if ((flags and 0x04) != 0) {
                    var more: Boolean
                    do {
                        val bf = u8(p++)
                        p += when (bf and 0x30) {
                            0x10 -> 1
                            0x20 -> 2
                            0x30 -> 3
                            else -> 0
                        }
                        more = (bf and 0x80) != 0
                    } while (more)
                }
                if (terminal) entries.add(word to freq)
                if (childrenPos >= 0) parseArray(childrenPos, word)
            }
        }
        parseArray(headerSize, "")
        return ParsedDict(version, attrs, entries)
    }
}
