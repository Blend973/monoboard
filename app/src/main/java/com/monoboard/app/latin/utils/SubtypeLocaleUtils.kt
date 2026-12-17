/*
 * Copyright (C) 2011 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */
package com.monoboard.app.latin.utils

import android.content.Context
import android.content.res.Resources
import android.view.inputmethod.InputMethodSubtype
import com.monoboard.app.compat.locale
import com.monoboard.app.R
import com.monoboard.app.latin.common.Constants.Subtype.ExtraValue
import com.monoboard.app.latin.common.LocaleUtils.constructLocale
import com.monoboard.app.latin.common.LocaleUtils.localizedDisplayName
import com.monoboard.app.latin.common.StringUtils
import com.monoboard.app.latin.utils.LayoutType.Companion.getMainLayoutFromExtraValue
import java.util.Locale
import kotlin.concurrent.Volatile

/**
 * A helper class to deal with subtype locales.
 */
object SubtypeLocaleUtils {
    @Volatile
    private var initialized = false
    private lateinit var resources: Resources
    private lateinit var context: Context

    // Keyboard layout to its display name map.
    private val keyboardLayoutToDisplayName = HashMap<String, String>()

    private val resourceSubtypeDisplayNameCache = HashMap<Int, String>()

    // Note that this initialization method can be called multiple times.
    @JvmStatic
    fun init(context: Context) {
        synchronized(this) {
            if (!initialized) {
                initLocked(context)
                initialized = true
            }
        }
    }

    private fun initLocked(context: Context) {
        resources = context.resources
        this.context = context

        // todo: layout names are currently translatable in subtype_no_language_* but not the default names
        //  just remove the separate "alphabet (<layout>)" strings and have a single "alphabet (%s)"?
        //  or rather use the same style as for languages and only have "alphabet"
        val predefinedLayouts = resources.getStringArray(R.array.predefined_layouts)
        val layoutDisplayNames = resources.getStringArray(R.array.predefined_layout_display_names)
        for (i in predefinedLayouts.indices) {
            val layoutName = predefinedLayouts[i]
            keyboardLayoutToDisplayName[layoutName] = layoutDisplayNames[i]
        }

    }

    /** Usually the [locale], but system locale for NO_LANGUAGE */
    private fun getDisplayLocaleOfSubtypeLocale(locale: Locale): Locale {
        if (locale.toLanguageTag() == NO_LANGUAGE)
            return resources.configuration.locale()
        return locale
    }

    /** Returns the full locale display name for use on space bar */
    fun getSubtypeLocaleDisplayName(locale: Locale): String {
        val displayLocale = getDisplayLocaleOfSubtypeLocale(locale)
        return getSubtypeLocaleDisplayNameInternal(locale, displayLocale)
    }

    /** Returns the language display name for use on space bar */
    fun getSubtypeLanguageDisplayName(locale: Locale): String {
        val languageLocale = locale.language.constructLocale()
        return getSubtypeLocaleDisplayNameInternal(languageLocale, getDisplayLocaleOfSubtypeLocale(locale))
    }

    /**
     *  Display name of subtype [locale] in [displayLocale].
     *  Defaults to Locale.localizedDisplayName.
     */
    private fun getSubtypeLocaleDisplayNameInternal(locale: Locale, displayLocale: Locale): String {
        val languageTag = locale.toLanguageTag()
        if (languageTag == NO_LANGUAGE) {
            // "No language" subtype should be displayed in system locale.
            return resources.getString(R.string.subtype_no_language)
        }
        val displayName = locale.localizedDisplayName(context, displayLocale)
        return StringUtils.capitalizeFirstCodePoint(displayName, displayLocale)
    }

    @JvmStatic
    fun clearSubtypeDisplayNameCache() {
        resourceSubtypeDisplayNameCache.clear()
    }

    @JvmStatic
    fun getSubtypeNameForLogging(subtype: InputMethodSubtype?): String {
        if (subtype == null) {
            return "<null subtype>"
        }
        return subtype.locale().toString() + "/" + subtype.mainLayoutNameOrQwerty()
    }

    /**
     *  Subtype display name is <Locale> when using the default layout, or <Locale> (<Layout>) otherwise
     *  [displayLocale] defaults to system locale
     */
    fun InputMethodSubtype.displayName(displayLocale: Locale? = null): String {
        if (displayLocale == null) resourceSubtypeDisplayNameCache[hashCode()]?.let { return it }

        val layoutName = mainLayoutName()
        if (layoutName != null && LayoutUtilsCustom.isCustomLayout(layoutName)) {
            return resources.getString(
                R.string.subtype_with_layout_generic,
                locale().localizedDisplayName(context, displayLocale),
                LayoutUtilsCustom.getDisplayName(layoutName)
            )
        }
        // if it's a default layout, we want to use the nameResId instead of explicitly showing the layout name
        if (keyboardLayoutToDisplayName.containsKey(layoutName)
            && SubtypeSettings.getResourceSubtypesForLocale(locale()).none { it.mainLayoutName() == layoutName }) {
            return resources.getString(
                R.string.subtype_with_layout_generic,
                locale().localizedDisplayName(context, displayLocale),
                keyboardLayoutToDisplayName[layoutName]
            )
        }

        val actualDisplayLocale = displayLocale ?: resources.configuration.locale()
        // replacement for %s in nameResId, which now always is the locale
        // not read from ExtraValue.UNTRANSLATABLE_STRING_IN_SUBTYPE_NAME any more
        val replacementString = getSubtypeLocaleDisplayNameInternal(locale(), actualDisplayLocale)

        val name = runCatching {
            if (displayLocale == null) resources.getString(nameResId, replacementString)
            else runInLocale(context, displayLocale) { it.getString(nameResId, replacementString) }
        }.getOrNull() ?: locale().localizedDisplayName(context, displayLocale)
        val displayName = StringUtils.capitalizeFirstCodePoint(name, actualDisplayLocale)
        if (displayLocale == null && !containsExtraValueKey(ExtraValue.IS_ADDITIONAL_SUBTYPE))
            resourceSubtypeDisplayNameCache[hashCode()] = displayName
        return displayName
    }

    fun getMainLayoutDisplayName(layoutName: String): String? =
        if (LayoutUtilsCustom.isCustomLayout(layoutName)) LayoutUtilsCustom.getDisplayName(layoutName)
        else keyboardLayoutToDisplayName[layoutName]

    fun getLayoutDisplayNameInSystemLocale(mainLayoutName: String, locale: Locale): String {
        getMainLayoutDisplayName(mainLayoutName)?.let { return it } // works for custom and latin layouts

        // we have some locale-specific layout, use the subtype name
        for (subtype in SubtypeSettings.getResourceSubtypesForLocale(locale)) {
            if (mainLayoutName == getMainLayoutFromExtraValue(subtype.extraValue))
                return subtype.displayName()
        }
        return mainLayoutName // should never happen...
    }

    @JvmStatic
    fun getCombiningRulesExtraValue(subtype: InputMethodSubtype): String? = subtype.getExtraValueOf(ExtraValue.COMBINING_RULES)

    // Special language code to represent "no language".
    const val NO_LANGUAGE = "zz"
    const val QWERTY = "qwerty"
    const val EMOJI = "emoji"
    val UNKNOWN_KEYBOARD_LAYOUT  = R.string.subtype_generic
}
