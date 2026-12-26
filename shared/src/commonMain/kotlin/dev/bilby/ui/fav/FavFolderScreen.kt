package dev.bilby.ui.fav

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.text.selection.SelectionContainer
import dev.bilby.ui.components.LocalPointerSource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Headphones as OutlinedHeadphones
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bilby.api.BiliResult
import dev.bilby.data.FavFolderDetail
import dev.bilby.data.FavOrder
import dev.bilby.data.FavRepository
import dev.bilby.data.FavVideo
import dev.bilby.formatDurationSeconds
import dev.bilby.resources.*
import dev.bilby.stringResource
import dev.bilby.ui.AdaptiveVideoGridContent
import dev.bilby.ui.components.ContextMenuBox
import dev.bilby.ui.components.PagedColumn
import dev.bilby.ui.components.PagedLayout
import dev.bilby.ui.components.RefreshBox
import dev.bilby.ui.components.SortMenu
import dev.bilby.ui.components.VideoCommonMenuItems
import dev.bilby.ui.components.VideoGridCard
import dev.bilby.ui.components.VideoRow
import dev.bilby.ui.components.VideoRowUi
import dev.bilby.ui.components.formatCount
import dev.bilby.ui.components.menuItemShape
import dev.bilby.ui.components.rememberCopyAction
import dev.bilby.ui.components.videoCommonMenuItemCount
import dev.bilby.ui.errorTextRes
import dev.bilby.ui.formatRelativeTime
import dev.bilby.ui.isAndroidUi
import dev.bilby.ui.theme.Spacing
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

@Immutable
data class FavFolderUiState(
    val items: List<FavVideo> = emptyList(),
    // false 而不是 true:loadMore 的并发守卫现在直接读这个字段(见 FavFolderViewModel),
    // 默认 true 会让 init{} 里的第一次调用把自己挡在门外。首屏 loading 由 loadMore 显式置位。
    val loading: Boolean = false,
    val appending: Boolean = false,
    val refreshing: Boolean = false,
    val hasMore: Boolean = true,
    /** 存资源 id,见 [dev.bilby.ui.errorTextRes]。 */
    val error: StringResource? = null,
    /** 收藏夹本身,来自内容接口的 `info`。第一页回来之前是 null。 */
    val info: FavFolderDetail? = null,
    val order: FavOrder = FavOrder.Mtime,
    /** 输入框里的字。**还没生效**,回车才会被抄进 [appliedKeyword],同空间页的投稿搜索。 */
    val keyword: String = "",
    val appliedKeyword: String = "",
    val cleaning: Boolean = false,
    /** 正在从收藏夹移除选中条目;在途期间刷新/翻页/排序/搜索/清失效都先不进,见 [FavFolderViewModel.remove]。 */
    val removing: Boolean = false,
    /** 这个收藏夹刚被删掉。页面据此退回上一页,见 `BilbyApp` 的 FavFolderRoute。 */
    val deleted: Boolean = false,
    val notice: FavNotice? = null,
)

/**
 * 没有可执行动作的一句提示。每次换一个新 id,`LaunchedEffect` 靠它重新弹 snackbar。
 *
 * @param reason 失败原因的资源 id(见 [dev.bilby.ui.errorTextRes]),成功类的提示为 null。
 * @param count 移除成功时移掉的条数,其余提示不用。
 */
@Immutable
data class FavNotice(
    val id: Long,
    val kind: FavNoticeKind,
    val reason: StringResource? = null,
    val count: Int = 0,
)

enum class FavNoticeKind { CleanDone, CleanFailed, RemoveDone, RemoveFailed }

