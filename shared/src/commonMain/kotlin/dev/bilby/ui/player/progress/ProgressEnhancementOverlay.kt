// 二改新增：进度条增强绘制组件（雪碧图裁切加载、缩略图气泡图、精准胶片带与精密刻度尺降级）
package dev.bilby.ui.player.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.crossfade
import coil3.size.Size as CoilSize
import dev.bilby.BiliLog
import dev.bilby.api.toHttpsUrl
import dev.bilby.data.VideoshotData
import dev.bilby.formatDurationMillis
import dev.bilby.stringResource
import dev.bilby.ui.components.MetaSeparator
import dev.bilby.ui.components.biliImageRequestBuilder
import dev.bilby.ui.components.forSoftwareCanvas
import dev.bilby.ui.components.toImageBitmap
import dev.bilby.ui.theme.rememberClockFont
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

private const val MAX_CACHED_FILMSTRIP_SHEETS = 6

private val FilmstripPillBg = Color(0xCC141418)
private val FilmstripStripBg = Color(0xEB0B0B0F)
private val FilmstripPlaceholder = Color(0xFF1C1C23)

/** 按需拉取可见区域涉及的原图雪碧图（不带缩略后缀，保证格偏移不漂移），软解位图最多缓存 6 张。 */
@Composable
fun rememberVideoshotBitmaps(
    videoshot: VideoshotData?,
    active: Boolean,
    urls: List<String>,
): Map<String, ImageBitmap> {
    val context = LocalPlatformContext.current
    val cache = remember(videoshot) { mutableStateMapOf<String, ImageBitmap>() }
    val currentUrls by rememberUpdatedState(urls)
    LaunchedEffect(videoshot, active, urls) {
        if (!active || videoshot == null || videoshot.image.isEmpty()) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        for (rawUrl in urls) {
            if (rawUrl.isBlank()) continue
            val key = rawUrl.toHttpsUrl()
            if (cache.containsKey(key)) continue
            try {
                val image = loader.execute(
                    biliImageRequestBuilder(context, key)
                        .size(CoilSize.ORIGINAL)
                        .crossfade(false)
                        .forSoftwareCanvas()
                        .build(),
                ).image
                if (cache.size >= MAX_CACHED_FILMSTRIP_SHEETS) {
                    val allowed = currentUrls.map { it.toHttpsUrl() }.toSet()
                    val evictKey = cache.keys.firstOrNull { it !in allowed } ?: cache.keys.firstOrNull()
                    if (evictKey != null) cache.remove(evictKey)
                }
                cache[key] = image.toImageBitmap()
            } catch (c: CancellationException) {
                throw c
            } catch (e: Throwable) {
                BiliLog.w("进度条雪碧图加载失败 path=${key.substringBefore('?')}", e)
            }
        }
    }
    return cache
}

