// SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
package com.monoboard.app.latin

import android.app.Application
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.monoboard.app.keyboard.emoji.SupportedEmojis
import com.monoboard.app.latin.define.DebugFlags
import com.monoboard.app.latin.settings.Defaults
import com.monoboard.app.latin.settings.Settings
import com.monoboard.app.latin.utils.FoldableUtils
import com.monoboard.app.latin.utils.LayoutUtilsCustom
import com.monoboard.app.latin.utils.Log
import com.monoboard.app.latin.utils.SubtypeSettings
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
            Log.i(
                "startup", "Starting ${applicationInfo.processName} version ${packageInfo.versionName} (${
                    PackageInfoCompat.getLongVersionCode(packageInfo)
                }) on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
            )
        }

        RichInputMethodManager.init(this)
        checkVersionUpgrade(this)
        transferOldPinnedClips(this) // todo: remove in a few months, maybe end 2026
        Defaults.initDynamicDefaults(this)
    }
}