class FavFolderViewModel(
    private val mediaId: Long,
    private val repository: FavRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(FavFolderUiState())
    val state: StateFlow<FavFolderUiState> = _state.asStateFlow()

    /**
     * 编辑与删除,同列表页那一份。编辑保存之后只重取 folder/info:改的是这个收藏夹的名字与
     * 简介,列表内容没有变。
     */
    val manager = FavFolderManager(
        repository = repository,
        scope = viewModelScope,
        // 新建时 mediaId 为 null：新建的是别的收藏夹，这个页面的标题与内容都没有变，不必重取 info。
        onSaved = { mediaId -> if (mediaId != null) refreshInfo() },
        onDeleted = { _state.update { it.copy(deleted = true) } },
    )

    private var page = 0

    /** 失效稿件的 bvid 是空的,不能拿它当 key;而 aid 一定有,收藏夹接口就是按 aid 组织的。 */
    private val seenAids = mutableSetOf<Long>()

    /**
     * reload 与 append 共用同一对游标(page、seenAids),不能并发改(性能计划 7.2):reload
     * 重置游标,这时一条还在飞的旧 append 落地必须当作过期丢弃;刷新成功后用第一页替换
     * 旧列表,而不是把两轮内容拼在一起。
     */
    private var generation = 0
    private var job: Job? = null

    init {
        loadMore()
    }

    fun loadMore(replace: Boolean = false) {
        val current = _state.value
        if (current.loading || current.appending || !current.hasMore || current.removing) return
        val next = if (replace) 1 else page + 1
        val gen = generation
        _state.update {
            it.copy(
                loading = replace || next == 1,
                appending = !replace && next > 1,
            )
        }
        job = viewModelScope.launch {
            try {
                val result = repository.folderContents(mediaId, next, current.order, current.appliedKeyword)
                if (gen != generation) return@launch
                when (result) {
                    is BiliResult.Ok -> {
                        page = next
                        val fresh = result.value.items.filter { seenAids.add(it.aid) }
                        _state.update {
                            it.copy(
                                // 第一页一定是替换:刷新失败后从底部那行重试走的是 loadMore(),
                                // 此时游标已归零、旧列表还在,拼上去就是同一批 aid 出现两次,
                                // LazyColumn 按 key 直接崩。
                                items = if (replace || next == 1) fresh else it.items + fresh,
                                hasMore = result.value.hasMore,
                                info = result.value.info ?: it.info,
                                error = null,
                            )
                        }
                    }

                    else -> {
                        val reason = result.errorTextRes("取收藏夹内容(media_id=$mediaId, pn=$next)")
                        _state.update { it.copy(error = reason) }
                    }
                }
            } finally {
                if (gen == generation) _state.update { it.copy(loading = false, appending = false, refreshing = false) }
            }
        }
    }

    fun retry() {
        if (_state.value.items.isNotEmpty()) loadMore(replace = page == 0) else reload(refreshing = false)
    }

    /**
     * 下拉刷新。和 [retry] 是同一件事(整份重来),差别只在指示器:refreshing 得单独记。
     * 刷新期间保留旧列表,避免用户正在读的内容突然消失;成功后再用第一页替换它。
     */
    fun refresh() = reload(refreshing = true)

    fun setOrder(order: FavOrder) {
        if (order == _state.value.order || _state.value.removing) return
        _state.update { it.copy(order = order) }
        reload(refreshing = false)
    }

    fun onKeywordChange(keyword: String) = _state.update { it.copy(keyword = keyword) }

    /** 回车。生效的是输入框里此刻的字;与上一次生效的一样就不重拉。 */
    fun search() {
        if (_state.value.removing) return
        val keyword = _state.value.keyword.trim()
        if (keyword == _state.value.appliedKeyword) return
        _state.update { it.copy(appliedKeyword = keyword) }
        reload(refreshing = false)
    }

    /** 退出搜索。清掉关键词;真筛过才重拉,只敲了字没回车的话列表本来就是全部。 */
    fun closeSearch() {
        if (_state.value.removing) return
        val wasFiltering = _state.value.appliedKeyword.isNotEmpty()
        _state.update { it.copy(keyword = "", appliedKeyword = "") }
        if (wasFiltering) reload(refreshing = false)
    }

    private fun reload(refreshing: Boolean) {
        if (_state.value.removing) return
        generation++
        job?.cancel()
        page = 0
        seenAids.clear()
        _state.update {
            it.copy(
                refreshing = refreshing,
                error = null,
                loading = false,
                appending = false,
                hasMore = true,
                // 换了排序或搜索词,旧列表不再是这份列表,留着它等于让人对着错的内容等;
                // 下拉刷新则还是同一份,留着。
                items = if (refreshing) it.items else emptyList(),
            )
        }
        loadMore(replace = true)
    }

    private fun refreshInfo() {
        viewModelScope.launch {
            when (val result = repository.folderInfo(mediaId)) {
                is BiliResult.Ok -> _state.update { it.copy(info = result.value) }
                // 标题没更新不影响这一页能用,记一行就够,不打断人。
                else -> result.errorTextRes("编辑后取收藏夹信息(media_id=$mediaId)")
            }
        }
    }

    /**
     * 清除失效内容。成功后整份重取:哪些算失效由服务端判,已经翻到的几页里标着失效的
     * 未必就是全部,本地摘不干净。
     */
    fun cleanInvalid() {
        if (_state.value.cleaning || _state.value.removing) return
        _state.update { it.copy(cleaning = true) }
        viewModelScope.launch {
            val result = repository.cleanInvalid(mediaId)
            _state.update { it.copy(cleaning = false) }
            if (result is BiliResult.Ok) {
                notice(FavNoticeKind.CleanDone, null)
                // 条数跟着第一页的 info 一起回来,不另取 folder/info。
                reload(refreshing = true)
            } else {
                notice(FavNoticeKind.CleanFailed, result.errorTextRes("清除失效内容(media_id=$mediaId)"))
            }
        }
    }

    /**
     * 从当前收藏夹移除若干条。乐观更新:立刻从列表摘掉、条数跟着减,失败把列表与 info 放回
     * 原位并弹一句失败提示;成功后不重拉(与收藏/点赞那几处一致)。在途期间列表的其它变更
     * (翻页/刷新/排序/搜索/清失效)一律不进,否则失败回滚的快照会盖掉它们。
     */
    fun remove(items: List<FavVideo>) {
        // 翻页/刷新在途时不动列表:它们的响应会在移除途中落地,失败回滚的快照就盖掉新内容了。
        val current = _state.value
        if (items.isEmpty() || current.removing || current.loading || current.appending || current.refreshing) return
        val before = current
        val ids = items.map { it.aid }.toSet()
        _state.update {
            it.copy(
                removing = true,
                items = it.items.filterNot { v -> v.aid in ids },
                info = it.info?.let { info -> info.copy(count = (info.count - items.size).coerceAtLeast(0)) },
            )
        }
        viewModelScope.launch {
            val result = repository.removeResources(mediaId, items)
            if (result is BiliResult.Ok) {
                _state.update { it.copy(removing = false) }
                notice(FavNoticeKind.RemoveDone, null, count = items.size)
                // 把已经翻到的条目删空了但服务端还有后续页:本地没有下一页可翻,整份重拉。
                val after = _state.value
                if (after.items.isEmpty() && after.hasMore) reload(refreshing = true)
            } else {
                // 回滚只动 items 与 info:在途期间输入框里的字可能已经变了,不能被快照一并盖回去。
                val reason = result.errorTextRes("移除收藏夹内容(media_id=$mediaId, count=${items.size})")
                _state.update { it.copy(removing = false, items = before.items, info = before.info) }
                notice(FavNoticeKind.RemoveFailed, reason)
            }
        }
    }

    fun dismissNotice(notice: FavNotice) {
        _state.update { if (it.notice?.id == notice.id) it.copy(notice = null) else it }
    }

    /** 失败的原因已经由 errorTextRes 连同 media_id 打进日志,这里只管弹出来。 */
    private fun notice(kind: FavNoticeKind, reason: StringResource?, count: Int = 0) {
        _state.update { it.copy(notice = FavNotice(nextEventId(), kind, reason, count)) }
    }

    private var eventId = 0L

    private fun nextEventId(): Long = ++eventId
}

