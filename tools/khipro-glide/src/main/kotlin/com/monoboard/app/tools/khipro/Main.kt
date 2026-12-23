// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.tools.khipro

import com.monoboard.app.event.KhiproEngine
import java.io.File
import java.security.MessageDigest
import java.util.Locale

private fun sha256(file: File): String =
    MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

private fun isBengaliWordChar(ch: Char): Boolean {
    val cp = ch.code
    return cp in 0x0980..0x09FF || ch == '\u200c' || ch == '\u200d'
}

fun main(args: Array<String>) {
    if (args.isEmpty()) {
        System.err.println("usage: khipro-glide <inventory|generate|encode> ...")
        return
    }
    when (args[0]) {
        "inventory" -> {
            require(args.size >= 3) { "usage: inventory <main_bn.dict> <report.txt>" }
            val dict = StaticDictionaryIO.read(File(args[1]))
            val report = buildInventoryReport(File(args[1]), dict)
            File(args[2]).writeText(report)
            println("Wrote inventory report to ${args[2]}")
        }
        "generate" -> {
            require(args.size >= 5) { "usage: generate <main_bn.dict> <bn-khipro.mim> <out.tsv> <report.txt>" }
            generate(File(args[1]), File(args[2]), File(args[3]), File(args[4]))
        }
        "encode" -> {
            require(args.size >= 7) { "usage: encode <in.tsv> <out.dict> <locale> <id> <description> <report.txt>" }
            encode(File(args[1]), File(args[2]), args[3], args[4], args[5], File(args[6]))
        }
        else -> error("unknown command ${args[0]}")
    }
}

private fun buildInventoryReport(dictFile: File, dict: StaticDictionaryIO.Dictionary): String {
    val entries = dict.entries
    val freqs = entries.map { it.frequency }.sorted()
    val total = entries.size
    val chars = HashMap<Int, Int>()
    for ((word, _) in entries) {
        word.codePoints().forEach { cp -> chars.merge(cp, 1, Int::plus) }
    }
    val sb = StringBuilder()
    sb.appendLine("Khipro P0 baseline inventory")
    sb.appendLine("dictionary: ${dictFile.path} (format v${dict.version})")
    sb.appendLine("attributes: ${dict.attributes}")
    sb.appendLine("vocab_size: $total")
    sb.appendLine("freq_min/max/mean: ${freqs.first()} / ${freqs.last()} / ${"%.2f".format(Locale.ROOT, freqs.average())}")
    sb.appendLine("distinct_freq_values: ${freqs.distinct().size}")
    for (t in listOf(1, 2, 16, 32, 64, 96, 128, 160, 192, 224, 240, 250, 254)) {
        val n = freqs.count { it >= t }
        sb.appendLine("freq>=%-3d: %6d (%5.2f%%)".format(Locale.ROOT, t, n, 100.0 * n / total))
    }
    sb.appendLine("alphabet (${chars.size} distinct codepoints):")
    chars.entries.sortedByDescending { it.value }.forEach { (cp, n) ->
        val ch = String(Character.toChars(cp))
        sb.appendLine("  U+%04X %s : %d".format(Locale.ROOT, cp, ch, n))
    }
    val precomposedCounts = intArrayOf(0x09DC, 0x09DD, 0x09DF).associateWith { chars[it] ?: 0 }
    val decomposed = listOf("\u09A1\u09BC", "\u09A2\u09BC", "\u09AF\u09BC")
    val decomposedWords = entries.count { (w, _) -> decomposed.any { w.contains(it) } }
    sb.appendLine("normalization_audit: precomposed_counts=$precomposedCounts decomposed_word_count=$decomposedWords")
    sb.appendLine("  canonical form: precomposed legacy codepoints U+09DC/U+09DD/U+09DF (what bn-khipro.mim emits and main_bn.dict uses)")
    val nonBengaliWords = entries.count { (w, _) -> w.any { !isBengaliWordChar(it) } }
    sb.appendLine("non_bengali_or_punctuation_words: $nonBengaliWords (${"%.2f".format(Locale.ROOT, 100.0 * nonBengaliWords / total)}%)")
    return sb.toString()
}

