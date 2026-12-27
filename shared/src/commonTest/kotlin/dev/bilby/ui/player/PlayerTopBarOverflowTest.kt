package dev.bilby.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerTopBarOverflowTest {

    @Test
    fun keepsEverythingInlineWhenTotalFitsWithinMaxWidth() {
        val plan = planPlayerTopBarOverflow(
            maxWidth = 360,
            items = listOf(
                MeasuredTopBarEntry(0, 48, overflowable = false),
                MeasuredTopBarEntry(2, 120, overflowable = false),
                MeasuredTopBarEntry(3, 48, overflowable = true),
                MeasuredTopBarEntry(4, 48, overflowable = true),
            ),
            overflowButtonWidth = 48,
        )
        assertEquals(setOf(0, 2, 3, 4), plan.keptNonWeightIndices)
        assertTrue(plan.overflowIndices.isEmpty())
    }

    @Test
    fun overflowsTailItemsInOrderAndReservesMenuWidth() {
        val plan = planPlayerTopBarOverflow(
            maxWidth = 260,
            // 不可收纳：Back(48)+SystemStatus(130)=178；可收纳 4 颗 48dp 按钮。
            // 可用收纳预算 = 260 - 48(菜单钮) - 178 = 34 → 4 颗全进菜单。
            items = listOf(
                MeasuredTopBarEntry(0, 48, overflowable = false),
                MeasuredTopBarEntry(1, 130, overflowable = false),
                MeasuredTopBarEntry(2, 48, overflowable = true),
                MeasuredTopBarEntry(3, 48, overflowable = true),
                MeasuredTopBarEntry(4, 48, overflowable = true),
                MeasuredTopBarEntry(5, 48, overflowable = true),
            ),
            overflowButtonWidth = 48,
        )
        assertEquals(setOf(0, 1), plan.keptNonWeightIndices)
        assertEquals(listOf(2, 3, 4, 5), plan.overflowIndices)
    }

    @Test
    fun partiallyFitsLeadingOverflowableItemsBeforeFirstOverflow() {
        val plan = planPlayerTopBarOverflow(
            maxWidth = 310,
            items = listOf(
                MeasuredTopBarEntry(0, 48, overflowable = false),
                MeasuredTopBarEntry(1, 130, overflowable = false),
                MeasuredTopBarEntry(2, 48, overflowable = true),
                MeasuredTopBarEntry(3, 48, overflowable = true),
                MeasuredTopBarEntry(4, 48, overflowable = true),
            ),
            overflowButtonWidth = 48,
        )
        // 预算 = 310 - 48 - 178 = 84，够放 1 颗（48），放第 2 颗后后续全部进菜单。
        assertEquals(setOf(0, 1, 2), plan.keptNonWeightIndices)
        assertEquals(listOf(3, 4), plan.overflowIndices)
    }

    @Test
    fun trailingPinnedSettingsStaysInlineWhileEarlierIconsOverflow() {
        val plan = planPlayerTopBarOverflow(
            maxWidth = 356,
            // Back(48) + SystemStatus(130) + Settings(48) 固定不收纳；可收纳 4 颗 48dp。
            items = listOf(
                MeasuredTopBarEntry(0, 48, overflowable = false),
                MeasuredTopBarEntry(1, 130, overflowable = false),
                MeasuredTopBarEntry(2, 48, overflowable = true),
                MeasuredTopBarEntry(3, 48, overflowable = true),
                MeasuredTopBarEntry(4, 48, overflowable = true),
                MeasuredTopBarEntry(5, 48, overflowable = true),
                MeasuredTopBarEntry(6, 48, overflowable = false),
            ),
            overflowButtonWidth = 48,
        )
        // 预算 = 356 - 48(菜单) - 226 = 82 → 前 1 颗保留，后 3 颗进菜单，Settings(6) 始终保留。
        assertEquals(setOf(0, 1, 2, 6), plan.keptNonWeightIndices)
        assertEquals(listOf(3, 4, 5), plan.overflowIndices)
    }

    @Test
    fun unmovableItemsNeverOverflowEvenWhenExceedingWidth() {
        val plan = planPlayerTopBarOverflow(
            maxWidth = 120,
            items = listOf(
                MeasuredTopBarEntry(0, 48, overflowable = false),
                MeasuredTopBarEntry(1, 130, overflowable = false),
                MeasuredTopBarEntry(2, 48, overflowable = true),
            ),
            overflowButtonWidth = 48,
        )
        assertEquals(setOf(0, 1), plan.keptNonWeightIndices)
        assertEquals(listOf(2), plan.overflowIndices)
    }
}
