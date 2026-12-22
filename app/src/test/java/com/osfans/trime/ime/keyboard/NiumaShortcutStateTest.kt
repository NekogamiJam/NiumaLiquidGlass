// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ime.keyboard

import android.view.KeyEvent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class NiumaShortcutStateTest : FunSpec({
    test("toolbar opens shortcuts directly and closes either layer to its originating keyboard") {
        NiumaShortcutState.toolbarTarget("niuma_glass", "niuma_glass") shouldBe NiumaShortcutState.NAV
        NiumaShortcutState.toolbarTarget("niuma_edit", "niuma_edit") shouldBe NiumaShortcutState.NAV
        NiumaShortcutState.toolbarTarget(NiumaShortcutState.NAV, "niuma_glass") shouldBe "niuma_glass"
        NiumaShortcutState.toolbarTarget(NiumaShortcutState.ABC, "number") shouldBe "number"
        NiumaShortcutState.toolbarTarget(NiumaShortcutState.NAV, "") shouldBe ".default"
    }

    test("plain Tab and the fixed Alt chord never require an armed modifier") {
        val state = NiumaShortcutState()
        state.takeKey(KeyEvent.KEYCODE_TAB, 0) shouldBe 0
        state.takeKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_ALT_ON) shouldBe KeyEvent.META_ALT_ON
        state.takeKey(KeyEvent.KEYCODE_DPAD_DOWN, 0) shouldBe 0
    }

    test("one-shot modifiers stack and are consumed by the next target") {
        val state = NiumaShortcutState()
        state.takeKey(KeyEvent.KEYCODE_CTRL_LEFT, 0) shouldBe null
        state.takeKey(KeyEvent.KEYCODE_SHIFT_LEFT, 0) shouldBe null
        state.isArmed(KeyEvent.KEYCODE_CTRL_LEFT) shouldBe true
        state.isArmed(KeyEvent.KEYCODE_SHIFT_LEFT) shouldBe true
        state.takeKey(KeyEvent.KEYCODE_Z, 0) shouldBe (KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        state.isArmed(KeyEvent.KEYCODE_SHIFT_LEFT) shouldBe false
        state.takeKey(KeyEvent.KEYCODE_Z, 0) shouldBe 0
    }

    test("a fixed chord overrides and consumes pending modifiers; toggles can be cancelled") {
        val state = NiumaShortcutState()
        state.takeKey(KeyEvent.KEYCODE_CTRL_LEFT, 0)
        state.takeKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_ALT_ON) shouldBe KeyEvent.META_ALT_ON
        state.isArmed(KeyEvent.KEYCODE_CTRL_LEFT) shouldBe false
        repeat(2) { state.takeKey(KeyEvent.KEYCODE_ALT_LEFT, 0) }
        state.isArmed(KeyEvent.KEYCODE_ALT_LEFT) shouldBe false
        state.takeKey(KeyEvent.KEYCODE_SHIFT_LEFT, 0)
        state.clear()
        state.takeKey(KeyEvent.KEYCODE_TAB, 0) shouldBe 0
    }
})
