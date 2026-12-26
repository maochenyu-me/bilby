// 二改新增：进度条精准时间轴、磁吸与回原点取消、胶片带与雪碧图裁切的纯策略（移植自 BiliPai，去除 Context 依赖并适配两端内缩）
package dev.bilby.ui.player.progress

import dev.bilby.data.VideoshotData
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val FINE_SCRUB_ENTER_UPWARD_DP = 36f
const val FINE_SCRUB_EXIT_UPWARD_DP = 12f
const val FINE_SCRUB_SENSITIVITY_FACTOR = 0.25f

data class SeekViewPoint(
    val content: String,
    val fromMillis: Long,
    val toMillis: Long,
)

data class ProgressScrubConfig(
    val fineScrubbingEnabled: Boolean = false,
    val snapAndOriginCancelEnabled: Boolean = false,
)

enum class ProgressScrubSnapKind {
    NONE,
    ORIGIN_CANCEL,
    CHAPTER,
    PEAK_HIGHLIGHT,
}

data class ProgressScrubSnapPoint(
    val positionMs: Long,
    val kind: ProgressScrubSnapKind,
    val label: String,
)

data class ProgressScrubResolution(
    val positionMs: Long,
    val fineScrubbingActive: Boolean,
    val snapKind: ProgressScrubSnapKind,
    val snapLabel: String? = null,
    val cancelledAtOrigin: Boolean = false,
)

data class RelativeScrubStep(
    val positionMs: Long,
    val nextAnchorPositionMs: Long,
    val nextAnchorTouchX: Float,
)

data class ProgressScrubStartResult(
    val targetPositionMs: Long,
)

data class ProgressScrubUpdateResult(
    val targetPositionMs: Long,
    val fineScrubbingActive: Boolean,
    val enteredFineScrubbing: Boolean,
    val snapLabel: String?,
    val enteredNewSnap: Boolean,
    val cancelledAtOrigin: Boolean,
)

fun resolveSeekPositionFromTouch(
    touchX: Float,
    containerWidthPx: Float,
    durationMs: Long,
    insetPx: Float = 0f,
): Long {
    val usableWidth = containerWidthPx - insetPx * 2f
    if (durationMs <= 0L || usableWidth <= 0f) return 0L
    val fraction = ((touchX - insetPx) / usableWidth).coerceIn(0f, 1f)
    return (durationMs.toDouble() * fraction.toDouble()).roundToLong().coerceIn(0L, durationMs)
}

fun resolveFineScrubbingActive(
    currentlyActive: Boolean,
    enabled: Boolean,
    upwardDragPx: Float,
    enterThresholdPx: Float,
    exitThresholdPx: Float,
): Boolean {
    if (!enabled) return false
    return if (currentlyActive) {
        upwardDragPx > exitThresholdPx
    } else {
        upwardDragPx >= enterThresholdPx
    }
}

fun resolveFineScrubPositionMs(
    anchorPositionMs: Long,
    anchorTouchX: Float,
    currentTouchX: Float,
    containerWidthPx: Float,
    durationMs: Long,
    insetPx: Float = 0f,
): Long {
    val usableWidth = containerWidthPx - insetPx * 2f
    if (durationMs <= 0L || usableWidth <= 0f) return anchorPositionMs.coerceAtLeast(0L)
    val deltaFraction = ((currentTouchX - anchorTouchX) / usableWidth).toDouble()
    val effectiveWindowMs = (durationMs * FINE_SCRUB_SENSITIVITY_FACTOR).coerceAtLeast(
        minOf(durationMs.toFloat(), 60_000f),
    )
    val targetMs = anchorPositionMs + (deltaFraction * effectiveWindowMs.toDouble()).roundToLong()
    return targetMs.coerceIn(0L, durationMs)
}

fun resolveProgressDragStartPositionMs(
    relativeDragEnabled: Boolean,
    originPositionMs: Long,
    touchX: Float,
    containerWidthPx: Float,
    durationMs: Long,
    insetPx: Float = 0f,
): Long {
    if (durationMs <= 0L) return 0L
    return if (relativeDragEnabled) {
        originPositionMs.coerceIn(0L, durationMs)
    } else {
        resolveSeekPositionFromTouch(touchX, containerWidthPx, durationMs, insetPx)
    }
}