private fun generate(dictFile: File, specFile: File, outTsv: File, reportFile: File) {
    val dict = StaticDictionaryIO.read(dictFile)
    val specText = specFile.readText()
    val engine = KhiproEngine(specText)
    val romanizer = KhiproRomanizer(engine)
    val entries = dict.entries
    val rankOrder = entries.sortedWith(compareByDescending<StaticDictionaryIO.Entry> { it.frequency }.thenBy { it.word })
    val rankOf = HashMap<String, Int>(rankOrder.size)
    rankOrder.forEachIndexed { i, e -> rankOf[e.word] = i + 1 }

    val specHash = sha256(specFile)
    val dictHash = sha256(dictFile)
    val total = entries.size
    var withSpelling = 0
    val totalSpellings = longArrayOf(0)
    val maxSpellings = intArrayOf(0)
    val maxKeys = intArrayOf(0)
    val failedWords = ArrayList<String>()
    val failReasons = HashMap<String, Int>()
    val coverageByPrefix = linkedMapOf(
        100 to 0, 1000 to 0, 5000 to 0, 10000 to 0, 20000 to 0, 50000 to 0
    )
    val freqBandRanges = listOf(
        "224-255" to 224..255, "192-223" to 192..223, "160-191" to 160..191,
        "128-159" to 128..159, "96-127" to 96..127, "64-95" to 64..95,
        "32-63" to 32..63, "16-31" to 16..31, "2-15" to 2..15, "1" to 1..1, "0" to 0..0
    )
    val bandTotals = IntArray(freqBandRanges.size)
    val bandCovered = IntArray(freqBandRanges.size)
    fun bandIndex(freq: Int): Int = freqBandRanges.indexOfFirst { freq in it.second }.coerceAtLeast(0)
    var canonicalKeySum = 0L
    var canonicalKeyMin = Int.MAX_VALUE
    var canonicalKeyMax = 0

    val tsv = outTsv.bufferedWriter()
    tsv.write("# khipro_bn_glide v1\n")
    tsv.write("# spec_sha256 $specHash\n")
    tsv.write("# dict_sha256 $dictHash\n")
    tsv.write("# word\tfreq\tspelling...\n")

    var processed = 0
    for (e in entries) {
        processed++
        if (processed % 20000 == 0) System.err.println("generated $processed / $total")
        val bIdx = bandIndex(e.frequency)
        bandTotals[bIdx]++
        val spellings = if (e.word.all { romanizer.isSupportedCharacter(it) }) romanizer.spellings(e.word, 4) else emptyList()
        if (spellings.isNotEmpty()) {
            withSpelling++
            bandCovered[bIdx]++
            totalSpellings[0] += spellings.size
            maxSpellings[0] = maxOf(maxSpellings[0], spellings.size)
            maxKeys[0] = maxOf(maxKeys[0], spellings.maxOf { it.length })
            val canonicalLen = spellings.first().length
            canonicalKeySum += canonicalLen
            canonicalKeyMin = minOf(canonicalKeyMin, canonicalLen)
            canonicalKeyMax = maxOf(canonicalKeyMax, canonicalLen)
            for ((prefix, _) in coverageByPrefix) {
                val rank = rankOf[e.word] ?: Int.MAX_VALUE
                if (rank <= prefix) coverageByPrefix[prefix] = coverageByPrefix[prefix]!! + 1
            }
            tsv.write(e.word)
            tsv.write("\t")
            tsv.write(e.frequency.toString())
            for (s in spellings) {
                tsv.write("\t")
                tsv.write(s)
            }
            tsv.newLine()
        } else {
            val reason = classifyFailure(e.word, romanizer)
            failReasons.merge(reason, 1, Int::plus)
            if (failedWords.size < 200) failedWords.add("${rankOf[e.word]} f=${e.frequency} ${e.word} [$reason]")
        }
    }
    tsv.close()

    val report = StringBuilder()
    report.append(buildInventoryReport(dictFile, dict))
    report.appendLine()
    report.appendLine("Khipro P1 generation / coverage")
    report.appendLine("spec_sha256: $specHash")
    report.appendLine("dict_sha256: $dictHash")
    report.appendLine("words_total: $total")
    report.appendLine("words_with_spelling: $withSpelling (${"%.3f".format(Locale.ROOT, 100.0 * withSpelling / total)}%)")
    report.appendLine("words_without_spelling: ${total - withSpelling} (${"%.3f".format(Locale.ROOT, 100.0 * (total - withSpelling) / total)}%)")
    report.appendLine("total_spellings: ${totalSpellings[0]}, avg_per_word: ${"%.2f".format(Locale.ROOT, totalSpellings[0].toDouble() / maxOf(1, withSpelling))}")
    report.appendLine("max_spellings_per_word: ${maxSpellings[0]}, max_spelling_keys: ${maxKeys[0]}")
    report.appendLine("canonical_key_length: min=$canonicalKeyMin max=$canonicalKeyMax avg=${"%.2f".format(Locale.ROOT, canonicalKeySum.toDouble() / maxOf(1, withSpelling))}")
    report.appendLine("roundtrip_verification: every emitted spelling was verified with KhiproEngine.convert(spelling) == word")
    for ((prefix, covered) in coverageByPrefix) {
        val denom = minOf(prefix, total)
        val missing = denom - covered
        report.appendLine("top-${prefix}: covered=$covered/$denom (${"%.3f".format(Locale.ROOT, 100.0 * covered / denom)}%), missing=$missing (${"%.3f".format(Locale.ROOT, 100.0 * missing / denom)}%)")
    }
    val ungesturable = total - withSpelling
    report.appendLine("ungesturable_overall: $ungesturable/$total (${"%.3f".format(Locale.ROOT, 100.0 * ungesturable / total)}%)")
    for (k in listOf(1000, 5000, 20000)) {
        val denom = minOf(k, total)
        val missing = denom - (coverageByPrefix[k] ?: 0)
        report.appendLine("ungesturable_top-$k: $missing/$denom (${"%.3f".format(Locale.ROOT, 100.0 * missing / denom)}%)")
    }
    report.appendLine("coverage_by_frequency_band:")
    freqBandRanges.forEachIndexed { i, (name, _) ->
        val t = bandTotals[i]
        if (t > 0) {
            val c = bandCovered[i]
            report.appendLine("  freq $name: covered=$c/$t (${"%.3f".format(Locale.ROOT, 100.0 * c / t)}%)")
        }
    }
    report.appendLine("failure_reasons: $failReasons")
    report.appendLine("failures (first 200 by dict order):")
    failedWords.forEach { report.appendLine("  $it") }

    // Spot checks required by the plan.
    val tsvByWord = HashMap<String, List<String>>()
    outTsv.bufferedReader().useLines { lines ->
        lines.filter { !it.startsWith("#") }.forEach { line ->
            val parts = line.split('\t')
            if (parts.size >= 3) tsvByWord[parts[0]] = parts
        }
    }
    fun has(word: String, spelling: String): Boolean = tsvByWord[word]?.drop(2)?.contains(spelling) == true
    report.appendLine("spot_checks:")
    for ((w, s) in listOf(
        "বাংলাদেশ" to "baxladesh", "এখন" to "ekhn", "এখন" to "ekhon", "ঢাকা" to "dffaka"
    )) {
        report.appendLine("  $w -> $s : ${if (has(w, s)) "OK" else "MISSING"}")
    }
    report.appendLine("  engine.convert(rqqk)==র্ক : ${if (engine.convert("rqqk") == "র্ক") "OK" else "MISSING"}")
    report.appendLine("  engine.convert(ca/d)==চাঁদ : ${if (engine.convert("ca/d") == "চাঁদ") "OK" else "MISSING"}")
    report.appendLine("  engine.convert(y)==য় : ${if (engine.convert("y") == "\u09DF") "OK" else "MISSING"}")
    report.appendLine("  engine.convert(dffaka)==ঢাকা : ${if (engine.convert("dffaka") == "ঢাকা") "OK" else "MISSING"}")
    reportFile.writeText(report.toString())
    println("Wrote ${outTsv.path} and ${reportFile.path} (covered $withSpelling/$total)")
}