private fun DrawScope.drawVideoshotFrame(
    bitmap: ImageBitmap,
    videoshot: VideoshotData,
    spriteOffsetX: Int,
    spriteOffsetY: Int,
    dstLeft: Float,
    dstTop: Float,
    dstWidthPx: Float,
    dstHeightPx: Float,
    targetAspect: Float,
    videoAspectRatio: Float?,
    widthFraction: Float = 1f,
) {
    val expectedW = (videoshot.imgXSize * videoshot.imgXLen).coerceAtLeast(1)
    val expectedH = (videoshot.imgYSize * videoshot.imgYLen).coerceAtLeast(1)
    val scaleX = bitmap.width.toFloat() / expectedW
    val scaleY = bitmap.height.toFloat() / expectedH
    val rawW = (videoshot.imgXSize * scaleX).roundToInt().coerceAtLeast(1)
    val rawH = (videoshot.imgYSize * scaleY).roundToInt().coerceAtLeast(1)
    val cellLeft = (spriteOffsetX * scaleX).roundToInt().coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
    val cellTop = (spriteOffsetY * scaleY).roundToInt().coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
    val cellW = rawW.coerceIn(1, (bitmap.width - cellLeft).coerceAtLeast(1))
    val cellH = rawH.coerceIn(1, (bitmap.height - cellTop).coerceAtLeast(1))

    val contentCrop = resolveSeekPreviewSourceCrop(cellW, cellH, videoAspectRatio)
    val contentLeft = (cellLeft + contentCrop.offsetX).coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
    val contentTop = (cellTop + contentCrop.offsetY).coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
    val contentW = contentCrop.width.coerceIn(1, (bitmap.width - contentLeft).coerceAtLeast(1))
    val contentH = contentCrop.height.coerceIn(1, (bitmap.height - contentTop).coerceAtLeast(1))

    val safeTargetAspect = targetAspect.coerceAtLeast(0.1f)
    val sourceAspect = contentW.toFloat() / contentH.toFloat()
    val cropW: Int
    val cropH: Int
    val cropX: Int
    val cropY: Int
    if (sourceAspect > safeTargetAspect) {
        cropH = contentH
        cropW = (contentH * safeTargetAspect).roundToInt().coerceIn(1, contentW)
        cropX = contentLeft + (contentW - cropW) / 2
        cropY = contentTop
    } else {
        cropW = contentW
        cropH = (contentW / safeTargetAspect).roundToInt().coerceIn(1, contentH)
        cropX = contentLeft
        cropY = contentTop + (contentH - cropH) / 2
    }
    val finalSrcW = (cropW * widthFraction.coerceIn(0.05f, 1f))
        .roundToInt()
        .coerceIn(1, (bitmap.width - cropX).coerceAtLeast(1))

    drawImage(
        image = bitmap,
        srcOffset = IntOffset(cropX, cropY),
        srcSize = IntSize(finalSrcW, cropH),
        dstOffset = IntOffset(dstLeft.roundToInt(), dstTop.roundToInt()),
        dstSize = IntSize(dstWidthPx.roundToInt().coerceAtLeast(1), dstHeightPx.roundToInt().coerceAtLeast(1)),
    )
}

/**
 * 上滑精准时间轴浮层：上方居中时间胶囊，下方满宽胶片带（有雪碧图平铺帧格、无雪碧图降级精密刻度尺），
 * 居中白色指针线。宽度由外层进度条的 layout 约束为进度条宽度，界外绘制不占控制条高度。
 */