private val FavOrders = listOf(
    FavOrder.Mtime to Res.string.fav_order_mtime,
    FavOrder.View to Res.string.fav_order_view,
    FavOrder.Pubtime to Res.string.fav_order_pubtime,
)

/**
 * **snackbar 的宿主在这一页自己身上**,不在外层 `Scaffold` 上:清除失效内容的
 * 结果提示只有这一页有,为它把 `SnackbarHostState` 穿到导航层不值。
 *
 * **行尾没有取消收藏的按钮。** 收藏夹是攒下来的东西,不像稍后再看要常常清;行尾常驻一个叉号,
 * 滑动时手指最容易碰到它。要移除某条走多选(仅 Android:长按条目进入选择模式,顶栏变选中
 * 计数,底部浮动工具条一次移除选中的几条),失效稿件的清理仍在菜单的「清除失效内容」。
 *
 * 顶栏(搜索、管理菜单)在 [FavFolderTopBar],这里是概览页头卡与自适应列表/网格。
 *
 * @param selectedIds 已选条目的 aid;`null` 表示不在多选态(空集合是多选态里的合法状态)。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FavFolderScreen(
    state: FavFolderUiState,
    editor: FavFolderEditorState?,
    deletion: FavFolderDeletion?,
    onItemClick: (FavVideo) -> Unit,
    onOrderChanged: (FavOrder) -> Unit,
    onNoticeShown: (FavNotice) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    editorActions: FavFolderEditorActions,
    deletionActions: FavFolderDeletionActions,
    onListenItem: ((FavVideo) -> Unit)? = null,
    onUpClick: (Long) -> Unit = {},
    onRefresh: () -> Unit = {},
    selectedIds: Set<Long>? = null,
    onToggleSelection: (FavVideo) -> Unit = {},
    selectionEnabled: Boolean = true, // 二改新增：合集等只读场景禁用长按多选
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val layoutDirection = LocalLayoutDirection.current
    val haptics = LocalHapticFeedback.current
    val selecting = selectedIds != null

    val notice = state.notice
    val noticeText = notice?.let { it.text() }
    LaunchedEffect(notice?.id) {
        if (notice == null || noticeText == null) return@LaunchedEffect
        snackbarHostState.showSnackbar(noticeText)
        onNoticeShown(notice)
    }

    Box(modifier = modifier.fillMaxSize()) {
        AdaptiveVideoGridContent(modifier = Modifier.fillMaxSize()) { columnCount ->
            val multiColumn = columnCount > 1
            val effectiveColumns = GridCells.Fixed(columnCount)
            val gridPadding = if (multiColumn) {
                PaddingValues(
                    start = contentPadding.calculateStartPadding(layoutDirection) + (Spacing.Tight - 2.dp),
                    top = contentPadding.calculateTopPadding(),
                    end = contentPadding.calculateEndPadding(layoutDirection) + (Spacing.Tight - 2.dp),
                    bottom = contentPadding.calculateBottomPadding() + Spacing.Comfortable,
                )
            } else {
                contentPadding
            }

            RefreshBox(
                refreshing = state.refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                    PagedColumn(
                        layout = PagedLayout.Grid(effectiveColumns),
                        items = state.items,
                        key = { it.aid },
                        loading = state.loading,
                        appending = state.appending,
                        hasMore = state.hasMore,
                        error = state.error?.let { stringResource(it) },
                        // 空是因为生效中的那个关键词没搜到东西,不是因为这个收藏夹是空的。
                        emptyText = stringResource(
                            if (state.appliedKeyword.isBlank()) Res.string.fav_empty else Res.string.fav_empty_search,
                        ),
                        onLoadMore = onLoadMore,
                        onRetry = onRetry,
                        contentPadding = gridPadding,
                        header = {
                            // 页头跟着列表一起滚走,理由同空间页投稿栏的表头。
                            FolderHeader(
                                info = state.info,
                                order = state.order,
                                onOrderChanged = onOrderChanged,
                                modifier = Modifier.padding(
                                    horizontal = if (multiColumn) Spacing.Tight + 2.dp else Spacing.Comfortable,
                                    vertical = Spacing.Tight,
                                ),
                            )
                        },
                    ) { item ->
                        val rowUi = item.toRowUi()
                        val isSelected = selectedIds != null && item.aid in selectedIds
                        // 选中态淡入,不是跳变。与 HistoryScreen / OfflineScreen 同一套。
                        val rowColor by animateColorAsState(
                            targetValue = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                Color.Transparent
                            },
                            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                            label = "fav-row-selected",
                        )
                        val selectionModifier = if (selecting) {
                            Modifier.semantics { selected = isSelected }
                        } else {
                            Modifier
                        }
                        // 选择态里点/长按都是切换勾选;非选择态只有能播的条目可点。
                        val onCardClick: () -> Unit = {
                            if (selecting) onToggleSelection(item) else if (item.playable) onItemClick(item)
                        }
                        val renderItem: @Composable ((() -> Unit)?) -> Unit = { onLongClick ->
                            if (multiColumn) {
                                VideoGridCard(
                                    ui = rowUi,
                                    enabled = selecting || item.playable,
                                    onClick = onCardClick,
                                    onLongClick = onLongClick,
                                    onUpClick = if (!selecting && item.upMid != 0L) ({ onUpClick(item.upMid) }) else null,
                                    overflow = if (selecting) {
                                        {
                                            Box(modifier = Modifier.padding(start = Spacing.Hair)) {
                                                Checkbox(checked = isSelected, onCheckedChange = null)
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier
                                        .padding(2.dp)
                                        .then(
                                            if (selecting) {
                                                Modifier
                                                    .clip(MaterialTheme.shapes.large)
                                                    .drawBehind { drawRect(rowColor) }
                                                    .then(selectionModifier)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                )
                            } else {
                                VideoRow(
                                    item = rowUi,
                                    // 失效稿件、音频与剧集照常列出但不可点:前者悄悄隐藏会让人以为自己记错了
                                    // 收藏过什么,后两者不在本应用的范围里(UGC-only);选择态下它们照常可勾选移除。
                                    enabled = selecting || item.playable,
                                    onClick = onCardClick,
                                    onLongClick = onLongClick,
                                    modifier = if (selecting) {
                                        Modifier.drawBehind { drawRect(rowColor) }.then(selectionModifier)
                                    } else {
                                        Modifier
                                    },
                                    // 整行染色而不是只画一个勾:勾在行尾,而人是从左往右扫的。
                                    trailing = if (selecting) {
                                        {
                                            Checkbox(checked = isSelected, onCheckedChange = null)
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }

                        if (selecting) {
                            renderItem({ onToggleSelection(item) })
                        } else if (isAndroidUi) {
                            // 仅 Android:长按条目进入选择并勾中它(照 HistoryScreen)。桌面端不提供入口,
                            // 保持原长按/右键菜单。
                            val enterSelection: (() -> Unit)? = if (selectionEnabled && item.playable) {
                                {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onToggleSelection(item)
                                }
                            } else {
                                null
                            }
                            renderItem(enterSelection)
                        } else {
                            val bvid = if (item.playable) item.bvid else ""
                            val copyFallbackTitle = bvid.isEmpty() && !item.invalid && item.title.isNotBlank()
                            if (item.playable || item.upMid != 0L || copyFallbackTitle) {
                                val copyTitleAction = rememberCopyAction()
                                ContextMenuBox(
                                    onClick = null,
                                    menuLabel = stringResource(Res.string.menu_item_actions),
                                    menu = { close ->
                                        val canListenOne = item.playable && onListenItem != null
                                        val leadingCount = (if (canListenOne) 1 else 0) + (if (copyFallbackTitle) 1 else 0)
                                        val totalCount = leadingCount + videoCommonMenuItemCount(
                                            bvid = bvid,
                                            upMid = item.upMid,
                                            onOpenUpSpace = onUpClick,
                                            title = item.title,
                                        )
                                        var menuIndex = 0
                                        if (canListenOne) {
                                            val listenIdx = menuIndex++
                                            DropdownMenuItem(
                                                onClick = {
                                                    close()
                                                    onListenItem.invoke(item)
                                                },
                                                text = { Text(stringResource(Res.string.video_action_listen)) },
                                                leadingIcon = {
                                                    Icon(Icons.Outlined.OutlinedHeadphones, contentDescription = null)
                                                },
                                                shape = menuItemShape(listenIdx, totalCount),
                                            )
                                        }
                                        if (copyFallbackTitle) {
                                            val copyIdx = menuIndex++
                                            DropdownMenuItem(
                                                onClick = {
                                                    close()
                                                    copyTitleAction(item.title)
                                                },
                                                text = { Text(stringResource(Res.string.action_copy_title)) },
                                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                                shape = menuItemShape(copyIdx, totalCount),
                                            )
                                        }
                                        VideoCommonMenuItems(
                                            bvid = bvid,
                                            title = item.title,
                                            close = close,
                                            upMid = item.upMid,
                                            onOpenUpSpace = onUpClick,
                                            coverUrl = item.coverUrl,
                                            upName = item.upName,
                                            durationSeconds = item.durationSeconds,
                                            startIndex = leadingCount,
                                            totalCount = totalCount,
                                        )
                                    },
                                ) { openMenu ->
                                    renderItem(if (item.playable) openMenu else null)
                                }
                            } else {
                                renderItem(null)
                            }
                        }
                    }
                }
            }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding()),
        )
    }

    editor?.let { FavFolderEditorDialog(it, editorActions) }
    deletion?.let { FavFolderDeleteDialog(it, deletionActions) }
}

/**
 * 收藏夹页头：可选简介与右对齐排序下拉。
 *
 * 标题与条数/公开性均由顶栏呈现，不在此处重复；简介为空时不画空卡片，直接右对齐放置排序下拉。
 */
