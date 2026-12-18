/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

/**
 * Pure geometry rules for the optional scrollable left side column
 * ([TextKeyboard.SideColumn]). Kept free of Android classes so the
 * clamping semantics can be pinned by JVM unit tests.
 */
object NiumaSideColumnPolicy {
    /** Invalid or absent explicit rows leave legacy wrapping in effect. */
    fun rowStarts(lengths: List<Int>, keyCount: Int): Set<Int> {
        if (lengths.any { it <= 0 } || lengths.sumOf { it.toLong() } != keyCount.toLong()) return emptySet()
        return lengths.runningFold(0, Int::plus).dropLast(1).toSet()
    }

    fun rowLeft(row: Int, rowCount: Int, stripWidth: Int, fullWidthBottom: Boolean): Int =
        if (fullWidthBottom && row == rowCount - 1) 0 else stripWidth

    /** Use cumulative edges, not rounded individual widths, so no pixels are lost. */
    fun keyEdge(rowWidth: Int, weightThroughKey: Float, totalWeight: Float): Int =
        if (totalWeight > 0f) (rowWidth * (weightThroughKey / totalWeight)).toInt() else 0

    /** Digit cells share an interval; an optional last utility cell starts at its right edge. */
    fun alignedRowEdges(
        weights: List<Float>, left: Int, utilityLeft: Int, width: Int, hasUtility: Boolean,
    ): List<Int> {
        val digits = if (hasUtility) weights.dropLast(1) else weights
        val total = digits.sum()
        if (total <= 0f || utilityLeft <= left || utilityLeft > width) return emptyList()
        val digitEdges = digits.runningFold(0f, Float::plus).drop(1).map {
            left + keyEdge(utilityLeft - left, it, total)
        }
        return if (hasUtility) digitEdges + width else digitEdges
    }

    /** Full-width footer: one cell under the strip, the digit columns, then the spanning key. */
    fun footerEdges(stripWidth: Int, digitEdges: List<Int>, width: Int): List<Int> =
        listOf(stripWidth) + digitEdges + width

    data class BottomSpan(val left: Int, val firstRow: Int, val top: Int, val height: Int)

    /** Share one exact pixel boundary between the two rightmost cells. */
    fun bottomSpan(
        rowHeights: List<Int>, width: Int, stripWidth: Int, before: Float, total: Float,
        symmetric: Boolean = false,
    ): BottomSpan? {
        if (rowHeights.size < 2 || before <= 0f || before >= total) return null
        val left = if (symmetric) width - stripWidth else keyEdge(width, before, total)
        if (left <= stripWidth || left >= width) return null
        val firstRow = rowHeights.lastIndex - 1
        return BottomSpan(left, firstRow, rowHeights.take(firstRow).sum(), rowHeights.takeLast(2).sum())
    }

    /**
     * Number of side column items shown at once: [visible] clamped into
     * 1..[itemCount]; 0 when there are no items at all.
     */
    fun visibleCount(visible: Int, itemCount: Int): Int =
        if (itemCount <= 0) 0 else visible.coerceIn(1, itemCount)

    /**
     * Height of one side column item: [totalHeightPx] divided evenly by
     * [visible], never below 1 px; 0 when nothing can be visible.
     */
    fun itemHeight(totalHeightPx: Int, visible: Int): Int =
        if (visible <= 0) 0 else (totalHeightPx / visible).coerceAtLeast(1)
}
