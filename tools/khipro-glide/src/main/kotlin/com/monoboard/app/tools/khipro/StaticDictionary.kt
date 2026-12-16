// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.tools.khipro

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.TreeMap

/** Minimal reader/writer for the v2.02 static binary dictionary format used by the app. */
object StaticDictionaryIO {
    private const val MAGIC = 0x9BC13AFE.toInt()
    private const val VERSION_202 = 202
    private const val CHAR_TERMINATOR = 0x1F
    private const val MIN_ONE_BYTE_CHAR = 0x20

    data class Entry(val word: String, val frequency: Int)
    data class Dictionary(
        val version: Int,
        val attributes: Map<String, String>,
        val entries: List<Entry>
    )

    fun read(file: File): Dictionary {
        val b = file.readBytes()
        fun u8(p: Int) = b[p].toInt() and 0xFF
        fun u16(p: Int) = (u8(p) shl 8) or u8(p + 1)
        fun u24(p: Int) = ((u8(p) shl 16) or (u8(p + 1) shl 8) or u8(p + 2))
        fun u32(p: Int) = ((u24(p) shl 8) or u8(p + 3))

        val magic = u32(0)
        require(magic == MAGIC) { "Not a binary dictionary: ${file.path} magic=${magic.toUInt().toString(16)} expected=${MAGIC.toUInt().toString(16)}" }
        val version = u16(4)
        val headerSize = u32(8)

        var pos = 12
        fun readCodepointBytes(p: Int): Pair<Int, Int> {
            val first = u8(p)
            return if (first < MIN_ONE_BYTE_CHAR) {
                if (first == CHAR_TERMINATOR) (-1 to p + 1)
                else ((first shl 16) or (u8(p + 1) shl 8) or u8(p + 2)) to p + 3
            } else {
                first to p + 1
            }
        }
        fun readString(start: Int, table: IntArray?): Pair<String, Int> {
            val sb = StringBuilder()
            var p = start
            while (true) {
                val first = u8(p)
                val cp: Int
                if (first < MIN_ONE_BYTE_CHAR) {
                    if (first == CHAR_TERMINATOR) { p++; break }
                    cp = (first shl 16) or (u8(p + 1) shl 8) or u8(p + 2)
                    p += 3
                } else {
                    cp = table?.getOrNull(first - MIN_ONE_BYTE_CHAR) ?: first
                    p++
                }
                sb.appendCodePoint(cp)
            }
            return sb.toString() to p
        }

        val attrs = LinkedHashMap<String, String>()
        // First pass without a code point table (attribute keys/values are plain encoded strings).
        while (pos < headerSize) {
            val key: String; val value: String
            val kr = readString(pos, null); key = kr.first; pos = kr.second
            if (pos >= headerSize) break
            val vr = readString(pos, null); value = vr.first; pos = vr.second
            attrs[key] = value
        }
        val table = attrs["codePointTable"]?.let { s -> IntArray(s.length) { s.codePointAt(it) } }

        val entries = ArrayList<Entry>()
        val visited = HashSet<Int>()
        fun readArray(arrayPos: Int, prefix: String) {
            if (!visited.add(arrayPos)) return
            var p = arrayPos
            val firstByte = u8(p++)
            val count = if (firstByte < 0x80) firstByte else ((firstByte and 0x7F) shl 8) or u8(p++)
            for (i in 0 until count) {
                val flags = u8(p++)
                val chars = StringBuilder()
                if ((flags and 0x20) != 0) {
                    while (true) {
                        val c = readCodepointBytes(p)
                        @Suppress("NAME_SHADOWING")
                        val (cp, np) = c
                        p = np
                        if (cp == -1) break
                        chars.appendCodePoint(if (table != null && cp >= MIN_ONE_BYTE_CHAR && cp < MIN_ONE_BYTE_CHAR + table.size) table[cp - MIN_ONE_BYTE_CHAR] else cp)
                    }
                } else {
                    val c = readCodepointBytes(p)
                    val cp = c.first; p = c.second
                    val real = if (table != null && cp >= MIN_ONE_BYTE_CHAR && cp < MIN_ONE_BYTE_CHAR + table.size) table[cp - MIN_ONE_BYTE_CHAR] else cp
                    chars.appendCodePoint(real)
                }
                val word = prefix + chars
                val terminal = (flags and 0x10) != 0
                val freq = if (terminal) u8(p++) else -1
                val addressType = flags and 0xC0
                var childrenPos = -1
                if (addressType != 0) {
                    val base = p
                    val offset = when (addressType) {
                        0x40 -> u8(p++)
                        0x80 -> u16(p).also { p += 2 }
                         0xC0 -> u24(p).also { p += 3 }
                        else -> 0
                    }
                    childrenPos = base + offset
                }
                if ((flags and 0x08) != 0) {
                    val listSize = u16(p)
                    p += listSize
                }
                if ((flags and 0x04) != 0) {
                    var more: Boolean
                    do {
                        val bf = u8(p++)
                        val size = when (bf and 0x30) {
                            0x10 -> 1
                            0x20 -> 2
                            0x30 -> 3
                            else -> 0
                        }
                        p += size
                        more = (bf and 0x80) != 0
                    } while (more)
                }
                if (terminal) entries.add(Entry(word, freq))
                if (childrenPos >= 0) readArray(childrenPos, word)
            }
        }
        readArray(headerSize, "")
        return Dictionary(version, attrs, entries)
    }

