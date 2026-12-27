package dev.bilby.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.bilby.player.SubtitleTrack
import dev.bilby.resources.*
import dev.bilby.stringResource

/**
 * 字幕轨下拉菜单:一条「关闭字幕」+ 可用轨清单。看视频的控制条(`BilbyPlayer.SubtitleButton`)
 * 和听视频封面右上角的按钮(`ListenScreen`)共用这一份——两处各写一份迟早会各自漂移
 * (菜单项顺序、选中态标记这类细节没有理由长成两样)。
 *
 * 只管菜单内容,不管触发它的按钮长什么样:两处的按钮外观差得远(控制条上是图标+可选文字,
 * 封面上是浮在图片上的圆按钮),硬凑成一个组件只会得到一个到处是 if 的壳。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SubtitleTrackMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    tracks: List<SubtitleTrack>,
    currentLan: String,
    onSelect: (String) -> Unit,
    // 二改新增：听视频的本地 LRC 入口；默认关闭，看视频页菜单行为不变。
    localLrcEnabled: Boolean = false,
    localLrcSelected: Boolean = false,
    localLrcVisible: Boolean = false,
    localLrcFileName: String = "",
    onPickLocalLrc: (() -> Unit)? = null,
    onRemoveLocalLrc: (() -> Unit)? = null,
    onShowLocalLrc: (() -> Unit)? = null,
) {
    val hasLocalLrc = localLrcEnabled && onPickLocalLrc != null
    val hasLocalRemove = localLrcEnabled && localLrcSelected && onRemoveLocalLrc != null
    val hasLocalModeToggle = localLrcEnabled && localLrcSelected && onShowLocalLrc != null
    val hasSubtitleSection = tracks.isNotEmpty()
    val totalCount = 1 + tracks.size + if (hasLocalLrc) {
        1 + (if (hasLocalModeToggle) 1 else 0) + (if (hasLocalRemove) 1 else 0)
    } else {
        0
    }
    DesktopMenuMotionTheme {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            shape = MenuDefaults.shape,
            containerColor = MenuDefaults.containerColor,
        ) {
            if (hasSubtitleSection) {
                val offSelected = !localLrcSelected && currentLan.isEmpty()
                DropdownMenuItem(
                    onClick = { onDismissRequest(); onSelect("") },
                    text = { Text(stringResource(Res.string.player_subtitle_off)) },
                    shape = menuItemShape(0, totalCount),
                    trailingContent = if (offSelected) menuSelectedMark else null,
                    modifier = Modifier.selectedSemantics(offSelected),
                )
                tracks.forEachIndexed { index, track ->
                    val trackSelected = !localLrcSelected && track.lan == currentLan
                    DropdownMenuItem(
                        onClick = { onDismissRequest(); onSelect(track.lan) },
                        text = { Text(track.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        shape = menuItemShape(index + 1, totalCount),
                        trailingContent = if (trackSelected) menuSelectedMark else null,
                        modifier = Modifier.selectedSemantics(trackSelected),
                    )
                }
            }
            if (hasLocalLrc) {
                if (hasSubtitleSection) {
                    HorizontalDivider()
                }
                val index = 1 + tracks.size
                DropdownMenuItem(
                    onClick = { onDismissRequest(); onPickLocalLrc!!() },
                    text = { Text(stringResource(Res.string.listen_lrc_choose)) },
                    shape = menuItemShape(index, totalCount),
                    trailingContent = if (localLrcSelected && localLrcFileName.isNotBlank()) {
                        {
                            Text(
                                text = localLrcFileName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        null
                    },
                    modifier = if (localLrcSelected) Modifier.selectedSemantics(true) else Modifier,
                )
                if (hasLocalModeToggle) {
                    val localItemIndex = index + 1
                    DropdownMenuItem(
                        onClick = { onDismissRequest(); onShowLocalLrc!!() },
                        text = {
                            Text(
                                stringResource(
                                    if (localLrcVisible) Res.string.listen_lrc_mode_cover else Res.string.listen_lrc_mode_lyrics,
                                ),
                            )
                        },
                        shape = menuItemShape(localItemIndex, totalCount),
                    )
                }
                if (hasLocalRemove) {
                    val removeIndex = index + (if (hasLocalModeToggle) 2 else 1)
                    DropdownMenuItem(
                        onClick = { onDismissRequest(); onRemoveLocalLrc!!() },
                        text = { Text(stringResource(Res.string.listen_lrc_remove)) },
                        shape = menuItemShape(removeIndex, totalCount),
                    )
                }
            }
        }
    }
}

/**
 * 下拉菜单里的选中标记。**勾而不是「·」**:小圆点既不像选中态,读屏还会把它当成一个标点节点
 * 念出来。勾 + 主色是两条通道,色觉障碍下也读得出哪一条在用。
 *
 * 图标本身 `contentDescription = null` —— 选中态由行上的 [selectedSemantics] 说,
 * 两处都说会让读屏在同一行里念两遍。
 *
 * **字幕、倍速、清晰度三种菜单共用这一份**(看视频控制条、听视频控制行都在内)。它们是同一种
 * 东西:一列选项里标出正在用的那个;各写一份的话勾的颜色、挂不挂语义迟早分家 —— 听视频的
 * 倍速菜单原先就是那个漏掉的:既没有勾,读屏也听不出哪一档在用。
 */
internal val menuSelectedMark: @Composable () -> Unit = {
    Icon(
        Icons.Filled.Check,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
    )
}

/** 选中态挂在整行上,不挂在那个勾上:读屏念的是「关闭字幕,已选中」,而不是孤零零一个图标。 */
internal fun Modifier.selectedSemantics(isSelected: Boolean) = semantics { selected = isSelected }
