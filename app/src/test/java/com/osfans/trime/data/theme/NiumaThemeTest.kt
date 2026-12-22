// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.theme

import android.view.KeyEvent
import com.osfans.trime.data.theme.model.KeyActionToken
import com.osfans.trime.ime.keyboard.KeyCode
import com.osfans.trime.ime.keyboard.NiumaShortcutState
import com.osfans.trime.ime.keyboard.NiumaSideColumnPolicy
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.collections.shouldContainAll
import java.io.File

/** Exercises the production Kotlin theme decoder, not just librime's YAML compiler. */
class NiumaThemeTest : FunSpec({
    fun load(): Theme {
        val dir = File("src/main/assets/shared")
        // Configuration id includes .trime; runtime lookup appends only .yaml.
        val source = requireNotNull(ThemeLoader.findSourceFile("niuma_glass.trime", listOf(dir)))
        source.name shouldBe "niuma_glass.trime.yaml"
        val node = ThemeTestSupport.yaml.parseToYamlNode(source.readText())
        return ThemeLoader.decodeSource("niuma_glass.trime", node) { id ->
            val candidate = File(dir, "$id.yaml")
            if (candidate.isFile) ThemeTestSupport.yaml.parseToYamlNode(candidate.readText()) else null
        }
    }

    test("custom theme expands upstream and has two day/night schemes and stock utility keyboards") {
        val theme = load()
        theme.name shouldBe "液态玻璃"
        theme.presetColorSchemes.keys.shouldContainAll("default", "niuma_dark")
        theme.presetKeyboards.keys.shouldContainAll("default", "number", "symbols", "niuma_edit")
        theme.style.candidateViewHeight shouldBe 38
        // KeyboardWindow smart matching resolves schema id before qwerty.
        theme.presetKeyboards.getValue("niuma_glass").importPreset shouldBe "default"
        theme.presetKeyboards.getValue("qwerty").importPreset shouldBe "default"
    }
    test("custom utility keyboards decode click and upper swipe as distinct actions") {
        val keyboards = load().presetKeyboards
        fun key(layout: String, token: String) = keyboards.getValue(layout).keys.single {
            (it.click as? KeyActionToken.Plain)?.token == token
        }
        val symbolUpper = mapOf("~" to "`", "(" to "{", ")" to "}", "[" to "【", "]" to "】", "/" to "√", "-" to "_")
        for ((lower, upper) in symbolUpper) {
            val symbol = key("symbols", lower)
            symbol.swipeUp shouldBe KeyActionToken.Plain(upper)
            symbol.longClick shouldBe symbol.swipeUp
        }
        key("default", "Shift_L").labelSymbol shouldBe "vec@capslock"
    }
    test("numeric footer reserves a genuine fourth row, aligned left and centered across the full keyboard") {
        val theme = load()
        val number = theme.presetKeyboards.getValue("number")
        val strip = requireNotNull(number.sideColumn)
        strip.aboveBottomRow shouldBe true
        number.lastKeySpansPreviousRow shouldBe true
        number.rightColumnRows shouldBe listOf(1, 2)
        number.alignBottomRowToColumns shouldBe true
        strip.visible shouldBe 4
        strip.keys.map { (it.click as KeyActionToken.Plain).token } shouldBe
            listOf("+", "-", "*", "/", "×", "÷", "=", "%", "#", "@", ":")
        val starts = NiumaSideColumnPolicy.rowStarts(number.rowLengths, number.keys.size).toList()
        starts shouldBe listOf(0, 4, 8, 11)
        val bottom = number.keys.drop(starts.last())
        bottom.map { (it.click as KeyActionToken.Plain).token } shouldBe listOf(
            "Keyboard_default", "niuma_number_symbols", "KP_0", ".", "Return",
        )
        number.asciiMode shouldBe 1
        number.resetAsciiMode shouldBe true
        theme.presetKeys.getValue("niuma_number_symbols").apply {
            label shouldBe "vec@symbol"
            label shouldBe theme.presetKeys.getValue("Keyboard_symbols").label
            send shouldBe "Eisu_toggle"
            select shouldBe "symbols"
        }
        theme.presetKeys.getValue("Keyboard_default").select shouldBe ".default"
        bottom[2].longClick shouldBe null
        number.keys.none { it.swipeUp != null } shouldBe true
        for (width in listOf(320, 393, 720, 1080, 1440)) {
            val stripWidth = (width * strip.width / 100).toInt()
            val left = NiumaSideColumnPolicy.rowLeft(3, starts.size, stripWidth, strip.aboveBottomRow)
            left shouldBe 0
            NiumaSideColumnPolicy.rowLeft(2, starts.size, stripWidth, strip.aboveBottomRow) shouldBe stripWidth
            val span = requireNotNull(NiumaSideColumnPolicy.bottomSpan(
                listOf(48, 49, 50, 51), width, stripWidth,
                bottom.dropLast(1).sumOf { it.width.toDouble() }.toFloat(),
                bottom.sumOf { it.width.toDouble() }.toFloat(),
                symmetric = number.alignBottomRowToColumns,
            ))
            span.firstRow shouldBe 2
            span.left shouldBe width - stripWidth
            span.top shouldBe 97
            span.height shouldBe 101
            val digitRows = (0..2).map { row ->
                val weights = number.keys.subList(starts[row], starts[row + 1]).map { it.width }
                val utility = (row + 1) in number.rightColumnRows
                val rowEdges = NiumaSideColumnPolicy.alignedRowEdges(weights, stripWidth, span.left, width, utility)
                rowEdges.size shouldBe (if (utility) 4 else 3)
                if (utility) rowEdges.last() shouldBe width
                rowEdges[2] shouldBe span.left
                rowEdges.take(3)
            }
            // All three digit columns and the function column share exact pixel edges.
            digitRows[0] shouldBe digitRows[1]
            digitRows[0] shouldBe digitRows[2]
            val footer = NiumaSideColumnPolicy.footerEdges(stripWidth, digitRows[2], width)
            footer.size shouldBe bottom.size
            footer.first() shouldBe stripWidth // 返回 matches the symbol strip.
            footer.drop(1).dropLast(1) shouldBe digitRows[0] // 符号 / 0 / . match the digit columns.
            footer.last() shouldBe width
            (kotlin.math.abs(footer[1] + footer[2] - width) <= 1) shouldBe true
        }
    }
    test("shortcut layer keeps direct chords on the first row and exposes all letters") {
        val theme = load()
        fun tokens(id: String) = theme.presetKeyboards.getValue(id).keys.map {
            (it.click as? KeyActionToken.Plain)?.token
        }
        val nav = theme.presetKeyboards.getValue(NiumaShortcutState.NAV)
        val abc = theme.presetKeyboards.getValue(NiumaShortcutState.ABC)
        nav.rowLengths shouldBe listOf(5, 5, 5, 5)
        abc.rowLengths shouldBe listOf(5, 10, 11, 9, 5)
        val navTokens = tokens(NiumaShortcutState.NAV)
        val abcTokens = tokens(NiumaShortcutState.ABC)
        navTokens.take(5) shouldBe listOf(
            "niuma_shortcut_tab", "niuma_shortcut_alt_down", "niuma_shortcut_shift_tab", "Escape", "niuma_shortcut_enter",
        )
        abcTokens.take(5) shouldBe navTokens.take(5)
        abcTokens.drop(5).dropLast(5).filterNotNull().joinToString("") shouldBe "qwertyuiopasdfghjklzxcvbnm"
        navTokens.takeLast(5).take(4) shouldBe abcTokens.takeLast(5).take(4)
        navTokens.takeLast(5).first() shouldBe "Keyboard_default"
        theme.presetKeys.getValue("niuma_shortcut_show_abc").select shouldBe NiumaShortcutState.ABC
        theme.presetKeys.getValue("niuma_shortcut_show_nav").select shouldBe NiumaShortcutState.NAV
        val original = KeyCode.androidKeyNameToCode
        try {
            KeyCode.androidKeyNameToCode = { 0 } // JVM: verify the app's Rime-name map without the platform stub.
            fun resolve(id: String) = KeyCode.parse(theme.presetKeys.getValue(id).send)
            resolve("niuma_shortcut_tab") shouldBe (KeyEvent.KEYCODE_TAB to 0)
            resolve("niuma_shortcut_alt_down") shouldBe (KeyEvent.KEYCODE_DPAD_DOWN to KeyEvent.META_ALT_ON)
            resolve("niuma_shortcut_shift_tab") shouldBe (KeyEvent.KEYCODE_TAB to KeyEvent.META_SHIFT_ON)
            resolve("niuma_shortcut_ctrl") shouldBe (KeyEvent.KEYCODE_CTRL_LEFT to 0)
            resolve("niuma_shortcut_alt") shouldBe (KeyEvent.KEYCODE_ALT_LEFT to 0)
            resolve("niuma_shortcut_shift") shouldBe (KeyEvent.KEYCODE_SHIFT_LEFT to 0)
            resolve("Page_Up") shouldBe (KeyEvent.KEYCODE_PAGE_UP to 0)
            resolve("Page_Down") shouldBe (KeyEvent.KEYCODE_PAGE_DOWN to 0)
        } finally {
            KeyCode.androidKeyNameToCode = original
        }
    }
    test("QWERTY rows retain all 26 letters and widths sum to four complete rows") {
        val keyboard = load().presetKeyboards.getValue("default")
        keyboard.asciiMode shouldBe 0
        val letters = keyboard.keys.mapNotNull { (it.click as? KeyActionToken.Plain)?.token }
            .filter { it.length == 1 && it[0] in 'a'..'z' }
        letters.toSet() shouldBe ('a'..'z').map { it.toString() }.toSet()
        keyboard.keys.sumOf { if (it.width > 0f) it.width.toDouble() else keyboard.width.toDouble() } shouldBe 400.0
    }
    test("bottom row follows requested order and space has equal total width on both sides") {
        val keyboard = load().presetKeyboards.getValue("default")
        val row = keyboard.keys.takeLast(7)
        row.map { (it.click as KeyActionToken.Plain).token } shouldBe listOf(
            "Keyboard_number", "Menu", ",", "space", ".", "Keyboard_symbols", "Return",
        )
        row.map { it.width } shouldBe listOf(12f, 12f, 10f, 32f, 10f, 12f, 12f)
        row.take(3).sumOf { it.width.toDouble() } shouldBe 34.0
        row.takeLast(3).sumOf { it.width.toDouble() } shouldBe 34.0
        row.sumOf { it.width.toDouble() } shouldBe 100.0
    }
    test("liquid glass has transparent candidate surfaces and low-transparency keys in both palettes") {
        val theme = load()
        theme.style.candidateBorder shouldBe 0
        theme.style.keyTextSize shouldBe 24f
        theme.style.symbolTextSize shouldBe 9f
        for (id in listOf("default", "niuma_dark")) {
            val scheme = theme.presetColorSchemes.getValue(id)
            for (key in listOf("candidate_background", "candidate_border_color", "hilited_candidate_back_color", "hilited_back_color", "keyboard_background")) {
                scheme.getValue(key) shouldBe "0x00000000"
            }
            val argb = scheme.getValue("key_back_color").removePrefix("0x").toLong(16)
            ((argb ushr 24) in 150L..210L) shouldBe true
        }
    }
    test("automatic day night resolution keeps labels and native masks on the same side") {
        val schemes = load().presetColorSchemes
        for (night in listOf(false, true)) {
            val resolved = ColorSchemeResolver.resolve(schemes, "default", true, night)
            val glyph = resolved.getValue("key_text_color").removePrefix("0x").toLong(16).toInt()
            com.osfans.trime.ime.glass.LiquidGlassStyle.isDarkForKeyText(glyph) shouldBe night
        }
    }
    test("embedded raw-code styling remains readable without a separate text rectangle") {
        val theme = load()
        theme.preedit.alpha shouldBe 1f
        theme.preedit.horizontalPadding shouldBe 0
        theme.preedit.foreground.fontSize shouldBe 16f
        for (id in listOf("default", "niuma_dark")) {
            theme.presetColorSchemes.getValue(id).getValue("text_back_color") shouldBe "0x00000000"
        }
    }
    test("shortcut icon is an independent toolbar action immediately left of edit") {
        val theme = load()
        val buttons = theme.toolBar.buttons.drop(1).asReversed()
        val shortcuts = buttons.single { it.action == NiumaShortcutState.TOOLBAR_ACTION }
        buttons[buttons.indexOf(shortcuts) + 1].action shouldBe "niuma_edit"
        shortcuts.foreground.style shouldBe "vec@shortcuts"
        theme.presetKeys.getValue(shortcuts.action).select shouldBe NiumaShortcutState.TOOLBAR_TARGET
        theme.presetKeys.getValue("niuma_edit").select shouldBe "niuma_edit"
    }
    test("toolbar includes real voice and local clipboard/edit/phrase/emoji actions") {
        val toolbar = load().toolBar
        toolbar.buttons.map { it.action }.shouldContainAll(
            "VOICE_ASSIST", "liquid_keyboard_emoji", "clipboard_window", "niuma_edit", "niuma_phrases", "Hide",
        )
        toolbar.primaryButton?.action shouldBe "Settings"
        toolbar.buttons.single { it.action == "liquid_keyboard_emoji" }.foreground?.style shouldBe "vec@emoji"
        toolbar.buttons.single { it.action == "liquid_keyboard_emoji" }.foreground?.fontSize shouldBe 20f
        toolbar.buttons.single { it.action == "VOICE_ASSIST" }.foreground?.style shouldBe "vec@voice"
        toolbar.primaryButton?.foreground?.style shouldBe "vec@settings"
        toolbar.buttons.all { it.size == listOf(if (it.action == "Hide") 36 else if (it.action == "liquid_keyboard_emoji") 40 else 42, 38) } shouldBe true
    }
    test("space long-press routes to the existing voice assistant without changing click") {
        val keyboard = load().presetKeyboards.getValue("default")
        val space = keyboard.keys.single { (it.click as? KeyActionToken.Plain)?.token == "space" }
        (space.longClick as? KeyActionToken.Plain)?.token shouldBe "VOICE_ASSIST"
        load().presetKeys.getValue("space").repeatable shouldBe false
        load().presetKeys.getValue("Return1").label shouldBe "enter_labels"
        space.width shouldBe 32f
        // Bottom-row widths and order are unchanged by the label additions.
        val row = keyboard.keys.takeLast(7)
        row.map { it.width } shouldBe listOf(12f, 12f, 10f, 32f, 10f, 12f, 12f)
    }
    test("function keys carry vec@ glyph labels while keeping their real actions") {
        val keyboard = load().presetKeyboards.getValue("default")
        fun labelOf(action: String): String? =
            keyboard.keys.firstOrNull { (it.click as? KeyActionToken.Plain)?.token == action }?.label
        labelOf("Shift_L") shouldBe "vec@shift"
        labelOf("BackSpace") shouldBe "vec@backspace"
        labelOf("Keyboard_number") shouldBe "vec@number"
        labelOf("Menu") shouldBe "vec@schema"
        labelOf("space") shouldBe "vec@space"
        labelOf("Keyboard_symbols") shouldBe "vec@symbol"
        keyboard.keys.single { (it.click as? KeyActionToken.Plain)?.token == "space" }.labelSymbol shouldBe "vec@voice"
        // Menu keeps its long-press mode switch; letters are untouched.
        val menu = keyboard.keys.single { (it.click as? KeyActionToken.Plain)?.token == "Menu" }
        (menu.longClick as? KeyActionToken.Plain)?.token shouldBe "Mode_switch"
        (menu.swipeUp as? KeyActionToken.Plain)?.token shouldBe "Mode_switch"
        val letters = keyboard.keys.mapNotNull { (it.click as? KeyActionToken.Plain)?.token }
            .filter { it.length == 1 && it[0] in 'a'..'z' }
        letters.toSet() shouldBe ('a'..'z').map { it.toString() }.toSet()
    }
})
