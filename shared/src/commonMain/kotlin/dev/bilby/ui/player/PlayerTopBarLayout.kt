package dev.bilby.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

// 二改新增：全屏顶栏按实测宽度排布与溢出收纳，替代固定 Row 压缩尾部 maxWidth 造成的图标重叠。

data class PlayerTopBarOverflowAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

internal class PlayerTopBarSlot(
    val weight: Float = 0f,
    val overflow: PlayerTopBarOverflowAction? = null,
    val content: @Composable () -> Unit,
)

internal data class MeasuredTopBarEntry(
    val slotIndex: Int,
    val width: Int,
    val overflowable: Boolean,
)

internal data class PlayerTopBarOverflowPlan(
    val keptNonWeightIndices: Set<Int>,
    val overflowIndices: List<Int>,
)

internal fun planPlayerTopBarOverflow(
    maxWidth: Int,
    items: List<MeasuredTopBarEntry>,
    overflowButtonWidth: Int,
): PlayerTopBarOverflowPlan {
    val safeMax = maxWidth.coerceAtLeast(0)
    val totalWidth = items.sumOf { it.width }
    if (totalWidth <= safeMax) {
        return PlayerTopBarOverflowPlan(
            keptNonWeightIndices = items.mapTo(linkedSetOf()) { it.slotIndex },
            overflowIndices = emptyList(),
        )
    }

    val unmovableWidth = items.filterNot { it.overflowable }.sumOf { it.width }
    val budget = (safeMax - overflowButtonWidth - unmovableWidth).coerceAtLeast(0)
    val kept = linkedSetOf<Int>()
    val overflowed = ArrayList<Int>()
    var used = 0
    var overflowing = false
    for (entry in items) {
        if (!entry.overflowable) {
            kept += entry.slotIndex
            continue
        }
        if (!overflowing && used + entry.width <= budget) {
            used += entry.width
            kept += entry.slotIndex
        } else {
            overflowing = true
            overflowed += entry.slotIndex
        }
    }
    return PlayerTopBarOverflowPlan(keptNonWeightIndices = kept, overflowIndices = overflowed)
}

@Composable
internal fun PlayerTopBarLayout(
    slots: List<PlayerTopBarSlot>,
    overflowButton: @Composable (overflowIndices: List<Int>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var overflowIndices by remember { mutableStateOf(emptyList<Int>()) }
    val overflowSlotId = slots.size

    SubcomposeLayout(modifier = modifier) { constraints ->
        val childConstraints = Constraints(
            minWidth = 0,
            minHeight = 0,
            maxWidth = constraints.maxWidth.coerceAtLeast(0),
            maxHeight = constraints.maxHeight,
        )
        val slotMeasurables = slots.indices.map { idx -> subcompose(idx) { slots[idx].content() } }
        val overflowMeasurable = subcompose(overflowSlotId) { overflowButton(overflowIndices) }.firstOrNull()

        val nonWeightEntries = ArrayList<MeasuredTopBarEntry>()
        val nonWeightPlaceables = HashMap<Int, Placeable>()
        for (i in slots.indices) {
            if (slots[i].weight <= 0f) {
                val p = slotMeasurables[i].firstOrNull()?.measure(childConstraints) ?: continue
                nonWeightPlaceables[i] = p
                nonWeightEntries += MeasuredTopBarEntry(i, p.width, overflowable = slots[i].overflow != null)
            }
        }
        val overflowPlaceable = overflowMeasurable?.measure(childConstraints)
        val plan = planPlayerTopBarOverflow(
            maxWidth = constraints.maxWidth,
            items = nonWeightEntries,
            overflowButtonWidth = overflowPlaceable?.width ?: 0,
        )
        val newOverflowIndices = plan.overflowIndices
        if (newOverflowIndices != overflowIndices) {
            overflowIndices = newOverflowIndices
        }

        val keptNonWeightW = nonWeightPlaceables.filterKeys { it in plan.keptNonWeightIndices }.values.sumOf { it.width }
        val reservedOverflowW = if (newOverflowIndices.isNotEmpty()) overflowPlaceable?.width ?: 0 else 0
        val weightSpace = (constraints.maxWidth - keptNonWeightW - reservedOverflowW).coerceAtLeast(0)
        val weightIndices = slots.indices.filter { slots[it].weight > 0f }
        val totalWeight = weightIndices.sumOf { slots[it].weight.toDouble() }.toFloat()
        val weightWidths = HashMap<Int, Int>()
        if (totalWeight > 0f) {
            var assigned = 0
            for ((pos, idx) in weightIndices.withIndex()) {
                val w = if (pos == weightIndices.lastIndex) {
                    (weightSpace - assigned).coerceAtLeast(0)
                } else {
                    (weightSpace * slots[idx].weight / totalWeight).roundToInt()
                }
                weightWidths[idx] = w
                assigned += w
            }
        }

        val orderedPlaceables = arrayOfNulls<Placeable>(slots.size + 1)
        for (i in slots.indices) {
            if (slots[i].weight > 0f) {
                val w = weightWidths[i] ?: 0
                orderedPlaceables[i] = slotMeasurables[i].firstOrNull()?.measure(
                    childConstraints.copy(minWidth = w, maxWidth = w),
                )
            } else if (i in plan.keptNonWeightIndices) {
                orderedPlaceables[i] = nonWeightPlaceables[i]
            }
        }
        if (reservedOverflowW > 0) {
            orderedPlaceables[overflowSlotId] = overflowPlaceable
        }

        val placed = orderedPlaceables.filterNotNull()
        val height = placed.maxOfOrNull { it.height } ?: 0
        layout(width = constraints.maxWidth.coerceAtLeast(0), height = height) {
            var x = 0
            for (p in placed) {
                p.place(x = x, y = (height - p.height) / 2)
                x += p.width
            }
        }
    }
}
