// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.settings

import android.content.Context
import com.monoboard.app.keyboard.internal.KeyboardIconsSet
import com.monoboard.app.latin.settings.Settings
import com.monoboard.app.latin.utils.SubtypeSettings

// file is meant for making compose previews work

fun initPreview(context: Context) {
    Settings.init(context)
    SubtypeSettings.init(context)
    Settings.getInstance().loadSettings(context)
    SettingsActivity.settingsContainer = SettingsContainer(context)
    KeyboardIconsSet.instance.loadIcons(context)
}