@Composable
fun SeekProgressFilmstripOverlay(
    enhancements: SeekBarEnhancements,
    targetPositionMs: Long,
    originPositionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    stripWidthPx: Int,
    activeColor: Color,
    activeSnapLabel: String?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val stripWidthDp = with(density) { stripWidthPx.toDp().value }
    val dimensions = remember(stripWidthDp, enhancements.videoshot, enhancements.videoAspectRatio) {
        resolveFilmstripDimensions(stripWidthDp, enhancements.videoshot, enhancements.videoAspectRatio)
    }
    val stepMs = remember(durationMs, enhancements.videoshot) {
        resolveFilmstripStepMs(durationMs, enhancements.videoshot)
    }
    val stripWidthPxF = stripWidthPx.toFloat()
    val stripHeightPx = with(density) { dimensions.stripHeightDp.dp.toPx() }
    val tileWidthPx = with(density) { dimensions.tileWidthDp.dp.toPx() }
    val tiles = remember(targetPositionMs, durationMs, stripWidthPxF, tileWidthPx, stepMs) {
        resolveVisibleFilmstripTiles(targetPositionMs, durationMs, stripWidthPxF, tileWidthPx, stepMs)
    }
    val previewByTile = remember(tiles, enhancements.videoshot, durationMs) {
        val data = enhancements.videoshot
        tiles.associate { tile -> tile.tileIndex to (data?.getPreviewInfo(tile.samplePositionMs, durationMs)) }
    }
    val requestedUrls = remember(previewByTile, targetPositionMs, enhancements.videoshot, durationMs) {
        val urls = previewByTile.values.mapNotNull { it?.first }.toMutableSet()
        enhancements.videoshot?.getPreviewInfo(targetPositionMs, durationMs)?.first?.let { urls.add(it) }
        urls.toList()
    }
    val bitmaps = rememberVideoshotBitmaps(
        videoshot = enhancements.videoshot,
        active = true,
        urls = requestedUrls,
    )
    val activeChapter = remember(enhancements.viewPoints, targetPositionMs) {
        resolveActiveChapterLabelAtPosition(enhancements.viewPoints, targetPositionMs)
    }
    val statusLabel = activeSnapLabel ?: activeChapter
    val deltaSeconds = (targetPositionMs - originPositionMs) / 1000L
    val clockFont = rememberClockFont()
    val labelStyle = TextStyle(
        color = Color.White.copy(alpha = 0.66f),
        fontSize = 10.sp,
        fontFamily = clockFont,
        fontFeatureSettings = "tnum",
    )
    val textMeasurer = rememberTextMeasurer()

    Column(
        modifier = modifier.width(with(density) { stripWidthPx.toDp() }),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            color = FilmstripPillBg,
            contentColor = Color.White,
            shape = RoundedCornerShape(50),
        ) {
            FilmstripTimePillContent(
                targetPositionMs = targetPositionMs,
                deltaSeconds = deltaSeconds,
                statusLabel = statusLabel,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(FilmstripStripBg),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dimensions.stripHeightDp.dp),
            ) {
                val w = size.width
                val h = size.height
                val centerX = w / 2f
                val hasSheets = enhancements.videoshot?.isValid == true
                if (hasSheets) {
                    tiles.forEach { tile ->
                        val info = previewByTile[tile.tileIndex]
                        val bitmap = info?.let { bitmaps[it.first.toHttpsUrl()] }
                        if (bitmap != null && info != null && enhancements.videoshot != null) {
                            drawVideoshotFrame(
                                bitmap = bitmap,
                                videoshot = enhancements.videoshot,
                                spriteOffsetX = info.second,
                                spriteOffsetY = info.third,
                                dstLeft = tile.leftPx,
                                dstTop = 0f,
                                dstWidthPx = tile.widthPx,
                                dstHeightPx = h,
                                targetAspect = tileWidthPx / stripHeightPx.coerceAtLeast(1f),
                                videoAspectRatio = enhancements.videoAspectRatio,
                                widthFraction = (tile.widthPx / tileWidthPx).coerceIn(0.05f, 1f),
                            )
                        } else {
                            drawRect(
                                color = FilmstripPlaceholder,
                                topLeft = Offset(tile.leftPx, 0f),
                                size = Size(tile.widthPx, h),
                            )
                        }
                        drawLine(
                            color = Color.Black.copy(alpha = 0.3f),
                            start = Offset(tile.leftPx, 0f),
                            end = Offset(tile.leftPx, h),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                } else {
                    val subDivisions = 5
                    val subStepMs = (stepMs / subDivisions).coerceAtLeast(200L)
                    val subStepPx = tileWidthPx / subDivisions.toFloat()
                    val exactSubTick = targetPositionMs.toDouble() / subStepMs.toDouble()
                    val maxSubTick = floor(durationMs.toDouble() / subStepMs.toDouble()).toInt()
                    val halfVisible = (centerX / subStepPx).toDouble()
                    val firstTick = floor(exactSubTick - halfVisible - 1.0).toInt().coerceAtLeast(0)
                    val lastTick = ceil(exactSubTick + halfVisible + 1.0).toInt().coerceAtMost(maxSubTick)
                    val tickBaselineY = h - 5.dp.toPx()
                    for (tick in firstTick..lastTick) {
                        val x = centerX + ((tick.toDouble() - exactSubTick) * subStepPx).toFloat()
                        if (x < -24f || x > w + 24f) continue
                        val isMajor = tick % subDivisions == 0
                        val tickH = if (isMajor) h * 0.3f else h * 0.16f
                        drawLine(
                            color = if (isMajor) Color.White.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.28f),
                            start = Offset(x, tickBaselineY - tickH),
                            end = Offset(x, tickBaselineY),
                            strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        if (isMajor && x in 20f..(w - 20f)) {
                            val tickMs = (tick.toLong() * subStepMs).coerceIn(0L, durationMs)
                            val layout = textMeasurer.measure(formatDurationMillis(tickMs), labelStyle)
                            drawText(layout, topLeft = Offset(x - layout.size.width / 2f, 5.dp.toPx()))
                        }
                    }
                }

                // 顶部全局进度轨：底色、缓冲、章节刻度、当前拖动目标。
                if (durationMs > 0L) {
                    val trackY = 2.dp.toPx()
                    drawLine(
                        color = Color.White.copy(alpha = 0.24f),
                        start = Offset(0f, trackY),
                        end = Offset(w, trackY),
                        strokeWidth = 2.dp.toPx(),
                    )
                    val bufferedF = (bufferedPositionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.42f),
                        start = Offset(0f, trackY),
                        end = Offset(w * bufferedF, trackY),
                        strokeWidth = 2.dp.toPx(),
                    )
                    enhancements.viewPoints.forEach { vp ->
                        val f = (vp.fromMillis.toFloat() / durationMs).coerceIn(0f, 1f)
                        if (f in 0.005f..0.995f) {
                            drawLine(
                                color = Color.Black.copy(alpha = 0.55f),
                                start = Offset(w * f, 0f),
                                end = Offset(w * f, 5.dp.toPx()),
                                strokeWidth = 1.5.dp.toPx(),
                            )
                        }
                    }
                    val targetF = (targetPositionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    drawLine(
                        color = activeColor,
                        start = Offset(0f, trackY),
                        end = Offset(w * targetF, trackY),
                        strokeWidth = 2.dp.toPx(),
                    )
                }

                // 左右边缘暗角过渡与居中指针。
                val fadeWidth = 20.dp.toPx().coerceAtMost(w * 0.14f)
                if (fadeWidth > 1f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent),
                            startX = 0f,
                            endX = fadeWidth,
                        ),
                        topLeft = Offset.Zero,
                        size = Size(fadeWidth, h),
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)),
                            startX = w - fadeWidth,
                            endX = w,
                        ),
                        topLeft = Offset(w - fadeWidth, 0f),
                        size = Size(fadeWidth, h),
                    )
                }
                drawLine(
                    color = Color.Black.copy(alpha = 0.6f),
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, h),
                    strokeWidth = 3.5.dp.toPx(),
                )
                drawLine(
                    color = Color.White,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, h),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
    }
}