fun resolveRelativeScrubStep(
    anchorPositionMs: Long,
    anchorTouchX: Float,
    currentTouchX: Float,
    containerWidthPx: Float,
    durationMs: Long,
    insetPx: Float = 0f,
): RelativeScrubStep {
    if (durationMs <= 0L) return RelativeScrubStep(0L, 0L, currentTouchX)
    val safeAnchorMs = anchorPositionMs.coerceIn(0L, durationMs)
    val usableWidth = containerWidthPx - insetPx * 2f
    if (usableWidth <= 0f) return RelativeScrubStep(safeAnchorMs, safeAnchorMs, currentTouchX)
    val deltaFraction = (currentTouchX - anchorTouchX).toDouble() / usableWidth.toDouble()
    val unclampedMs = safeAnchorMs + (deltaFraction * durationMs.toDouble()).roundToLong()
    val clampedMs = unclampedMs.coerceIn(0L, durationMs)
    return if (unclampedMs <= 0L || unclampedMs >= durationMs) {
        RelativeScrubStep(clampedMs, clampedMs, currentTouchX)
    } else {
        RelativeScrubStep(clampedMs, safeAnchorMs, anchorTouchX)
    }
}

class ProgressScrubSession {
    private var dragStartPositionMs: Long = 0L
    private var originPositionMs: Long = 0L
    private var latestDragPositionMs: Long = 0L
    private var dragStartY: Float = 0f
    private var lastTouchX: Float = 0f
    private var fineActive: Boolean = false
    private var fineAnchorPosMs: Long = 0L
    private var fineAnchorTouchX: Float = 0f
    private var relativeDragActive: Boolean = false
    private var reanchoredAfterFineExit: Boolean = false
    private var relativeAnchorPosMs: Long = 0L
    private var relativeAnchorTouchX: Float = 0f
    private var hasLeftOrigin: Boolean = false
    private var cancelledAtOrigin: Boolean = false
    private var lastSnapKind: ProgressScrubSnapKind = ProgressScrubSnapKind.NONE
    private var lastSnapPositionMs: Long = -1L

    fun start(
        originPositionMs: Long,
        touchX: Float,
        touchY: Float,
        containerWidthPx: Float,
        durationMs: Long,
        relativeDragEnabled: Boolean,
        insetPx: Float = 0f,
    ): ProgressScrubStartResult {
        val safeOriginMs = originPositionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val targetPositionMs = resolveProgressDragStartPositionMs(
            relativeDragEnabled = relativeDragEnabled,
            originPositionMs = safeOriginMs,
            touchX = touchX,
            containerWidthPx = containerWidthPx,
            durationMs = durationMs,
            insetPx = insetPx,
        )
        this.originPositionMs = safeOriginMs
        dragStartPositionMs = targetPositionMs
        latestDragPositionMs = targetPositionMs
        dragStartY = touchY
        lastTouchX = touchX
        fineActive = false
        fineAnchorPosMs = targetPositionMs
        fineAnchorTouchX = touchX
        relativeDragActive = relativeDragEnabled
        reanchoredAfterFineExit = false
        relativeAnchorPosMs = targetPositionMs
        relativeAnchorTouchX = touchX
        hasLeftOrigin = hasLeftOriginThreshold(targetPositionMs, safeOriginMs, durationMs)
        cancelledAtOrigin = false
        lastSnapKind = ProgressScrubSnapKind.NONE
        lastSnapPositionMs = -1L
        return ProgressScrubStartResult(targetPositionMs)
    }

