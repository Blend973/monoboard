// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.tools.khipro

import com.monoboard.app.event.KhiproEngine

/**
 * Offline inverse transliterator for Khipro. It only emits spellings that are verified
 * with the same [KhiproEngine] implementation used at runtime.
 */
class KhiproRomanizer(
    private val engine: KhiproEngine,
    private val maxWordLength: Int = 47
) {
    private val keyAlphabet: List<String> = ('a'..'z').map { it.toString() } + "/"

    private val indep = mapOf(
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "ii", 'উ' to "u", 'ঊ' to "uu",
        'ঋ' to "q", 'এ' to "e", 'ঐ' to "wi", 'ও' to "w", 'ঔ' to "wu"
    )
    private val indepAfterC = mapOf(
        'অ' to "of", 'আ' to "af", 'ই' to "if", 'ঈ' to "oii", 'উ' to "uf", 'ঊ' to "uuf",
        'ঋ' to "qf", 'এ' to "ef", 'ঐ' to "owi", 'ও' to "wf", 'ঔ' to "owu"
    )
    private val consonants = mapOf(
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gf", 'ঙ' to "ng",
        'চ' to "c", 'ছ' to "cf", 'জ' to "j", 'ঝ' to "jf", 'ঞ' to "mf",
        'ট' to "tf", 'ঠ' to "tff", 'ড' to "df", 'ঢ' to "dff", 'ণ' to "nf",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "pf", 'ব' to "b", 'ভ' to "bf", 'ম' to "m",
        'য' to "z", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sf",
        'স' to "s", 'হ' to "h", 'ড়' to "rf", 'ঢ়' to "rff", 'য়' to "y"
    )
    private val signs = mapOf(
        'া' to "a", 'ি' to "i", 'ী' to "ii", 'ু' to "u", 'ূ' to "uu",
        'ৃ' to "q", 'ে' to "e", 'ৈ' to "wi", 'ো' to "w", 'ৌ' to "wu"
    )
    private val signsAfterV = mapOf(
        'া' to "af", 'ি' to "if", 'ী' to "iif", 'ু' to "uf", 'ূ' to "uuf",
        'ৃ' to "qf", 'ে' to "ef", 'ৈ' to "wif", 'ো' to "wf", 'ৌ' to "wuf"
    )
    private val supportedChars: Set<Char> =
        indep.keys + consonants.keys + signs.keys + setOf('ং', 'ঃ', 'ঁ', '্', 'ৎ', '়')

    /** Piece -> shortest key sequences, probed in start/after-vowel and after-consonant contexts. */
    private val startPieces: Map<String, List<String>>
    private val afterConsonantPieces: Map<String, List<String>>

    init {
        val vMap = HashMap<String, MutableList<String>>()
        val cMap = HashMap<String, MutableList<String>>()
        for (ctx in listOf("", "a")) probeContext(ctx, vMap)
        probeContext("k", cMap)
        startPieces = finalizeProbeMap(vMap)
        afterConsonantPieces = finalizeProbeMap(cMap)
    }

    private fun probeContext(ctx: String, into: MutableMap<String, MutableList<String>>) {
        val base = engine.convert(ctx)
        fun record(seq: String) {
            val out = engine.convert(ctx + seq)
            if (out.startsWith(base)) {
                val piece = out.substring(base.length)
                if (piece.isNotEmpty() && piece.length <= 12) {
                    into.getOrPut(piece) { mutableListOf() }.add(seq)
                }
            }
        }
        for (a in keyAlphabet) {
            record(a)
            for (b in keyAlphabet) {
                record(a + b)
                for (c in keyAlphabet) record(a + b + c)
            }
        }
    }

    private fun finalizeProbeMap(raw: Map<String, MutableList<String>>): Map<String, List<String>> =
        raw.mapValues { (_, seqs) ->
            val distinct = seqs.distinct()
            val minLength = distinct.minOf { it.length }
            distinct.filter { it.length == minLength }
                .sortedWith(compareBy({ it.length }, { it }))
                .take(4)
        }

    private data class Part(val text: String, val removable: Boolean)
    private data class SafeSpelling(val parts: List<Part>) {
        fun render(skip: Set<Int>): String = buildString {
            parts.forEachIndexed { i, p -> if (i !in skip) append(p.text) }
        }
    }

    /**
     * Deterministic spelling that separates adjacent consonants with `o` (inherent vowel)
     * so that special conjunct rules never fire accidentally. Every inserted separator is
     * marked removable for the variant search.
     */
    private fun generateSafe(word: String): SafeSpelling? {
        val parts = ArrayList<Part>()
        var state = 'V' // V: init/shor-like state, C: after a consonant
        var i = 0
        val n = word.length
        fun add(text: String, removable: Boolean = false) {
            parts.add(Part(text, removable))
        }
        while (i < n) {
            val ch = word[i]
            val rest = word.substring(i)
            // multi-codepoint rules
            if (state == 'C') {
                if (rest.startsWith("িই")) { add("iif"); i += 2; state = 'V'; continue }
                if (rest.startsWith("োই")) { add("wif"); i += 2; state = 'V'; continue }
                if (rest.startsWith("োউ")) { add("wuf"); i += 2; state = 'V'; continue }
                if (rest.startsWith("্য")) { add("qqz"); i += 2; state = 'C'; continue }
                if (rest.startsWith("্র")) { add("qqr"); i += 2; state = 'C'; continue }
            }
            if (rest.startsWith("র\u200d্য")) { add("rz"); i += 4; state = 'C'; continue }

            when {
                ch in indep -> {
                    if (state == 'C') {
                        add(indepAfterC.getValue(ch))
                    } else {
                        add(indep.getValue(ch))
                    }
                    state = 'V'
                }
                ch in consonants -> {
                    if (state == 'C') add("o", removable = true)
                    add(consonants.getValue(ch)); state = 'C'
                }
                ch == 'ৎ' -> {
                    if (state == 'C') add("o", removable = true)
                    add("t/"); state = 'V'
                }
                ch in signs -> {
                    if (state == 'C') add(signs.getValue(ch))
                    else add(signsAfterV.getValue(ch))
                    state = 'V'
                }
                ch == 'ং' -> { add("x"); state = 'V' }
                ch == 'ঃ' -> { add("oo"); state = 'V' }
                ch == 'ঁ' -> {
                    if (state == 'C') {
                        add("o", removable = true)
                        add("/")
                    } else add("/")
                    state = 'V'
                }
                ch == '্' -> {
                    if (i + 1 < n && word[i + 1] == '\u200c') {
                        add("xx"); i++
                    } else if (i + 1 < n && word[i + 1] == '\u200d') {
                        return null
                    } else {
                        add("qq")
                    }
                    state = 'V'
                }
                ch == '\u09bc' -> { add(",,"); state = 'C' }
                ch == '\u200c' || ch == '\u200d' -> return null
                else -> return null
            }
            i++
        }
        return SafeSpelling(parts)
    }

    private fun variantsFromSafe(word: String, safe: SafeSpelling): List<String> {
        val removableIndices = safe.parts.indices.filter { safe.parts[it].removable }
        if (removableIndices.isEmpty()) {
            val s = safe.render(emptySet())
            return if (s.length <= maxWordLength && engine.convert(s) == word) listOf(s) else emptyList()
        }
        val valid = LinkedHashSet<String>()
        val queue = ArrayDeque<Pair<Set<Int>, String>>()
        val seen = HashSet<String>()
        val full = safe.render(emptySet())
        if (engine.convert(full) == word && full.length <= maxWordLength) valid.add(full)
        queue.add(emptySet<Int>() to full)
        seen.add(full)
        var processed = 0
        while (queue.isNotEmpty() && processed < 512 && valid.size < 48) {
            val (removed, _) = queue.removeFirst()
            processed++
            for (idx in removableIndices) {
                if (idx in removed) continue
                val newRemoved = removed + idx
                val key = safe.render(newRemoved)
                if (!seen.add(key)) continue
                if (key.length <= maxWordLength && engine.convert(key) == word) {
                    valid.add(key)
                    queue.add(newRemoved to key)
                }
            }
        }
        return valid.toList()
    }

    private fun isConsonantPieceEnd(piece: String): Boolean {
        val last = piece.lastOrNull() ?: return false
        return last in consonants || last == 'ৎ' || last == '\u09bc'
    }

    private fun beamCandidates(word: String): List<String> {
        val n = word.length
        val beam = 12
        @Suppress("UNCHECKED_CAST")
        val dp = Array(n + 1) { HashMap<Char, MutableList<String>>() }
        dp[0]['V'] = mutableListOf("")
        fun add(pos: Int, state: Char, keys: String) {
            if (keys.length > maxWordLength) return
            val list = dp[pos].getOrPut(state) { mutableListOf() }
            if (list.size < beam * 4) list.add(keys)
        }
        for (pos in 0 until n) {
            for (state in charArrayOf('V', 'C')) {
                val entries = dp[pos][state] ?: continue
                val trimmed = entries.distinct().sortedWith(compareBy({ it.length }, { it })).take(beam)
                val pieceMap = if (state == 'C') afterConsonantPieces else startPieces
                // lookup matching pieces of lengths 1..min(12, n-pos)
                val maxPieceLen = minOf(12, n - pos)
                for (len in 1..maxPieceLen) {
                    val sub = word.substring(pos, pos + len)
                    val options = pieceMap[sub] ?: continue
                    val nextState = if (isConsonantPieceEnd(sub)) 'C' else 'V'
                    for (keys in trimmed) {
                        for (opt in options) add(pos + len, nextState, keys + opt)
                    }
                }
            }
        }
        val result = ArrayList<String>()
        for (state in charArrayOf('V', 'C')) {
            dp[n][state]?.let { list ->
                result.addAll(list.distinct().sortedWith(compareBy({ it.length }, { it })).take(beam * 2))
            }
        }
        return result
    }

    /** Returns verified spellings sorted by length (shortest first), or an empty list if none exist. */
    fun spellings(word: String, maxSpellings: Int = 32): List<String> {
        if (word.isEmpty()) return emptyList()
        val verified = LinkedHashSet<String>()
        val safe = generateSafe(word)
        if (safe != null) verified.addAll(variantsFromSafe(word, safe))
        for (cand in beamCandidates(word)) {
            if (cand.length in 1..maxWordLength && engine.convert(cand) == word) verified.add(cand)
        }
        // Drop variants that only add an unproductive trailing inherent-o (e.g. "ekhno").
        val filtered = verified.filter { v ->
            !(v.endsWith("o") && verified.contains(v.dropLast(1)))
        }
        return filtered.sortedWith(compareBy({ it.length }, { it })).take(maxSpellings)
    }

    fun isSupportedCharacter(ch: Char): Boolean = ch in supportedChars || ch == '\u200c' || ch == '\u200d'
}
