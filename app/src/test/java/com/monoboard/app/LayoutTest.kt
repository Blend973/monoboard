package com.monoboard.app

import com.monoboard.app.latin.utils.LayoutType
import kotlin.test.Test
import kotlin.test.assertEquals

class LayoutTest {
    // todo: add more
    @Test fun extraValueToMainLayout() {
        val extraValue = "KeyboardLayoutSet=MAIN:qwerty+,SupportTouchPositionCorrection"
        assertEquals("qwerty+", LayoutType.getMainLayoutFromExtraValue(extraValue))
    }
}