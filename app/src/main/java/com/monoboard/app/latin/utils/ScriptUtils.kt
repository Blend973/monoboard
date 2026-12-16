// SPDX-License-Identifier: GPL-3.0-only

package com.monoboard.app.latin.utils

import java.util.Locale

/**
 * A class to help with handling different writing scripts.
 * Only Latin (en-US) and Bengali (bn Khipro) are supported.
 */
object ScriptUtils {
    // Unicode scripts (ISO 15924)
    const val SCRIPT_UNKNOWN = "" // Used for hardware keyboards
    const val SCRIPT_BENGALI = "Beng"
    const val SCRIPT_LATIN = "Latn"

    @JvmStatic
    fun scriptSupportsUppercase(locale: Locale): Boolean {
        return locale.script() == SCRIPT_LATIN
    }

    @JvmStatic
    fun isLetterPartOfScript(codePoint: Int, script: String): Boolean {
        return when (script) {
            SCRIPT_BENGALI ->
                // Bengali unicode block is U+0980..U+09FF
                codePoint in 0x980..0x9FF
            SCRIPT_LATIN ->
                // Latin letters are in the C0, C1, Latin Extended A and B, IPA extensions unicode
                // blocks, back-to-back in the code range 0x40 to 0x2AF.
                codePoint <= 0x2AF && Character.isLetter(codePoint)
            SCRIPT_UNKNOWN -> true
            else -> throw RuntimeException("Unknown value of script: $script")
        }
    }

    /**
     * returns the locale script with fallback to default scripts
     */
    @JvmStatic
    fun Locale.script(): String {
        if (script.isNotEmpty()) return script
        if (country.equals("ZZ", true)) return SCRIPT_LATIN
        return when (language) {
            "bn" -> SCRIPT_BENGALI
            // "no language" is a latin keyboard.
            // setting to different script breaks editing existing keyboards, and hides the shift key on new custom layouts
            else -> SCRIPT_LATIN // use as fallback
        }
    }

    @JvmStatic
    fun isScriptRtl(script: String): Boolean {
        // Latin and Bengali are both left-to-right.
        return false
    }
}