private fun classifyFailure(word: String, romanizer: KhiproRomanizer): String {
    if (word.any { !romanizer.isSupportedCharacter(it) }) return "non_bengali_or_punctuation"
    if (word.any { it == '\u200c' || it == '\u200d' }) {
        // The engine can emit ZWNJ after virama (xx) and ZWJ in র‍্য (rz); anything else is unsupported.
        val rest = word.replace("্\u200c", "").replace("র\u200d্য", "")
        if (rest.any { it == '\u200c' || it == '\u200d' }) return "unsupported_zwj_zwnj"
    }
    return "needs_separator_or_unsupported_vowel_sequence"
}

private fun encode(tsvFile: File, outDict: File, locale: String, id: String, description: String, reportFile: File) {
    val bySpelling = HashMap<String, Int>()
    var wordLines = 0
    var maxLen = 0
    tsvFile.bufferedReader().useLines { lines ->
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val parts = line.split('\t')
            if (parts.size < 3) continue
            wordLines++
            val freq = parts[1].toIntOrNull() ?: 1
            for (i in 2 until parts.size) {
                val spelling = parts[i]
                if (spelling.isEmpty()) continue
                bySpelling.merge(spelling, freq.coerceIn(0, 255), ::maxOf)
                maxLen = maxOf(maxLen, spelling.length)
            }
        }
    }
    val entries = bySpelling.entries
        .sortedBy { it.key }
        .map { StaticDictionaryIO.Entry(it.key, it.value) }
    outDict.parentFile?.mkdirs()
    StaticDictionaryIO.writeV202(outDict, entries, locale, id, description)
    val report = buildString {
        appendLine("Khipro P2 dictionary")
        appendLine("entries: ${entries.size}")
        appendLine("word_lines: $wordLines")
        appendLine("max_spelling_length: $maxLen")
        appendLine("size_bytes: ${outDict.length()}")
        appendLine("locale: $locale, id: $id")
    }
    reportFile.writeText(report)
    println("Wrote ${outDict.path} with ${entries.size} entries, ${outDict.length()} bytes")
}