    fun update(
        touchX: Float,
        touchY: Float,
        containerWidthPx: Float,
        durationMs: Long,
        config: ProgressScrubConfig,
        enterFinePx: Float,
        exitFinePx: Float,
        snapPoints: List<ProgressScrubSnapPoint>,
        originCancelLabel: String,
        insetPx: Float = 0f,
    ): ProgressScrubUpdateResult {
        val upwardDragPx = dragStartY - touchY
        val nextFineActive = resolveFineScrubbingActive(
            currentlyActive = fineActive,
            enabled = config.fineScrubbingEnabled,
            upwardDragPx = upwardDragPx,
            enterThresholdPx = enterFinePx,
            exitThresholdPx = exitFinePx,
        )
        val enteredFine = nextFineActive && !fineActive
        if (nextFineActive != fineActive) {
            fineActive = nextFineActive
            if (nextFineActive) {
                fineAnchorPosMs = latestDragPositionMs
                fineAnchorTouchX = lastTouchX
            } else {
                reanchoredAfterFineExit = true
                relativeAnchorPosMs = latestDragPositionMs
                relativeAnchorTouchX = lastTouchX
            }
        }
        val rawTargetPositionMs = when {
            fineActive -> resolveFineScrubPositionMs(
                anchorPositionMs = fineAnchorPosMs,
                anchorTouchX = fineAnchorTouchX,
                currentTouchX = touchX,
                containerWidthPx = containerWidthPx,
                durationMs = durationMs,
                insetPx = insetPx,
            )
            relativeDragActive || reanchoredAfterFineExit -> {
                val step = resolveRelativeScrubStep(
                    anchorPositionMs = relativeAnchorPosMs,
                    anchorTouchX = relativeAnchorTouchX,
                    currentTouchX = touchX,
                    containerWidthPx = containerWidthPx,
                    durationMs = durationMs,
                    insetPx = insetPx,
                )
                relativeAnchorPosMs = step.nextAnchorPositionMs
                relativeAnchorTouchX = step.nextAnchorTouchX
                step.positionMs
            }
            else -> resolveSeekPositionFromTouch(touchX, containerWidthPx, durationMs, insetPx)
        }
        if (!hasLeftOrigin && hasLeftOriginThreshold(rawTargetPositionMs, originPositionMs, durationMs)) {
            hasLeftOrigin = true
        }
        val resolution = resolveProgressScrubTarget(
            rawTargetPositionMs = rawTargetPositionMs,
            originPositionMs = originPositionMs,
            durationMs = durationMs,
            hasLeftOrigin = hasLeftOrigin,
            fineScrubbingActive = fineActive,
            snapAndOriginCancelEnabled = config.snapAndOriginCancelEnabled,
            snapPoints = snapPoints,
            originCancelLabel = originCancelLabel,
        )
        cancelledAtOrigin = resolution.cancelledAtOrigin
        val enteredNewSnap = resolution.snapKind != ProgressScrubSnapKind.NONE &&
            (resolution.snapKind != lastSnapKind || resolution.positionMs != lastSnapPositionMs)
        lastSnapKind = resolution.snapKind
        lastSnapPositionMs = resolution.positionMs
        latestDragPositionMs = resolution.positionMs
        lastTouchX = touchX
        return ProgressScrubUpdateResult(
            targetPositionMs = resolution.positionMs,
            fineScrubbingActive = fineActive,
            enteredFineScrubbing = enteredFine,
            snapLabel = resolution.snapLabel,
            enteredNewSnap = enteredNewSnap,
            cancelledAtOrigin = cancelledAtOrigin,
        )
    }

    /** 回原点取消态返回 null；否则返回松手应提交的毫秒位置。 */
    fun resolveCommitPositionMs(): Long? {
        if (cancelledAtOrigin) return null
        return if (latestDragPositionMs >= 0L) latestDragPositionMs else dragStartPositionMs.coerceAtLeast(0L)
    }
}

fun hasLeftOriginThreshold(currentPositionMs: Long, originPositionMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0L) return false
    val leaveThresholdMs = (durationMs * 0.03).roundToLong().coerceIn(2_500L, 8_000L)
    return abs(currentPositionMs - originPositionMs) >= leaveThresholdMs
}

fun resolveProgressScrubTarget(
    rawTargetPositionMs: Long,
    originPositionMs: Long,
    durationMs: Long,
    hasLeftOrigin: Boolean,
    fineScrubbingActive: Boolean,
    snapAndOriginCancelEnabled: Boolean,
    snapPoints: List<ProgressScrubSnapPoint>,
    originCancelLabel: String,
): ProgressScrubResolution {
    val clamped = rawTargetPositionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
    if (!snapAndOriginCancelEnabled || durationMs <= 0L) {
        return ProgressScrubResolution(clamped, fineScrubbingActive, ProgressScrubSnapKind.NONE)
    }

    val originCancelThresholdMs = (durationMs * 0.018).roundToLong().coerceIn(1_500L, 5_000L)
    if (hasLeftOrigin && abs(clamped - originPositionMs) <= originCancelThresholdMs) {
        return ProgressScrubResolution(
            positionMs = originPositionMs.coerceIn(0L, durationMs),
            fineScrubbingActive = fineScrubbingActive,
            snapKind = ProgressScrubSnapKind.ORIGIN_CANCEL,
            snapLabel = originCancelLabel,
            cancelledAtOrigin = true,
        )
    }

    // 精准时间轴主打逐秒微调不强行磁吸；普通模式对章节与高能峰值做轻磁吸。
    if (!fineScrubbingActive && snapPoints.isNotEmpty()) {
        val snapToleranceMs = (durationMs * 0.012).roundToLong().coerceIn(1_000L, 4_000L)
        val nearest = snapPoints.minByOrNull { abs(it.positionMs - clamped) }
        if (nearest != null && abs(nearest.positionMs - clamped) <= snapToleranceMs) {
            return ProgressScrubResolution(
                positionMs = nearest.positionMs,
                fineScrubbingActive = false,
                snapKind = nearest.kind,
                snapLabel = nearest.label,
            )
        }
    }

    return ProgressScrubResolution(clamped, fineScrubbingActive, ProgressScrubSnapKind.NONE)
}

