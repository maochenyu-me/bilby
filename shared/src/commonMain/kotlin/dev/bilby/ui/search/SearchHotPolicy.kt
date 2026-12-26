// 二改新增：热搜着陆页纯布局策略，供 commonTest 直接覆盖
package dev.bilby.ui.search

import dev.bilby.ui.BilbyWindowSize

internal const val SearchHotPreviewCount = 10
internal const val SearchHotFullCount = 30

/** <600dp（Compact）2 列，其余 3 列。 */
internal fun searchHotPreviewColumns(windowSize: BilbyWindowSize): Int =
    if (windowSize == BilbyWindowSize.Compact) 2 else 3
