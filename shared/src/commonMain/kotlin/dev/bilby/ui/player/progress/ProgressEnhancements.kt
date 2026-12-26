// 二改新增：进度条增强对外接缝（数据源接口、CompositionLocal、按开关懒加载状态装配）
package dev.bilby.ui.player.progress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.bilby.api.dto.ViewPointDto
import dev.bilby.data.DanmakuHeatRepository
import dev.bilby.data.ProgressBarPrefs
import dev.bilby.data.SeekPreviewRepository
import dev.bilby.data.SubtitleRepository
import dev.bilby.data.VideoshotData
import dev.bilby.resources.*
import dev.bilby.stringResource
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val LocalProgressBarPrefs = staticCompositionLocalOf { ProgressBarPrefs() }

interface ProgressEnhancementSource {
    suspend fun videoshot(bvid: String, cid: Long): VideoshotData?
    suspend fun viewPoints(bvid: String, cid: Long): List<ViewPointDto>
    suspend fun danmakuHeat(cid: Long, durationMs: Long): PbpProgressData?
}

val LocalProgressEnhancementSource = staticCompositionLocalOf<ProgressEnhancementSource?> { null }

/** 二改新增：默认数据源组装（放在此处避免路由文件认识具体仓库拼装细节）。 */
fun createProgressEnhancementSource(
    seekPreview: SeekPreviewRepository,
    danmakuHeat: DanmakuHeatRepository,
    subtitles: SubtitleRepository,
): ProgressEnhancementSource = object : ProgressEnhancementSource {
    override suspend fun videoshot(bvid: String, cid: Long): VideoshotData? = seekPreview.getVideoshot(bvid, cid)
    override suspend fun viewPoints(bvid: String, cid: Long): List<ViewPointDto> = subtitles.viewPoints(bvid, cid)
    override suspend fun danmakuHeat(cid: Long, durationMs: Long): PbpProgressData? =
        danmakuHeat.getHeat(cid, durationMs)
}

@Immutable
data class ProgressEnhancementLabels(
    val originCancel: String,
    val defaultChapter: String,
    val peakHighlight: String,
)

@Immutable
data class SeekBarEnhancements(
    val fineScrubbingEnabled: Boolean,
    val danmakuHeatEnabled: Boolean,
    val snapAndOriginCancelEnabled: Boolean,
    val pendulumEnabled: Boolean,
    val videoshot: VideoshotData? = null,
    val heatSamples: List<PbpRidgeSample> = emptyList(),
    val viewPoints: List<SeekViewPoint> = emptyList(),
    val snapPoints: List<ProgressScrubSnapPoint> = emptyList(),
    val videoAspectRatio: Float? = null,
    val labels: ProgressEnhancementLabels,
)

/**
 * 按开关懒加载雪碧图、章节看点与全片弹幕热度；四个开关全关或 [enabled] 为 false 时返回 null 且不发起任何请求。
 * 磁吸开启而热度曲线关闭时复用同一份热度数据计算峰值吸附点，但不向外暴露 [SeekBarEnhancements.heatSamples] 绘制内容。
 */
@Composable
fun rememberSeekBarEnhancements(
    bvid: String,
    cid: Long,
    durationMs: Long,
    videoAspectRatio: Float?,
    enabled: Boolean,
): SeekBarEnhancements? {
    val prefs = LocalProgressBarPrefs.current
    val source = LocalProgressEnhancementSource.current
    val labels = ProgressEnhancementLabels(
        originCancel = stringResource(Res.string.player_progress_origin_cancel),
        defaultChapter = stringResource(Res.string.player_progress_default_chapter),
        peakHighlight = stringResource(Res.string.player_progress_peak_highlight),
    )
    val active = enabled && source != null && prefs.anyEnabled && durationMs > 0L

    var videoshot by remember(bvid, cid) { mutableStateOf<VideoshotData?>(null) }
    var heatData by remember(cid) { mutableStateOf<PbpProgressData?>(null) }
    var viewPoints by remember(bvid, cid) { mutableStateOf<List<SeekViewPoint>>(emptyList()) }

    LaunchedEffect(
        active,
        bvid,
        cid,
        durationMs,
        prefs.fineScrubbing,
        prefs.danmakuHeat,
        prefs.snapAndOriginCancel,
        prefs.seekPreviewPendulum,
        source,
    ) {
        if (!active || source == null) return@LaunchedEffect
        if ((prefs.fineScrubbing || prefs.seekPreviewPendulum) && bvid.isNotBlank() && cid > 0L && videoshot == null) {
            launch {
                val data = try {
                    source.videoshot(bvid, cid)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    null
                }
                videoshot = data
            }
        }
        if (prefs.snapAndOriginCancel && bvid.isNotBlank() && cid > 0L && viewPoints.isEmpty()) {
            launch {
                val raw = try {
                    source.viewPoints(bvid, cid)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    emptyList()
                }
                viewPoints = raw.map {
                    SeekViewPoint(
                        content = it.content,
                        fromMillis = (it.from * 1000.0).roundToLong(),
                        toMillis = (it.to * 1000.0).roundToLong(),
                    )
                }
            }
        }
        if ((prefs.danmakuHeat || prefs.snapAndOriginCancel) && heatData == null) {
            launch {
                val data = try {
                    source.danmakuHeat(cid, durationMs)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    null
                }
                heatData = data
            }
        }
    }

    val ridgeSamples = remember(heatData, durationMs) {
        heatData?.let { buildPbpRidgeSamples(it, durationMs) }.orEmpty()
    }
    val snapPoints = remember(durationMs, viewPoints, ridgeSamples, prefs.snapAndOriginCancel, labels) {
        if (prefs.snapAndOriginCancel) {
            extractProgressSnapPoints(durationMs, viewPoints, ridgeSamples, labels.defaultChapter, labels.peakHighlight)
        } else {
            emptyList()
        }
    }

    if (!active) return null
    return SeekBarEnhancements(
        fineScrubbingEnabled = prefs.fineScrubbing,
        danmakuHeatEnabled = prefs.danmakuHeat,
        snapAndOriginCancelEnabled = prefs.snapAndOriginCancel,
        pendulumEnabled = prefs.seekPreviewPendulum,
        videoshot = videoshot,
        heatSamples = if (prefs.danmakuHeat) ridgeSamples else emptyList(),
        viewPoints = viewPoints,
        snapPoints = snapPoints,
        videoAspectRatio = videoAspectRatio,
        labels = labels,
    )
}