fun extractProgressSnapPoints(
    durationMs: Long,
    viewPoints: List<SeekViewPoint>,
    pbpRidgeSamples: List<PbpRidgeSample>,
    defaultChapterLabel: String,
    peakLabel: String,
): List<ProgressScrubSnapPoint> {
    if (durationMs <= 0L) return emptyList()
    val result = mutableListOf<ProgressScrubSnapPoint>()

    viewPoints.forEach { vp ->
        val startMs = vp.fromMillis
        if (startMs in 1L until durationMs) {
            val title = vp.content.trim().ifEmpty { defaultChapterLabel }
            result += ProgressScrubSnapPoint(startMs, ProgressScrubSnapKind.CHAPTER, title)
        }
    }

    if (pbpRidgeSamples.size >= 3) {
        var lastPeakFraction = -1f
        for (i in 1 until pbpRidgeSamples.lastIndex) {
            val sample = pbpRidgeSamples[i]
            if (sample.intensity < 0.72f) continue
            if (sample.intensity < pbpRidgeSamples[i - 1].intensity) continue
            if (sample.intensity < pbpRidgeSamples[i + 1].intensity) continue
            if (lastPeakFraction >= 0f && sample.fraction - lastPeakFraction < 0.05f) continue
            val peakMs = (sample.fraction.coerceIn(0f, 1f) * durationMs).roundToLong()
            if (peakMs in 1L until durationMs) {
                val nearChapter = result.any { abs(it.positionMs - peakMs) < (durationMs * 0.015).roundToLong() }
                if (!nearChapter) {
                    result += ProgressScrubSnapPoint(peakMs, ProgressScrubSnapKind.PEAK_HIGHLIGHT, peakLabel)
                    lastPeakFraction = sample.fraction
                }
            }
        }
    }

    return result.sortedBy { it.positionMs }
}

data class FilmstripTileLayout(
    val tileIndex: Int,
    val samplePositionMs: Long,
    val leftPx: Float,
    val widthPx: Float,
)

data class FilmstripDimensions(
    val stripHeightDp: Int,
    val tileWidthDp: Int,
)

fun resolveFilmstripStepMs(durationMs: Long, videoshotData: VideoshotData? = null): Long {
    if (durationMs <= 0L) return 2_000L
    if (videoshotData != null && videoshotData.isValid) {
        val timelineMs = videoshotData.resolveTimelineMs(durationMs)
        if (timelineMs != null && timelineMs.size >= 2) {
            val totalSpan = (timelineMs.last() - timelineMs.first()).coerceAtLeast(0L)
            if (totalSpan > 0L) {
                val avgStep = totalSpan / (timelineMs.size - 1).toLong()
                if (avgStep > 0L) return avgStep.coerceIn(1_000L, 15_000L)
            }
        }
        val totalFrames = videoshotData.image.size * videoshotData.imgXLen * videoshotData.imgYLen
        if (totalFrames > 0) {
            return (durationMs / totalFrames.toLong()).coerceIn(1_000L, 15_000L)
        }
    }
    return (durationMs / 40L).coerceIn(2_000L, 15_000L)
}

fun resolveFilmstripDimensions(
    containerWidthDp: Float,
    videoshotData: VideoshotData? = null,
    videoAspectRatio: Float? = null,
): FilmstripDimensions {
    val safeWidth = containerWidthDp.takeIf { it.isFinite() && it > 0f } ?: 360f
    val portraitAspect = videoAspectRatio?.takeIf { it.isFinite() && it >= 0.1f && it < 1f }
    if (portraitAspect != null) {
        val stripHeightDp = when {
            safeWidth >= 900f -> 76
            safeWidth >= 600f -> 68
            safeWidth >= 340f -> 58
            else -> 50
        }
        val tileAspect = portraitAspect.coerceIn(9f / 16f, 0.85f)
        val tileWidthDp = (stripHeightDp * tileAspect).toInt().coerceIn(30, 56)
        return FilmstripDimensions(stripHeightDp, tileWidthDp)
    }
    val stripHeightDp = when {
        safeWidth >= 900f -> 60
        safeWidth >= 600f -> 54
        safeWidth >= 340f -> 46
        else -> 40
    }
    val sourceAspect = if (videoshotData != null && videoshotData.isValid) {
        videoshotData.imgXSize.toFloat() / videoshotData.imgYSize.toFloat()
    } else {
        16f / 9f
    }
    val tileAspect = sourceAspect.coerceIn(1.25f, 1.48f)
    val tileWidthDp = (stripHeightDp * tileAspect).toInt().coerceIn(50, 90)
    return FilmstripDimensions(stripHeightDp, tileWidthDp)
}

