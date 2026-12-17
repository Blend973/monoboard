// SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
package com.monoboard.app.latin

import android.app.Application
import android.os.Build
import com.monoboard.app.BuildConfig
import com.monoboard.app.keyboard.emoji.SupportedEmojis
import com.monoboard.app.latin.define.DebugFlags
import com.monoboard.app.latin.settings.Defaults
import com.monoboard.app.latin.settings.Settings
import com.monoboard.app.latin.utils.FoldableUtils
import com.monoboard.app.latin.utils.LayoutUtilsCustom
import com.monoboard.app.latin.utils.Log
import com.monoboard.app.latin.utils.SubtypeSettings
import com.monoboard.app.latin.utils.prefs
import com.monoboard.app.latin.utils.upgradeToolbarPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        DebugFlags.init(this)
        FoldableUtils.init(this)
        Settings.init(this)
        SubtypeSettings.init(this)

        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { // do some uncritical work in background for faster startup
            SupportedEmojis.load(this@App)
            LayoutUtilsCustom.removeMissingLayouts(this@App)
            val packageInfo = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            Log.i(
                "startup", "Starting ${applicationInfo.processName} version ${packageInfo.versionName} (${
                    packageInfo.versionCode
                }) on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
            )
        }

        RichInputMethodManager.init(this)
        checkVersionUpgrade(this)
        if (BuildConfig.DEBUG) // do this on every debug apk start because we may work on adding a new toolbar key
            upgradeToolbarPrefs(prefs())
        transferOldPinnedClips(this) // todo: remove in a few months, maybe end 2026
        Defaults.initDynamicDefaults(this)
    }
}
