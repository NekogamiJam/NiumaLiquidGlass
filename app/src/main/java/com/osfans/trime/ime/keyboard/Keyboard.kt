/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.content.Context
import android.view.KeyEvent
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.model.TextKeyboard
import com.osfans.trime.data.theme.model.orAbsent
import com.osfans.trime.ime.keyboard.KeyboardPrefs.isLandscapeMode
import splitties.bitflags.hasFlag
import splitties.dimensions.dp
import kotlin.math.abs
import kotlin.math.pow

/** 從YAML中加載鍵盤配置，包含多個[按鍵][Key]。  */
@Suppress("ktlint:standard:property-naming")
class Keyboard(
    private val context: Context,
    private val theme: Theme,
    private val allowedWidth: Int,
    selfConfig: TextKeyboard? = null,
) {

    /** 按鍵默認水平間距  */
    internal val horizontalGap: Int =
        resolvePositive(selfConfig?.horizontalGap, theme.style.horizontalGap) { context.dp(it) }

    /** 默認鍵寬  */
    private val keyWidth: Int = (allowedWidth * theme.style.keyWidth / 100).toInt()

    /** 默認鍵高 (NOTE: 无需 dp 转换，会被 keyboardHeight 等比例缩放) */
    private val keyHeight: Int =
        resolvePositive(selfConfig?.height?.toInt(), theme.style.keyHeight)

    /** 默認行距  */
    internal val verticalGap: Int =
        resolvePositive(selfConfig?.verticalGap, theme.style.verticalGap) { context.dp(it) }

    /** 默認按鍵圓角半徑  */
    val roundCorner: Float =
        resolveNonNegative(selfConfig?.roundCorner, theme.style.roundCorner)

    /** 默認按鍵邊框寬度  */
    val keyBorder: Int =
        resolveNonNegative(selfConfig?.keyBorder, theme.style.keyBorder)

    /** 鍵盤的Shift鍵  */
    var mShiftKey: Key? = null
    var mCtrlKey: Key? = null
    var mAltKey: Key? = null
    var mMetaKey: Key? = null
    var mSymKey: Key? = null

    /** Shift swipe-up Caps Lock: persists until Shift is tapped or the keyboard is reset. */
    var isCapsLock: Boolean = false
        private set

    /**
     * Total height of the keyboard, including the padding and keys
     *
     * @return the total height of the keyboard
     */
    var height = 0
        private set

    /**
     * Total width of the keyboard, including left side gaps and keys, but not any gaps on the right
     * side.
     */
    var minWidth = 0
        private set

    /** List of keys in this keyboard  */
    private val mKeys = mutableListOf<Key>()
    val appearanceStateKeys = mutableListOf<Key>()

    /**
     * Keys of the optional left side column ([TextKeyboard.SideColumn]); they are
     * laid out as a fixed strip and never take part in the main row-wrapping pass.
     */
    var sideColumnHeightPx: Int = 0
        private set

    val sideColumnKeys = mutableListOf<Key>()

    /** Pixel width of the side column strip; 0 when the keyboard has none. */
    var sideColumnWidthPx = 0
        private set

    /** Visible side column items after clamping; 0 when the keyboard has none. */
    var sideColumnVisible = 0
        private set

    var modifier = 0
        private set

    var firstPressedKeyIndex: Int = -1

    /** Keyboard default ascii mode  */
    val asciiMode = selfConfig?.asciiMode == 1
    val resetAsciiMode = selfConfig?.resetAsciiMode ?: true
    var lastAsciiMode: Boolean = asciiMode

    val landscapeKeyboard: String? = selfConfig?.landscapeKeyboard
    private val preferredSplitPercent by AppPrefs.defaultInstance().keyboard.splitSpacePercent
    private val landscapePercent =
        resolvePositive(selfConfig?.landscapeSplitPercent, preferredSplitPercent)

    // Variables for pre-computing nearest keys.
    private val labelTransform = selfConfig?.labelTransform ?: TextKeyboard.LabelTransform.NONE
    private var mCellWidth = 0
    private var mCellHeight = 0
    private var gridNeighbors: Array<IntArray?>? = null

    private val proximityThreshold: Int =
        (keyWidth * SEARCH_DISTANCE).pow(2).toInt() // Square it for comparison
    val isLock = selfConfig?.lock ?: false // 切換程序時記憶鍵盤
    val asciiKeyboard: String? = selfConfig?.asciiKeyboard // 英文鍵盤

    val keyboardHeight: Int =
        resolvePositive(
            selfConfig?.let {
                pickLandscape(it.keyboardHeight, it.keyboardHeightLand, context.isLandscapeMode())
            },
            pickLandscape(
                theme.style.keyboardHeight,
                theme.style.keyboardHeightLand,
                context.isLandscapeMode(),
            ),
        ) { context.dp(it) }

    private val expandKeypressArea: Boolean by AppPrefs.defaultInstance().keyboard.expandKeypressArea

    init {

        if (selfConfig != null) {

            val keys = selfConfig.keys
            val keyboardKeyWidth = selfConfig.width

            val maxColumns = if (selfConfig.columns == -1) Int.MAX_VALUE else selfConfig.columns

            val rowStarts = NiumaSideColumnPolicy.rowStarts(selfConfig.rowLengths, keys.size)
            val explicitRows = rowStarts.isNotEmpty()
            val isSplit = !explicitRows && context.isLandscapeMode() && landscapePercent > 0
            val splitRatio = if (isSplit) landscapePercent / 100f else 0f

            val oneWeightWidthPx =
                allowedWidth.toFloat() / (MAX_TOTAL_WEIGHT * (1 + splitRatio))

            // The side column is a fixed left strip; its keys never join row wrapping.
            val sideColumnConfig = selfConfig.sideColumn?.takeIf { it.keys.isNotEmpty() }
            if (sideColumnConfig != null) {
                sideColumnWidthPx = (sideColumnConfig.width * allowedWidth / MAX_TOTAL_WEIGHT).toInt()
            }

            val fullWidthBottom = explicitRows && rowStarts.size > 1 && sideColumnConfig?.aboveBottomRow == true
            fun rowLeft(row: Int) = NiumaSideColumnPolicy.rowLeft(
                row, rowStarts.size, sideColumnWidthPx, fullWidthBottom,
            )

            // total width weight for each row.
            val rowWidthTotalWeight = mutableListOf<Float>()

            // raw height of each row before scaling
            val rowRawHeight = mutableListOf<Int>()

            var x = 0
            var column = 0
            var rowHeight = keyHeight
            var totalKeyWidth = 0f

            // determine row count, row heights, total row weights; does not create Key objects
            for ((index, key) in keys.withIndex()) {

                // determine the width weight of this key
                val keyWidthWeight =
                    if (key.width == 0f && key.click.orAbsent != null) keyboardKeyWidth else key.width

                val widthPx = (keyWidthWeight * allowedWidth / MAX_TOTAL_WEIGHT).toInt()

                // wrap to next row if column or width limit is reached
                if (if (explicitRows) index > 0 && index in rowStarts else column >= maxColumns || x + widthPx > allowedWidth) {
                    rowWidthTotalWeight.add(totalKeyWidth)
                    rowRawHeight.add(rowHeight)
                    x = 0
                    column = 0
                    totalKeyWidth = 0f
                }

                // first key of a row defines the row height
                if (column == 0) {
                    rowHeight = if (key.height > 0) key.height.toInt() else keyHeight
                }

                totalKeyWidth += keyWidthWeight

                // only clickable keys count toward column count
                if (key.click.orAbsent != null) {
                    column++
                }

                x += widthPx
            }

            rowWidthTotalWeight.add(totalKeyWidth)
            rowRawHeight.add(rowHeight)

            val rows = rowRawHeight.size
            val rawHeightSum = rowRawHeight.sum()

            // scaled row heights after fitting into keyboardHeight
            val rowHeightScaled = MutableList(rows) { 0 }

            var remainHeight = keyboardHeight
            val scale = keyboardHeight.toFloat() / rawHeightSum

            // scale row heights to keyboardHeight; last row absorbs rounding errors
            for (i in 0 until rows - 1) {
                val h = (rowRawHeight[i] * scale).toInt()
                rowHeightScaled[i] = h
                remainHeight -= h
            }

            rowHeightScaled[rows - 1] = remainHeight
            val alignFooter = fullWidthBottom && selfConfig.alignBottomRowToColumns &&
                selfConfig.rowLengths.last() - 2 == selfConfig.rowLengths[selfConfig.rowLengths.lastIndex - 1]
            // Opt-in only: a full-width bottom row can share its rightmost key with the row above.
            val bottomSpan = if (fullWidthBottom && selfConfig.lastKeySpansPreviousRow) {
                val lastKey = keys.last()
                val lastWidth = lastKey.width.takeUnless { it == 0f } ?: keyboardKeyWidth
                val total = rowWidthTotalWeight.last()
                if (lastKey.click.orAbsent != null) NiumaSideColumnPolicy.bottomSpan(
                    rowHeightScaled, allowedWidth, sideColumnWidthPx, total - lastWidth, total,
                    symmetric = alignFooter,
                ) else null
            } else null

            // Compute common pixel edges once; independently rounded row weights can drift by a pixel.
            val alignedEdges = bottomSpan?.let { span ->
                val starts = rowStarts.toList() + keys.size
                IntArray(keys.size) { -1 }.also { edges ->
                    for (r in 0..span.firstRow) {
                        val hasUtility = r < span.firstRow && (r + 1) in selfConfig.rightColumnRows
                        if (!hasUtility && r != span.firstRow) continue
                        val start = starts[r]
                        val end = starts[r + 1]
                        if (hasUtility && keys[end - 1].click.orAbsent == null) continue
                        val weights = keys.subList(start, end).map {
                            if (it.width == 0f && it.click.orAbsent != null) keyboardKeyWidth else it.width
                        }
                        val rowEdges = NiumaSideColumnPolicy.alignedRowEdges(weights, rowLeft(r), span.left, allowedWidth, hasUtility)
                        rowEdges.forEachIndexed { i, edge -> edges[start + i] = edge }
                        if (alignFooter && r == span.firstRow && rowEdges.isNotEmpty()) {
                            NiumaSideColumnPolicy.footerEdges(sideColumnWidthPx, rowEdges, allowedWidth)
                                .forEachIndexed { i, edge -> edges[end + i] = edge }
                        }
                    }
                }
            }

            var xPos = 0
            var yPos = 0

            var row = 0
            column = 0

            var rowWeightAccumulo = 0f
            var currentRowHeight = rowHeightScaled[0]

            // indicates whether the split gap has been inserted in the current row
            var splitInserted = false

            minWidth = 0

            val spacers = mutableListOf<Triple<Int, Int, Int>>()

            // create Key objects, assign position, size, offsets
            for ((index, textKey) in keys.withIndex()) {

                val keyWidthWeight =
                    if (textKey.width == 0f && textKey.click.orAbsent != null) keyboardKeyWidth else textKey.width

                var widthPx = (keyWidthWeight * oneWeightWidthPx).toInt()

                // wrap to next row if limits are exceeded
                if (if (explicitRows) index > 0 && index in rowStarts else column >= maxColumns || xPos + widthPx > allowedWidth) {
                    xPos = 0
                    yPos += currentRowHeight
                    row++
                    column = 0
                    rowWeightAccumulo = 0f
                    splitInserted = false
                    currentRowHeight = rowHeightScaled[row]
                }

                rowWeightAccumulo += keyWidthWeight

                val totalWeight = rowWidthTotalWeight[row]
                val left = rowLeft(row)
                if (explicitRows) {
                    val alignedEdge = alignedEdges?.get(index)?.takeIf { it >= 0 }
                    widthPx = if (alignedEdge != null) alignedEdge - left - xPos else
                        NiumaSideColumnPolicy.keyEdge(allowedWidth - left, rowWeightAccumulo, totalWeight) - xPos
                }

                // if split keyboard layout is enabled, insert split gap at row middle when cumulative width > 50%
                if (isSplit && !splitInserted && rowWeightAccumulo > totalWeight * 0.5f) {
                    splitInserted = true
                    val gap = (totalWeight * splitRatio * oneWeightWidthPx).toInt()

                    // large keys absorb the gap; small keys shift right
                    if (keyWidthWeight > 20f) {
                        widthPx += gap
                    } else {
                        if (expandKeypressArea) spacers.add(Triple(xPos, gap, row))
                        xPos += gap
                    }
                }

                if (textKey.click.orAbsent == null) {
                    if (expandKeypressArea) spacers.add(Triple(xPos, widthPx, row))
                    xPos += widthPx
                    continue
                }

                val key = Key(this, theme, textKey)

                key.keyTextOffsetX = resolveOffset(textKey.keyTextOffsetX, selfConfig.keyTextOffsetX, theme.style.keyTextOffsetX)
                key.keyTextOffsetY = resolveOffset(textKey.keyTextOffsetY, selfConfig.keyTextOffsetY, theme.style.keyTextOffsetY)
                key.keySymbolOffsetX = resolveOffset(textKey.keySymbolOffsetX, selfConfig.keySymbolOffsetX, theme.style.keySymbolOffsetX)
                key.keySymbolOffsetY = resolveOffset(textKey.keySymbolOffsetY, selfConfig.keySymbolOffsetY, theme.style.keySymbolOffsetY)
                key.keyHintOffsetX = resolveOffset(textKey.keyHintOffsetX, selfConfig.keyHintOffsetX, theme.style.keyHintOffsetX)
                key.keyHintOffsetY = resolveOffset(textKey.keyHintOffsetY, selfConfig.keyHintOffsetY, theme.style.keyHintOffsetY)
                key.keyPressOffsetX = resolveOffset(textKey.keyPressOffsetX, selfConfig.keyPressOffsetX, theme.style.keyPressOffsetX)
                key.keyPressOffsetY = resolveOffset(textKey.keyPressOffsetY, selfConfig.keyPressOffsetY, theme.style.keyPressOffsetY)

                val span = bottomSpan?.takeIf { index == keys.lastIndex }
                key.x = span?.left ?: (xPos + left)
                key.y = span?.top ?: yPos

                // correct minor rounding errors on the right edge
                val rightGap = abs(allowedWidth - xPos - widthPx)
                key.width = when {
                    span != null -> allowedWidth - span.left
                    !explicitRows && rightGap <= allowedWidth / 100 -> allowedWidth - xPos
                    else -> widthPx
                }

                key.height = span?.height ?: currentRowHeight
                key.row = row
                key.column = column

                column++
                xPos = key.x + key.width - left

                mKeys.add(key)

                minWidth = maxOf(minWidth, xPos + left)
            }

            // Expand keypress area to edge by distributing spacer widths to neighbors
            if (expandKeypressArea && spacers.isNotEmpty()) {
                for ((spacerX, spacerWidth, spacerRow) in spacers) {
                    // Spacer x is recorded unshifted, while main keys carry the side column offset.
                    val shiftedSpacerX = spacerX + rowLeft(spacerRow)
                    val (leftKeys, rightKeys) = mKeys.filter { it.row == spacerRow }.partition { it.x + it.width <= shiftedSpacerX }
                    val leftKey = leftKeys.maxByOrNull { it.x }
                    val rightKey = rightKeys.minByOrNull { it.x }
                    when {
                        leftKey != null && rightKey != null -> {
                            leftKey.extraWidthRight += spacerWidth / 2
                            rightKey.extraWidthLeft += spacerWidth - spacerWidth / 2
                        }

                        leftKey != null -> leftKey.extraWidthRight += spacerWidth

                        rightKey != null -> rightKey.extraWidthLeft += spacerWidth
                    }
                }
            }

            mKeys.lastOrNull()?.edgeFlags = mKeys.lastOrNull()?.edgeFlags?.or(EDGE_RIGHT) ?: 0

            height = yPos + currentRowHeight

            mKeys.forEachIndexed { index, key ->
                key.index = index
                if (key.column == 0) key.edgeFlags = key.edgeFlags or EDGE_LEFT
                if (key.row == 0) key.edgeFlags = key.edgeFlags or EDGE_TOP
                if (key.row == row) key.edgeFlags = key.edgeFlags or EDGE_BOTTOM
            }

            // Side column keys stack vertically in the left strip, outside the rows above.
            if (sideColumnConfig != null) {
                sideColumnVisible = NiumaSideColumnPolicy.visibleCount(sideColumnConfig.visible, sideColumnConfig.keys.size)
                sideColumnHeightPx = if (fullWidthBottom) yPos else height
                val itemHeight = NiumaSideColumnPolicy.itemHeight(sideColumnHeightPx, sideColumnVisible)
                var sideY = 0
                for (textKey in sideColumnConfig.keys) {
                    val key = Key(this, theme, textKey)
                    key.x = 0
                    key.y = sideY
                    key.width = sideColumnWidthPx
                    key.height = itemHeight
                    key.row = sideColumnKeys.size
                    key.column = 0
                    sideColumnKeys.add(key)
                    sideY += itemHeight
                }
            }
        }
    }

    fun setModifierKey(
        c: Int,
        key: Key?,
    ) {
        when (c) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                mShiftKey = key
            }

            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> {
                mCtrlKey = key
            }

            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> {
                mMetaKey = key
            }

            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> {
                mAltKey = key
            }

            KeyEvent.KEYCODE_SYM -> {
                mSymKey = key
            }
        }
    }

    val keys: List<Key>
        get() = mKeys

    private fun setModifier(
        mask: Int,
        value: Boolean,
    ): Boolean {
        if (modifier.hasFlag(mask) == value) return false
        modifier = if (value) modifier or mask else modifier and mask.inv()
        return true
    }

    val isShifted: Boolean
        get() = modifier.hasFlag(KeyEvent.META_SHIFT_ON) || mShiftKey?.isOn == true || isCapsLock

    /** True when the one-shot Shift key itself is latched on (not the Caps Lock flag). */
    private val isShiftOneShotOn: Boolean
        get() = mShiftKey?.isOn == true

    /**
     * Toggles Caps Lock from the Shift key's swipe-up gesture. Caps is stored as the SHIFT bit so the
     * letter path (uppercase labels, Niuma gestures, Rime SHIFT meta) matches one-shot Shift; non-letter
     * keys drop that bit through [modifierFor], so caps never turns `,` into `<`.
     */
    fun toggleCapsLock(): Boolean {
        isCapsLock = !isCapsLock
        setModifier(KeyEvent.META_SHIFT_ON, isCapsLock || isShiftOneShotOn)
        return true
    }

    /** Clears Caps Lock, e.g. when a plain Shift tap is pressed while locked. */
    fun clearCapsLock(): Boolean {
        if (!isCapsLock) return false
        isCapsLock = false
        return setModifier(KeyEvent.META_SHIFT_ON, isShiftOneShotOn)
    }

    /**
     * Modifier mask for dispatching [keyCode]. When only Caps Lock (not one-shot Shift) is active,
     * SHIFT is kept for letters A..Z and removed for every other key, so caps changes letters only.
     */
    fun modifierFor(keyCode: Int): Int {
        if (!isCapsLock || isShiftOneShotOn || keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) return modifier
        return modifier and KeyEvent.META_SHIFT_ON.inv()
    }

    val isOnlyShiftOn: Boolean
        get() =
            isShifted && (!isCapsLock || isShiftOneShotOn) &&
                !modifier.hasFlag(KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON or KeyEvent.META_SYM_ON or KeyEvent.META_META_ON)

    /**
     * 设置Shift键状态（用于自动大写）
     *
     * @param on 是否锁定Shift键
     * @param shifted 是否按下Shift键
     * @return Shift键状态是否改变
     */
    fun setShifted(
        on: Boolean,
        shifted: Boolean,
    ): Boolean {
        mShiftKey?.setOn(on)
        return setModifier(KeyEvent.META_SHIFT_ON, shifted || isCapsLock)
    }

    /**
     * 设置修饰键的状态
     *
     * @param on 是否锁定修饰键
     * @param keycode 修饰键的 KeyEvent 掩码
     * @return 修饰键状态是否改变
     */
    fun clickModifierKey(
        on: Boolean,
        keycode: Int,
    ): Boolean {
        val keyDown = !modifier.hasFlag(keycode)
        val modifierKey =
            when (keycode) {
                KeyEvent.META_SHIFT_ON -> mShiftKey
                KeyEvent.META_ALT_ON -> mAltKey
                KeyEvent.META_CTRL_ON -> mCtrlKey
                KeyEvent.META_META_ON -> mMetaKey
                KeyEvent.KEYCODE_SYM -> mSymKey
                else -> null
            }
        val keepOn = modifierKey?.setOn(on) ?: on
        return if (on) setModifier(keycode, keepOn) else setModifier(keycode, keyDown)
    }

    fun resetShift() {
        mShiftKey?.setOn(false)
        setModifier(KeyEvent.META_SHIFT_ON, isCapsLock)
    }

    fun refreshModifier(): Boolean {
        // 这里改为了一次性重置全部修饰键状态并返回TRUE刷新UI，可能有bug
        var result = false
        if (mShiftKey != null && !mShiftKey!!.isOn && !isCapsLock) result = result || setModifier(KeyEvent.META_SHIFT_ON, false)
        if (mAltKey != null && !mAltKey!!.isOn) result = result || setModifier(KeyEvent.META_ALT_ON, false)
        if (mCtrlKey != null && !mCtrlKey!!.isOn) result = result || setModifier(KeyEvent.META_CTRL_ON, false)
        if (mMetaKey != null && !mMetaKey!!.isOn) result = result || setModifier(KeyEvent.META_META_ON, false)
        if (mSymKey != null && !mSymKey!!.isOn) result = result || setModifier(KeyEvent.KEYCODE_SYM, false)
        return result
    }

    private fun computeNearestNeighbors() {
        // Round-up so we don't have any pixels outside the grid
        mCellWidth = (minWidth + GRID_WIDTH - 1) / GRID_WIDTH
        mCellHeight = (height + GRID_HEIGHT - 1) / GRID_HEIGHT
        gridNeighbors = arrayOfNulls(GRID_SIZE)
        val indices = IntArray(mKeys.size)
        val gridWidth = GRID_WIDTH * mCellWidth
        val gridHeight = GRID_HEIGHT * mCellHeight
        var x = 0
        while (x < gridWidth) {
            var y = 0
            while (y < gridHeight) {
                var count = 0
                for (i in mKeys.indices) {
                    val key = mKeys[i]
                    if (key.squaredDistanceFrom(x, y) < proximityThreshold ||
                        key.squaredDistanceFrom(x + mCellWidth - 1, y) < proximityThreshold ||
                        (
                            key.squaredDistanceFrom(x + mCellWidth - 1, y + mCellHeight - 1)
                                < proximityThreshold
                            ) ||
                        key.squaredDistanceFrom(x, y + mCellHeight - 1) < proximityThreshold ||
                        key.isInside(x, y) ||
                        key.isInside(x + mCellWidth - 1, y) ||
                        key.isInside(x + mCellWidth - 1, y + mCellHeight - 1) ||
                        key.isInside(x, y + mCellHeight - 1)
                    ) {
                        indices[count++] = i
                    }
                }
                val cell = IntArray(count)
                System.arraycopy(indices, 0, cell, 0, count)
                gridNeighbors?.set(y / mCellHeight * GRID_WIDTH + x / mCellWidth, cell)
                y += mCellHeight
            }
            x += mCellWidth
        }
    }

    /**
     * Returns the indices of the keys that are closest to the given point.
     *
     * @param x the x-coordinate of the point
     * @param y the y-coordinate of the point
     * @return the array of integer indices for the nearest keys to the given point. If the given
     * point is out of range, then an array of size zero is returned.
     */
    fun getNearestKeys(
        x: Int,
        y: Int,
    ): IntArray? {
        if (gridNeighbors == null) computeNearestNeighbors()
        if (x in 0 until minWidth && y in 0 until height) {
            val index = y / mCellHeight * GRID_WIDTH + x / mCellWidth
            if (index < GRID_SIZE) {
                return gridNeighbors!![index]
            }
        }
        return IntArray(0)
    }

    val isLabelUppercase: Boolean
        get() = labelTransform == TextKeyboard.LabelTransform.UPPERCASE

    companion object {
        const val EDGE_LEFT = 0x01
        const val EDGE_RIGHT = 0x02
        const val EDGE_TOP = 0x04
        const val EDGE_BOTTOM = 0x08
        private const val GRID_WIDTH = 10
        private const val GRID_HEIGHT = 5
        private const val GRID_SIZE = GRID_WIDTH * GRID_HEIGHT
        private const val MAX_TOTAL_WEIGHT = 100

        /** Number of key widths from current touch point to search for nearest keys.  */
        const val SEARCH_DISTANCE = 1.4f
    }
}