fun resolveVisibleFilmstripTiles(
    centerPositionMs: Long,
    durationMs: Long,
    stripWidthPx: Float,
    tileWidthPx: Float,
    stepMs: Long,
): List<FilmstripTileLayout> {
    if (durationMs <= 0L || stripWidthPx <= 0f || tileWidthPx <= 0f || stepMs <= 0L) return emptyList()
    val clampedCenterMs = centerPositionMs.coerceIn(0L, durationMs)
    val exactTile = clampedCenterMs.toDouble() / stepMs.toDouble()
    val centerX = stripWidthPx / 2f
    val totalTileCount = ceil(durationMs.toDouble() / stepMs.toDouble()).toInt().coerceAtLeast(1)
    val maxTileIndex = totalTileCount - 1
    val halfVisibleTiles = (centerX / tileWidthPx).toDouble()
    val firstIndex = floor(exactTile - halfVisibleTiles - 1.0).toInt().coerceAtLeast(0)
    val lastIndex = ceil(exactTile + halfVisibleTiles + 1.0).toInt().coerceAtMost(maxTileIndex)
    if (firstIndex > lastIndex) return emptyList()

    val result = ArrayList<FilmstripTileLayout>(lastIndex - firstIndex + 1)
    for (index in firstIndex..lastIndex) {
        val tileStartMs = index.toLong() * stepMs
        val tileEndMs = minOf(durationMs, (index.toLong() + 1L) * stepMs)
        val tileDurationFraction = ((tileEndMs - tileStartMs).toFloat() / stepMs.toFloat()).coerceIn(0.05f, 1f)
        val actualWidthPx = tileWidthPx * tileDurationFraction
        val leftPx = centerX + ((index.toDouble() - exactTile) * tileWidthPx).toFloat()
        if (leftPx + actualWidthPx <= 0f || leftPx >= stripWidthPx) continue
        result += FilmstripTileLayout(
            tileIndex = index,
            samplePositionMs = ((tileStartMs + tileEndMs) / 2L).coerceIn(0L, durationMs),
            leftPx = leftPx,
            widthPx = actualWidthPx,
        )
    }
    return result
}

fun resolveActiveChapterLabelAtPosition(
    viewPoints: List<SeekViewPoint>,
    positionMs: Long,
): String? {
    if (viewPoints.isEmpty()) return null
    val safePos = positionMs.coerceAtLeast(0L)
    var fallback: SeekViewPoint? = null
    for (vp in viewPoints) {
        val fromMs = vp.fromMillis
        val toMs = vp.toMillis
        if (toMs > fromMs && safePos in fromMs..toMs) return vp.content.trim().ifEmpty { null }
        if (fromMs <= safePos) fallback = vp
    }
    return fallback?.content?.trim()?.ifEmpty { null }
}

data class SeekPreviewSourceCrop(
    val offsetX: Int,
    val offsetY: Int,
    val width: Int,
    val height: Int,
)

/** 竖屏视频的 16:9 雪碧图两侧带黑边，仅当视频实际宽高比 < 1 时居中裁去黑边。 */
fun resolveSeekPreviewSourceCrop(
    sourceWidthPx: Int,
    sourceHeightPx: Int,
    videoAspectRatio: Float?,
): SeekPreviewSourceCrop {
    val safeWidth = sourceWidthPx.coerceAtLeast(1)
    val safeHeight = sourceHeightPx.coerceAtLeast(1)
    val targetAspect = videoAspectRatio
        ?.takeIf { it.isFinite() && it >= 0.1f && it < 1f }
        ?: return SeekPreviewSourceCrop(0, 0, safeWidth, safeHeight)
    val sourceAspect = safeWidth.toFloat() / safeHeight.toFloat()
    if (sourceAspect > targetAspect) {
        val cropWidth = (safeHeight * targetAspect).roundToInt().coerceIn(1, safeWidth)
        return SeekPreviewSourceCrop((safeWidth - cropWidth) / 2, 0, cropWidth, safeHeight)
    }
    val cropHeight = (safeWidth / targetAspect).roundToInt().coerceIn(1, safeHeight)
    return SeekPreviewSourceCrop(0, (safeHeight - cropHeight) / 2, safeWidth, cropHeight)
}
