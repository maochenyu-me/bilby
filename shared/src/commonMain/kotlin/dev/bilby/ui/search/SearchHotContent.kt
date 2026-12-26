// 二改新增：Android 可选热搜预览区块与完整榜单面板（参考 BiliPai 形态，适配 Bilby 样式与 PaneSheet）
package dev.bilby.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bilby.data.SearchHotItem
import dev.bilby.resources.*
import dev.bilby.stringResource
import dev.bilby.ui.components.BiliAsyncImage
import dev.bilby.ui.components.BilbyTooltip
import dev.bilby.ui.components.EmptyState
import dev.bilby.ui.components.FullScreenError
import dev.bilby.ui.components.FullScreenLoading
import dev.bilby.ui.components.LoadingSpinner
import dev.bilby.ui.components.PaneSheet
import dev.bilby.ui.components.RefreshBox
import dev.bilby.ui.theme.Dimens
import dev.bilby.ui.theme.Spacing

@Immutable
data class SearchHotUiState(
    val items: List<SearchHotItem> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
)

/**
 * 着陆页「大家都在搜」预览。标题栏常驻「完整榜单」、刷新与会话内折叠眼睛；
 * 眼睛只折叠本次页面展示，不改设置总开关，方便随时在原处展开。
 */
@Composable
fun SearchHotPreviewSection(
    state: SearchHotUiState,
    columns: Int,
    onKeywordClick: (String) -> Unit,
    onOpenFullList: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 0.dp,
) {
    var collapsed by remember { mutableStateOf(false) }
    val refreshLabel = stringResource(Res.string.action_refresh)
    val hideLabel = stringResource(Res.string.search_hot_hide)
    val showLabel = stringResource(Res.string.search_hot_show)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.TrendingUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(Dimens.IconInline),
            )
            Spacer(Modifier.width(Spacing.Hair))
            Text(
                text = stringResource(Res.string.search_hot_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (!collapsed) {
                TextButton(
                    onClick = onOpenFullList,
                    contentPadding = PaddingValues(horizontal = Spacing.Hair),
                ) {
                    Text(stringResource(Res.string.search_hot_full_list), style = MaterialTheme.typography.labelLarge)
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            BilbyTooltip(text = refreshLabel) {
                IconButton(onClick = onRefresh, enabled = !state.loading) {
                    if (state.loading) {
                        LoadingSpinner()
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = refreshLabel,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            BilbyTooltip(text = if (collapsed) showLabel else hideLabel) {
                IconButton(onClick = { collapsed = !collapsed }) {
                    Icon(
                        imageVector = if (collapsed) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                        contentDescription = if (collapsed) showLabel else hideLabel,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        when {
            collapsed -> {
                Text(
                    text = stringResource(Res.string.search_hot_collapsed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { collapsed = false }
                        .padding(horizontal = horizontalPadding + Spacing.Hair, vertical = Spacing.Tight),
                )
            }
            state.items.isNotEmpty() -> {
                val previewItems = state.items.take(SearchHotPreviewCount)
                val safeColumns = columns.coerceAtLeast(1)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding),
                ) {
                    previewItems.chunked(safeColumns).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Cozy),
                        ) {
                            rowItems.forEach { item ->
                                SearchHotPreviewCell(
                                    item = item,
                                    onClick = { onKeywordClick(item.keyword) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(safeColumns - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    if (state.error) {
                        Text(
                            text = stringResource(Res.string.search_hot_load_failed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.Hair),
                        )
                    }
                }
            }
            state.loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Tight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding + Spacing.Hair, vertical = Spacing.Cozy),
                ) {
                    LoadingSpinner()
                    Text(
                        text = stringResource(Res.string.search_hot_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.error -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding + Spacing.Hair),
                ) {
                    Text(
                        text = stringResource(Res.string.search_hot_load_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRefresh) { Text(stringResource(Res.string.action_retry)) }
                }
            }
            else -> {
                Text(
                    text = stringResource(Res.string.search_hot_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding + Spacing.Hair, vertical = Spacing.Tight),
                )
            }
        }
    }
}

@Composable
private fun SearchHotPreviewCell(
    item: SearchHotItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = Spacing.Hair, vertical = Spacing.Hair),
    ) {
        Text(
            text = item.displayName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        HotTrailingBadge(item = item, iconWidth = 20.dp, iconHeight = 15.dp)
    }
}

/** 完整榜单：PaneSheet 承载，排名规则照 BiliPai（置顶红色 ↑ 不占名次，1~3 彩色斜体粗体），不搬位图横幅。 */
@Composable
fun SearchHotRankingSheet(
    state: SearchHotUiState,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onKeywordClick: (String) -> Unit,
) {
    val pinnedCount = remember(state.items) { state.items.takeWhile { it.isTop }.size }
    PaneSheet(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.search_hot_full_title),
        skipPartiallyExpanded = true,
        headerTrailing = {
            IconButton(onClick = onRefresh, enabled = !state.loading) {
                if (state.loading) {
                    LoadingSpinner()
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(Res.string.action_refresh),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    ) {
        RefreshBox(
            refreshing = state.loading && state.items.isNotEmpty(),
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
        ) {
            when {
                state.items.isEmpty() && state.loading -> FullScreenLoading()
                state.items.isEmpty() && state.error -> FullScreenError(
                    message = stringResource(Res.string.search_hot_load_failed),
                    onRetry = onRefresh,
                )
                state.items.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(message = stringResource(Res.string.search_hot_empty))
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Spacing.Loose),
                ) {
                    itemsIndexed(items = state.items, key = { _, item -> item.keyword }) { index, item ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { onKeywordClick(item.keyword) }
                                    .padding(horizontal = Spacing.Comfortable, vertical = Spacing.Cozy),
                            ) {
                                Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
                                    if (item.isTop) {
                                        Icon(
                                            imageVector = Icons.Outlined.ArrowUpward,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    } else {
                                        val rank = index + 1 - pinnedCount
                                        Text(
                                            text = rank.toString(),
                                            color = when (rank) {
                                                1 -> MaterialTheme.colorScheme.primary
                                                2 -> MaterialTheme.colorScheme.tertiary
                                                3 -> MaterialTheme.colorScheme.secondary
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                            },
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontStyle = FontStyle.Italic,
                                            ),
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(Spacing.Cozy))
                                Text(
                                    text = item.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                HotTrailingBadge(item = item, iconWidth = 24.dp, iconHeight = 18.dp)
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = Spacing.Comfortable + 40.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 行尾按优先级只显示一种标识：icon → 直播中标签 → 推荐理由（已清洗无中间点）。 */
@Composable
private fun HotTrailingBadge(
    item: SearchHotItem,
    iconWidth: Dp,
    iconHeight: Dp,
) {
    when {
        item.iconUrl.isNotBlank() -> {
            Spacer(Modifier.width(Spacing.Hair))
            BiliAsyncImage(
                url = item.iconUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(width = iconWidth, height = iconHeight),
            )
        }
        item.isLive -> {
            Spacer(Modifier.width(Spacing.Hair))
            Text(
                text = stringResource(Res.string.search_hot_live),
                color = MaterialTheme.colorScheme.onError,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.error, shape = MaterialTheme.shapes.extraSmall)
                    .padding(horizontal = Spacing.Hair, vertical = 2.dp),
            )
        }
        item.recommendReason.isNotBlank() -> {
            Spacer(Modifier.width(Spacing.Hair))
            Text(
                text = item.recommendReason,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
