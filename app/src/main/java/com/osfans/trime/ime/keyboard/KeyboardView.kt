/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.children
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.ime.broadcast.EnterKeyDisplayDelegate
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.glass.GlassKeySurface
import com.osfans.trime.ime.glass.LiquidGlassStyle
import com.osfans.trime.ime.popup.PopupDelegate
import splitties.dimensions.dp

// TODO: move layout calculation responsibilities from Keyboard to KeyboardView using ConstraintLayout
@SuppressLint("ViewConstructor")
class KeyboardView internal constructor(
    context: Context,
    private val theme: Theme,
    private val keyboard: Keyboard,
    val popup: PopupDelegate,
    val service: TrimeInputMethodService,
    private val keyboardActionListener: KeyboardActionListener,
    private val enterKeyDisplay: EnterKeyDisplayDelegate,
    private val shortcutState: NiumaShortcutState? = null,
) : FrameLayout(context) {

    private val keys get() = keyboard.keys
    private var sideColumnSurface: GlassKeySurface? = null
    private var sideColumnContent: LinearLayout? = null

    internal val isShortcutLayout get() = shortcutState != null

    internal fun isShortcutModifierArmed(code: Int) = shortcutState?.isArmed(code) == true

    internal fun pressShortcut(action: KeyAction, pressEpoch: Long) {
        val state = shortcutState ?: return
        if (!isShown || service.niumaGestureSessionGuard(pressEpoch)?.invoke() != true) return
        if (action.code == KeyEvent.KEYCODE_EISU) {
            keyboardActionListener.onAction(action)
            return
        }
        if (!KeyCode.isStandardKey(action.code)) return
        val modifiers = state.takeKey(action.code, action.modifier)
        invalidateAllKeys()
        if (modifiers == null) return
        // Explicit editor events: no Rime key binding, gesture, or text fallback can swallow Tab/Alt+Down.
        service.onNiumaInputAction(resetContext = true)
        service.cancelNiumaVoiceInput()
        service.sendDownUpKeyEvent(action.code, service.meta(
            ctrl = modifiers and KeyEvent.META_CTRL_ON != 0,
            alt = modifiers and KeyEvent.META_ALT_ON != 0,
            shift = modifiers and KeyEvent.META_SHIFT_ON != 0,
        ))
    }

    internal val labelEnter: String
        get() = enterKeyDisplay.keyLabel
    internal val enterKeyGlyph: String
        get() = enterKeyDisplay.keyGlyph
    internal val keyTextSize = theme.style.keyTextSize
    internal val keyLongTextSize = theme.style.keyLongTextSize.takeIf { it > 0 } ?: keyTextSize
    internal val symbolTextSize = theme.style.symbolTextSize.takeIf { it > 0 } ?: keyTextSize
    internal val popupOnKeyPress by AppPrefs.defaultInstance().keyboard.popupOnKeyPress
    internal val hookShiftArrow: Boolean by AppPrefs.defaultInstance().keyboard.hookShiftArrow
    internal val hideKeySymbol: Boolean by AppPrefs.defaultInstance().keyboard.hideKeySymbol
    internal val hideKeyHint: Boolean by AppPrefs.defaultInstance().keyboard.hideKeyHint

    init {
        setWillNotDraw(false)
        buildKeyViews()
    }

    private fun buildKeyViews() {
        removeAllViews()

        keys.forEachIndexed { index, key ->
            val keyView = createKeyView(index, key)
            addView(keyView)
        }

        buildSideColumnView()
    }

    /**
     * Appends the optional side column as one shared surface and one [ScrollView].
     * The panel stays the last child, so main keys keep
     * their child indices 0..n-1 and [invalidateKeyByIndex] semantics are intact.
     */
    private fun buildSideColumnView() {
        val sideKeys = keyboard.sideColumnKeys
        if (sideKeys.isEmpty() || keyboard.sideColumnWidthPx <= 0) return

        // Use the same inset, transparent fill and fine stroke as the main keycaps.
        // The scroll contents draw only glyphs and feedback over this single surface.
        val insetX = keyboard.horizontalGap / 2
        val insetY = keyboard.verticalGap / 2
        val panelWidth = keyboard.sideColumnWidthPx - 2 * insetX
        val panelHeight = keyboard.sideColumnHeightPx - 2 * insetY
        if (panelWidth <= 0 || panelHeight <= 0) return

        val radius = dp(sideKeys.first().roundCorner.coerceAtLeast(0f))
        val panel = FrameLayout(context).apply {
            layoutParams = LayoutParams(panelWidth, panelHeight).apply {
                leftMargin = insetX
                topMargin = insetY
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
            clipToOutline = true
        }
        val surface = GlassKeySurface(context)
        sideColumnSurface = surface
        panel.addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val strip = ScrollView(context).apply {
            id = SIDE_COLUMN_STRIP_ID
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            isHorizontalScrollBarEnabled = false
            scrollBarSize = dp(2)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val visible = keyboard.sideColumnVisible
        val itemHeight = NiumaSideColumnPolicy.itemHeight(panelHeight, visible)
        sideKeys.forEachIndexed { index, key ->
            val keyView = KeyView(context, theme, key, keyboard, this, keyboardActionListener).apply {
                id = SIDE_COLUMN_KEY_ID_BASE + index
                // The first screen uses every pixel without showing a sliver of the fifth item.
                val remainder = (panelHeight - itemHeight * visible).coerceAtLeast(0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, itemHeight + if (index < remainder) 1 else 0,
                )
                sideColumnPlain = true
            }
            column.addView(keyView)
        }

        sideColumnContent = column
        strip.addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        panel.addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(panel)
    }

    /** Restyle the shared surface and its glyphs without rebuilding or resetting the scroll position. */
    fun refreshColors() {
        sideColumnSurface?.let { surface ->
            val key = keyboard.sideColumnKeys.first()
            val textColor = ColorManager.currentScope()?.colors?.keyTextColor ?: key.getTextColor()
            surface.updateAppearance(
                LiquidGlassStyle.isDarkForKeyText(textColor), dp(key.roundCorner.coerceAtLeast(0f)), pressed = false,
            )
        }
        sideColumnContent?.children?.forEach { it.invalidate() }
        invalidateAllKeys()
    }

    private fun createKeyView(index: Int, key: Key): KeyView = KeyView(context, theme, key, keyboard, this, keyboardActionListener).apply {
        id = index

        val totalWidth = key.width + key.extraWidthLeft + key.extraWidthRight
        layoutParams = LayoutParams(totalWidth, key.height)

        translationX = (key.x - key.extraWidthLeft).toFloat()
        translationY = key.y.toFloat()

        setPadding(
            keyboard.horizontalGap / 2 + key.extraWidthLeft,
            keyboard.verticalGap / 2,
            keyboard.horizontalGap / 2 + key.extraWidthRight,
            keyboard.verticalGap / 2,
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fullWidth = keyboard.minWidth + paddingLeft + paddingRight
        val fullHeight = keyboard.height + paddingTop + paddingBottom

        val measuredWidth = minOf(
            MeasureSpec.getSize(widthMeasureSpec),
            fullWidth,
        )

        measureChildren(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(measuredWidth, fullHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
    }

    fun invalidateAllKeys() {
        children.forEach { it.invalidate() }
    }

    fun invalidateKeyByIndex(index: Int) {
        getChildAt(index)?.invalidate()
    }

    val isCapsOn: Boolean
        get() = keyboard.mShiftKey?.isOn == true

    fun onDetach() {
        popup.dismissAll()
    }

    companion object {
        /** Side strip ids sit above any realistic main key count so both id spaces never collide. */
        private const val SIDE_COLUMN_STRIP_ID = 0x5C01000
        private const val SIDE_COLUMN_KEY_ID_BASE = 0x5C01001
    }
}
