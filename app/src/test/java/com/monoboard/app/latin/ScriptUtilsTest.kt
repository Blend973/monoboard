// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.latin

import com.monoboard.app.latin.common.LocaleUtils.constructLocale
import com.monoboard.app.latin.utils.ScriptUtils.SCRIPT_BENGALI
import com.monoboard.app.latin.utils.ScriptUtils.SCRIPT_LATIN
import com.monoboard.app.latin.utils.ScriptUtils.script
import kotlin.test.Test
import kotlin.test.assertEquals

class ScriptUtilsTest {
    @Test fun defaultScript() {
        assertEquals(SCRIPT_LATIN, "en".constructLocale().script())
        assertEquals(SCRIPT_LATIN, "en_US".constructLocale().script())
        assertEquals(SCRIPT_BENGALI, "bn".constructLocale().script())
        assertEquals(SCRIPT_BENGALI, "bn_BD".constructLocale().script())
        assertEquals(SCRIPT_LATIN, "hi_zz".constructLocale().script())
        assertEquals(SCRIPT_LATIN, "sr-Latn".constructLocale().script())
    }
}
