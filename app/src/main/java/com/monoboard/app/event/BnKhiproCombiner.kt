// SPDX-License-Identifier: GPL-3.0-only

package com.monoboard.app.event

import com.monoboard.app.keyboard.internal.keyboard_parser.floris.KeyCode
import com.monoboard.app.latin.common.Constants
import com.monoboard.app.latin.settings.Settings
import com.monoboard.app.latin.utils.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.ArrayList

/**
 * Bengali Khipro combiner – faithful to the published m17n spec (bn-khipro.mim).
 *
 * The engine parses the bundled m17n file at runtime into a small instruction set
 * and re-evaluates the full composing buffer after every keystroke to provide
 * deterministic, longest-match behavior.
 */
class BnKhiproCombiner(
    private val engine: KhiproEngine = Companion.engine
) : Combiner {

    private val composingText = StringBuilder()

    override fun processEvent(previousEvents: ArrayList<Event>?, event: Event): Event {
        val codePoint = event.codePoint

        // Shift does not affect composition
        if (event.keyCode == KeyCode.SHIFT) return event

        // Backspace inside composition -> remove last latin char and stay consumed
        if (event.keyCode == KeyCode.DELETE) {
            if (composingText.isNotEmpty()) {
                val cp = composingText.codePointBefore(composingText.length)
                composingText.delete(composingText.length - Character.charCount(cp), composingText.length)
                // When we delete the last composing code point, we need to exit composing cleanly.
                // Returning a SPACE keypress chained with the original DELETE prevents the
                // DELETE from affecting committed text.
                if (composingText.isEmpty()) {
                    reset()
                    return Event.createHardwareKeypressEvent(0x20, Constants.CODE_SPACE, 0, event, event.isKeyRepeat)
                }
                return Event.createConsumedEvent(event)
            }
            // If we have no composing state, let backspace propagate to delete previous editor contents.
            return event
        }

        // Commit composition on whitespace or any other functional key (including enter, punctuation keys routed as functional)
        val isValidCodePoint = codePoint != Integer.MAX_VALUE && Character.isValidCodePoint(codePoint)
        val isWhitespace = isValidCodePoint && Character.isWhitespace(codePoint)

        if (event.isFunctionalKeyEvent || isWhitespace) {
            return commitAndReset(event)
        }

        if (!isValidCodePoint) return Event.createConsumedEvent(event)

        composingText.append(Character.toChars(codePoint))
        return Event.createConsumedEvent(event)
    }

    override val combiningStateFeedback: CharSequence
        get() = engine.convert(composingText.toString())

    override fun reset() {
        composingText.setLength(0)
        engine.resetState()
    }

    private fun commitAndReset(event: Event): Event {
        val converted = combiningStateFeedback
        reset()
        return Event.createSoftwareTextEvent(converted, KeyCode.MULTIPLE_CODE_POINTS, event)
    }

    companion object {
        private const val SPEC_ASSET = "bn-khipro.mim"

        /**
         * Lazy loader shared across instances. Falls back to bundled resource if assets are missing
         * (e.g. during JVM unit tests).
         */
        val engine: KhiproEngine by lazy {
            val ctx = Settings.getCurrentContext()
            val specText = try {
                ctx.assets.open(SPEC_ASSET).use { input ->
                    BufferedReader(InputStreamReader(input)).readText()
                }
            } catch (e: Exception) {
                Log.w("BnKhiproCombiner", "Could not load spec from assets, falling back to classpath", e)
                try {
                    BnKhiproCombiner::class.java.classLoader
                        ?.getResourceAsStream(SPEC_ASSET)
                        ?.bufferedReader()?.readText()
                } catch (_: Exception) {
                    null
                }
            }
            if (specText.isNullOrBlank()) {
                // Fatal: keep engine with empty spec to avoid crashes, but log loudly.
                Log.e("BnKhiproCombiner", "bn-khipro.mim could not be loaded; Khipro combiner disabled")
                KhiproEngine("")
            } else {
                KhiproEngine(specText)
            }
        }
    }
}
