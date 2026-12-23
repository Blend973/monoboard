// SPDX-License-Identifier: GPL-3.0-only
package com.monoboard.app.settings.dialogs

import android.text.TextUtils
import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.monoboard.app.keyboard.KeyboardSwitcher
import com.monoboard.app.R
import com.monoboard.app.latin.utils.LayoutType
import com.monoboard.app.latin.utils.LayoutUtilsCustom
import com.monoboard.app.latin.utils.Log
import com.monoboard.app.latin.utils.SubtypeSettings
import com.monoboard.app.latin.utils.getActivity
import com.monoboard.app.latin.utils.getStringResourceOrName
import com.monoboard.app.latin.utils.CloseIcon
import com.monoboard.app.settings.SettingsActivity
import com.monoboard.app.latin.utils.Theme
import com.monoboard.app.settings.contentTextDirectionStyle
import com.monoboard.app.settings.initPreview
import com.monoboard.app.latin.utils.previewDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun LayoutEditDialog(
    onDismissRequest: () -> Unit,
    layoutType: LayoutType,
    initialLayoutName: String,
    startContent: String? = null,
    locale: Locale? = null,
    onEdited: (newLayoutName: String) -> Unit = { },
    isNameValid: ((String) -> Boolean)?
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val startIsCustom = LayoutUtilsCustom.isCustomLayout(initialLayoutName)
    var displayNameValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(
            if (startIsCustom) LayoutUtilsCustom.getDisplayName(initialLayoutName)
            else initialLayoutName.getStringResourceOrName("layout_", ctx)
        ))
    }
    val initialText = remember {
        startContent ?: LayoutUtilsCustom.getLayoutFile(initialLayoutName, layoutType, ctx).readText()
    }
    val textState = rememberTextFieldState(initialText, TextRange(0))
    val validationJob = remember { ValidationJob() }
    var validatedText by remember { mutableStateOf<String?>(null) }
    var isValidating by remember { mutableStateOf(false) }
    val nameValid = displayNameValue.text.isNotBlank()
            && (
                (startIsCustom && LayoutUtilsCustom.getLayoutName(displayNameValue.text, layoutType, locale) == initialLayoutName)
                || isNameValid?.let { it(LayoutUtilsCustom.getLayoutName(displayNameValue.text, layoutType, locale)) } == true
            )

    TextInputDialog(
        onDismissRequest = {
            validationJob.job?.cancel()
            onDismissRequest()
        },
        onConfirmed = {
            val newLayoutName = LayoutUtilsCustom.getLayoutName(displayNameValue.text, layoutType, locale)
            if (startIsCustom && initialLayoutName != newLayoutName) {
                LayoutUtilsCustom.getLayoutFile(initialLayoutName, layoutType, ctx).delete()
                SubtypeSettings.onRenameLayout(layoutType, initialLayoutName, newLayoutName, ctx)
            }
            LayoutUtilsCustom.getLayoutFile(newLayoutName, layoutType, ctx).writeText(it)
            LayoutUtilsCustom.onLayoutFileChanged()
            onEdited(newLayoutName)
            (ctx.getActivity() as? SettingsActivity)?.prefChanged()
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        },
        confirmButtonText = stringResource(R.string.save),
        textState = textState,
        singleLine = false,
        title = {
            if (isNameValid == null)
                Text(displayNameValue.text)
            else
                TextField(
                    value = displayNameValue,
                    onValueChange = { displayNameValue = it },
                    isError = !nameValid,
                    supportingText = { if (!nameValid) Text(stringResource(R.string.name_invalid)) },
                    trailingIcon = { if (!nameValid) CloseIcon(R.string.name_invalid) },
                    textStyle = contentTextDirectionStyle,
                )
        },
        isValid = { TextUtils.equals(textState.text, validatedText) && nameValid },
        validateButtonEnabled = !isValidating,
        onValidate = { text ->
            if (!isValidating) {
                validatedText = null
                isValidating = true
                validationJob.job = scope.launch {
                    try {
                        val valid = withContext(Dispatchers.Default) {
                            LayoutUtilsCustom.checkLayout(text, ctx)
                        }
                        // ignore stale result if the user edited while validation was running
                        if (textState.text.toString() != text) return@launch
                        if (valid) {
                            validatedText = text
                            Toast.makeText(ctx, ctx.getString(R.string.layout_valid), Toast.LENGTH_SHORT).show()
                        } else {
                            val message = Log.getLog(10)
                                .lastOrNull { it.tag == "LayoutUtilsCustom" }?.message
                                ?.split("\n")?.take(2)?.joinToString("\n")
                            Toast.makeText(ctx, ctx.getString(R.string.layout_error, message), Toast.LENGTH_LONG).show()
                        }
                    } finally {
                        isValidating = false
                        validationJob.job = null
                    }
                }
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = false),
        modifier = Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.systemBars))
            .padding(horizontal = 16.dp), // dialog is rather wide, but shouldn't go all the way to the screen edges
        reducePadding = true,
    )
}

private class ValidationJob(var job: Job? = null)

@Preview
@Composable
private fun Preview() {
    val content = LocalContext.current.assets.open("layouts/main/qwerty.txt").reader().readText()
    initPreview(LocalContext.current)
    Theme(previewDark) {
        LayoutEditDialog({}, LayoutType.MAIN, "qwerty", locale = Locale.ENGLISH, startContent = content) { true }
    }
}