    /** Encodes the given entries as a static v2.02 dictionary (single-char PtNodes, 3-byte child addresses). */
    fun writeV202(
        file: File,
        entries: List<Entry>,
        locale: String,
        dictionaryId: String,
        description: String,
        dateSeconds: Long = System.currentTimeMillis() / 1000
    ) {
        class Node {
            val children = TreeMap<Int, Node>()
            var frequency: Int = -1
        }
        val root = Node()
        for (e in entries) {
            require(e.word.isNotEmpty())
            var cur = root
            e.word.codePoints().forEach { cp ->
                cur = cur.children.getOrPut(cp) { Node() }
            }
            cur.frequency = maxOf(cur.frequency, e.frequency.coerceIn(0, 255))
        }

        class Group(val nodes: List<Pair<Int, Node>>, val parent: Group?) {
            var start = 0
            var childrenGroups: List<Group> = emptyList()
        }

        fun buildGroups(nodes: List<Pair<Int, Node>>, parent: Group?): Group {
            val g = Group(nodes, parent)
            g.childrenGroups = nodes.mapNotNull { (_, n) ->
                if (n.children.isEmpty()) null
                else buildGroups(n.children.map { (cp, child) -> cp to child }.toList(), g)
            }
            return g
        }
        val rootGroup = buildGroups(root.children.map { (cp, n) -> cp to n }.toList(), null)
        val flat = ArrayList<Group>()
        fun flatten(g: Group) {
            flat.add(g)
            g.childrenGroups.forEach { flatten(it) }
        }
        flatten(rootGroup)

        fun charSize(cp: Int): Int = if (cp in MIN_ONE_BYTE_CHAR..0xFF) 1 else 3
        fun nodeSize(n: Node, cp: Int): Int =
            1 + charSize(cp) + (if (n.frequency >= 0) 1 else 0) + (if (n.children.isNotEmpty()) 3 else 0)
        fun groupSize(g: Group): Int = 1 + g.nodes.sumOf { (cp, n) -> nodeSize(n, cp) }

        val attrs = linkedMapOf(
            "date" to dateSeconds.toString(),
            "dictionary" to dictionaryId,
            "description" to description,
            "locale" to locale,
            "version" to "1"
        )
        val headerBuf = ByteArrayOutputStream()
        fun writeUint(value: Int, size: Int) {
            for (shift in (size - 1) * 8 downTo 0 step 8) headerBuf.write((value ushr shift) and 0xFF)
        }
        fun writeString(s: String) {
            s.codePoints().forEach { cp ->
                if (cp in MIN_ONE_BYTE_CHAR..0xFF) headerBuf.write(cp)
                else {
                    headerBuf.write((cp ushr 16) and 0xFF)
                    headerBuf.write((cp ushr 8) and 0xFF)
                    headerBuf.write(cp and 0xFF)
                }
            }
            headerBuf.write(CHAR_TERMINATOR)
        }
        writeUint(MAGIC, 4)
        writeUint(VERSION_202, 2)
        writeUint(0, 2)
        writeUint(0, 4) // header size placeholder
        attrs.forEach { (k, v) -> writeString(k); writeString(v) }
        val header = headerBuf.toByteArray()
        val headerSize = header.size
        header[8] = (headerSize ushr 24).toByte()
        header[9] = (headerSize ushr 16).toByte()
        header[10] = (headerSize ushr 8).toByte()
        header[11] = headerSize.toByte()

        var addr = headerSize
        for (g in flat) {
            g.start = addr
            addr += groupSize(g)
        }
        val out = BufferedOutputStream(file.outputStream())
        out.write(header)
        var expectedPos = headerSize
        for (g in flat) {
            require(g.start == expectedPos) { "Internal layout error" }
            require(g.nodes.size <= 0x7F) { "Too many siblings in dictionary node array" }
            out.write(g.nodes.size)
            expectedPos++
            var nodePos = g.start + 1
            for ((cp, node) in g.nodes) {
                val hasChildren = node.children.isNotEmpty()
                val terminal = node.frequency >= 0
                var flags = 0
                if (hasChildren) flags = flags or 0xC0 // always 3-byte child address
                if (terminal) flags = flags or 0x10
                if (charSize(cp) > 1) flags = flags or 0x20 // not expected for ASCII keys, but support it
                out.write(flags)
                val charsStart = nodePos + 1
                if (charSize(cp) == 1) out.write(cp) else {
                    out.write((cp ushr 16) and 0xFF)
                    out.write((cp ushr 8) and 0xFF)
                    out.write(cp and 0xFF)
                }
                nodePos += 1 + charSize(cp)
                if (terminal) {
                    out.write(node.frequency)
                    nodePos++
                }
                if (hasChildren) {
                    // find child group by matching parent reference and first node order
                    val childGroup = g.childrenGroups.firstOrNull { cg ->
                        cg.parent === g && cg.nodes.firstOrNull()?.second === node.children.firstEntry().value
                    } ?: error("missing child group")
                    val offset = childGroup.start - nodePos
                    require(offset in 0..0xFFFFFF) { "Child address out of range: $offset" }
                    out.write((offset ushr 16) and 0xFF)
                    out.write((offset ushr 8) and 0xFF)
                    out.write(offset and 0xFF)
                    nodePos += 3
                }
            }
            require(nodePos == g.start + groupSize(g))
            expectedPos += groupSize(g) - 1
        }
        out.close()
        require(file.length().toInt() == addr) { "Written size mismatch" }
    }
}
