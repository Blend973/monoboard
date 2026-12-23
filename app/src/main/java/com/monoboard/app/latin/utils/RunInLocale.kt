// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.latin.utils

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

@SuppressLint("AppBundleLocaleChanges")
fun <T> runInLocale(context: Context, locale: Locale, run: (Context) -> T): T {
    val config = Configuration(context.resources.configuration)
    config.setLocale(locale)
    val localeContext = context.createConfigurationContext(config) ?: context
    return run(localeContext)
}
