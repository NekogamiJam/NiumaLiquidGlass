// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ime.keyboard

import android.view.KeyEvent

/** One-shot modifiers owned by the shortcut layer, never by the ordinary IME keyboard. */
internal class NiumaShortcutState {
    private var armed = 0

    fun isArmed(code: Int): Boolean = armed and modifierOf(code) != 0

    fun clear() {
        armed = 0
    }

    /** Null means a modifier toggle, not an event to send. Explicit chords take precedence. */
    fun takeKey(code: Int, fixedModifiers: Int): Int? {
        val toggle = modifierOf(code)
        if (toggle != 0) {
            armed = armed xor toggle
            return null
        }
        val modifiers = if (fixedModifiers != 0) fixedModifiers else armed
        clear()
        return modifiers
    }

    private fun modifierOf(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_CTRL_LEFT -> KeyEvent.META_CTRL_ON
        KeyEvent.KEYCODE_ALT_LEFT -> KeyEvent.META_ALT_ON
        KeyEvent.KEYCODE_SHIFT_LEFT -> KeyEvent.META_SHIFT_ON
        else -> 0
    }

    companion object {
        const val TOOLBAR_ACTION = "niuma_shortcut_toolbar"
        const val TOOLBAR_TARGET = ".niuma_shortcuts"
        const val NAV = "niuma_shortcuts"
        const val ABC = "niuma_shortcuts_abc"

        fun isShortcutLayout(id: String): Boolean = id == NAV || id == ABC

        fun toolbarTarget(current: String, previous: String): String =
            if (isShortcutLayout(current)) previous.ifEmpty { ".default" } else NAV
    }
}