@Composable
private fun FolderHeader(
    info: FavFolderDetail?,
    order: FavOrder,
    onOrderChanged: (FavOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    val intro = info?.intro?.takeIf { it.isNotBlank() }
    if (intro != null) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.large,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.Comfortable, vertical = Spacing.Cozy),
                verticalArrangement = Arrangement.spacedBy(Spacing.Tight),
            ) {
                val pointerSelectsText = !LocalPointerSource.current.isTouchLike
                val introText: @Composable () -> Unit = {
                    Text(
                        text = intro,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (pointerSelectsText) SelectionContainer(content = introText) else introText()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SortMenu(
                        options = FavOrders,
                        selected = order,
                        onSelect = onOrderChanged,
                    )
                }
            }
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortMenu(
                options = FavOrders,
                selected = order,
                onSelect = onOrderChanged,
            )
        }
    }
}

@Composable
private fun FavNotice.text(): String {
    val reasonText = reason?.let { stringResource(it) }.orEmpty()
    return when (kind) {
        FavNoticeKind.CleanDone -> stringResource(Res.string.fav_clean_done)
        FavNoticeKind.CleanFailed -> stringResource(Res.string.fav_clean_failed, reasonText)
        FavNoticeKind.RemoveDone -> stringResource(Res.string.fav_remove_done, count)
        FavNoticeKind.RemoveFailed -> stringResource(Res.string.fav_remove_failed, reasonText)
    }
}

@Composable
internal fun FavVideo.toRowUi(): VideoRowUi {
    val kindLabel = when {
        isVideo -> null
        type == FavVideo.TYPE_AUDIO -> stringResource(Res.string.media_kind_audio)
        else -> ogvTypeName.ifBlank { stringResource(Res.string.media_kind_ogv) }
    }
    return VideoRowUi(
        title = if (invalid) stringResource(Res.string.fav_invalid_video) else title,
        coverUrl = coverUrl,
        durationText = if (durationSeconds > 0) formatDurationSeconds(durationSeconds) else "",
        upName = upName,
        // 收藏时间,不是发布时间:这一页默认按收藏时间排,这一行说的是"什么时候收的"。
        dateText = formatRelativeTime(favTimeEpochSeconds),
        playText = formatCount(playCount),
        danmakuText = formatCount(danmakuCount),
        // 打不开的非视频条目在封面左上角说它是什么。
        typeBadge = kindLabel.orEmpty(),
    )
}