@Composable
private fun FilmstripTimePillContent(
    targetPositionMs: Long,
    deltaSeconds: Long,
    statusLabel: String?,
) {
    val clockFont = rememberClockFont()
    Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatDurationMillis(targetPositionMs),
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = clockFont, fontFeatureSettings = "tnum"),
                color = Color.White,
            )
            if (deltaSeconds != 0L) {
                val deltaText = if (deltaSeconds > 0) "+${deltaSeconds}s" else "${deltaSeconds}s"
                Text(
                    text = deltaText,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
            if (!statusLabel.isNullOrBlank()) {
                Text(
                    text = MetaSeparator + statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 弹幕热度山脊：画在轨道线与已播进度下层，向上隆起，HOT 段加粗。 */
fun DrawScope.drawProgressHeatRidge(
    samples: List<PbpRidgeSample>,
    startX: Float,
    spanPx: Float,
    centerY: Float,
    trackPx: Float,
    color: Color,
    fillPath: Path,
    linePath: Path,
) {
    if (samples.size < 2 || spanPx <= 0f) return
    val ridgeHeight = (centerY * 0.9f).coerceAtMost(18.dp.toPx()).coerceAtLeast(0f)
    fillPath.rewind()
    linePath.rewind()
    fillPath.moveTo(startX, centerY)
    samples.forEachIndexed { index, sample ->
        val weight = when (sample.density) {
            PbpRidgeDensity.QUIET -> sample.intensity * 0.78f
            PbpRidgeDensity.NORMAL -> sample.intensity
            PbpRidgeDensity.HOT -> (sample.intensity * 1.14f).coerceIn(0f, 1f)
        }.coerceIn(0f, 1f)
        val x = startX + spanPx * sample.fraction.coerceIn(0f, 1f)
        val y = centerY - ridgeHeight * weight
        fillPath.lineTo(x, y)
        if (index == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
    }
    fillPath.lineTo(startX + spanPx, centerY)
    fillPath.close()

    drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
            colors = listOf(color.copy(alpha = 0.2f), color.copy(alpha = 0.03f)),
            startY = (centerY - ridgeHeight).coerceAtLeast(0f),
            endY = centerY,
        ),
    )
    drawPath(path = linePath, color = color.copy(alpha = 0.42f), style = Stroke(trackPx * 0.7f, cap = StrokeCap.Round))
    for (index in 0 until samples.size - 1) {
        if (samples[index].density != PbpRidgeDensity.HOT && samples[index + 1].density != PbpRidgeDensity.HOT) continue
        val x1 = startX + spanPx * samples[index].fraction.coerceIn(0f, 1f)
        val x2 = startX + spanPx * samples[index + 1].fraction.coerceIn(0f, 1f)
        val h1 = ridgeHeight * hotSegmentWeight(samples[index])
        val h2 = ridgeHeight * hotSegmentWeight(samples[index + 1])
        drawLine(
            color = color.copy(alpha = 0.65f),
            start = Offset(x1, centerY - h1),
            end = Offset(x2, centerY - h2),
            strokeWidth = trackPx * 1.1f,
            cap = StrokeCap.Round,
        )
    }
}

private fun hotSegmentWeight(sample: PbpRidgeSample): Float =
    if (sample.density == PbpRidgeDensity.HOT) (sample.intensity * 1.14f).coerceIn(0f, 1f) else sample.intensity.coerceIn(0f, 1f)

/** 增强模式下的普通缩略图气泡（pendulum 开启且有雪碧图时附图，否则退回纯时间气泡；pendulum 角度仅在 graphicsLayer 读取）。 */
@Composable
fun SeekEnhancedBubble(
    enhancements: SeekBarEnhancements,
    targetPositionMs: Long,
    durationMs: Long,
    segmentLabel: String?,
    snapLabel: String?,
    bubbleContainer: Color,
    bubbleContent: Color,
    bubbleShape: androidx.compose.ui.graphics.Shape,
    tiltDegreesProvider: () -> Float,
    applyTilt: Boolean,
    textStyle: androidx.compose.ui.text.TextStyle,
    clockFont: androidx.compose.ui.text.font.FontFamily,
    segmentTextStyle: androidx.compose.ui.text.TextStyle,
    spacingHorizontal: androidx.compose.ui.unit.Dp,
    spacingVertical: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val previewInfo = remember(enhancements.videoshot, targetPositionMs, durationMs, enhancements.pendulumEnabled) {
        if (enhancements.pendulumEnabled) {
            enhancements.videoshot?.getPreviewInfo(targetPositionMs, durationMs)
        } else {
            null
        }
    }
    val previewUrls = remember(previewInfo) { listOfNotNull(previewInfo?.first) }
    val bitmaps = rememberVideoshotBitmaps(
        videoshot = if (enhancements.pendulumEnabled) enhancements.videoshot else null,
        active = enhancements.pendulumEnabled,
        urls = previewUrls,
    )
    val hasImage = previewInfo != null && bitmaps.containsKey(previewInfo.first.toHttpsUrl())

    Surface(
        color = bubbleContainer,
        contentColor = bubbleContent,
        shape = bubbleShape,
        modifier = modifier.then(
            if (applyTilt) {
                Modifier.graphicsLayer {
                    val tilt = tiltDegreesProvider()
                    if (kotlin.math.abs(tilt) > 0.01f) {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        rotationZ = tilt
                    }
                }
            } else {
                Modifier
            },
        ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (hasImage && previewInfo != null && enhancements.videoshot != null) {
                val bitmap = bitmaps[previewInfo.first.toHttpsUrl()]!!
                val aspect = enhancements.videoAspectRatio?.takeIf { it.isFinite() && it > 0.1f } ?: 16f / 9f
                val previewWidth = 128.dp
                val previewHeight = (previewWidth.value / aspect).coerceIn(56f, 128f).dp
                val targetAspect = previewWidth.value / previewHeight.value
                Canvas(
                    modifier = Modifier
                        .padding(top = spacingVertical)
                        .width(previewWidth)
                        .height(previewHeight)
                        .clip(RoundedCornerShape(4.dp)),
                ) {
                    drawVideoshotFrame(
                        bitmap = bitmap,
                        videoshot = enhancements.videoshot!!,
                        spriteOffsetX = previewInfo.second,
                        spriteOffsetY = previewInfo.third,
                        dstLeft = 0f,
                        dstTop = 0f,
                        dstWidthPx = size.width,
                        dstHeightPx = size.height,
                        targetAspect = targetAspect,
                        videoAspectRatio = enhancements.videoAspectRatio,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = spacingHorizontal, vertical = spacingVertical),
            ) {
                Text(
                    text = formatDurationMillis(targetPositionMs),
                    style = textStyle.copy(fontFamily = clockFont, fontFeatureSettings = "tnum"),
                )
                val trailing = snapLabel?.takeIf { it.isNotBlank() } ?: segmentLabel
                if (trailing != null) {
                    Text(
                        text = MetaSeparator + trailing,
                        style = segmentTextStyle,
                        color = bubbleContent.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
