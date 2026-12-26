// 二改新增：进度条预览雪碧图仓库与 DTO（参考 BiliPai VideoshotResponse）
package dev.bilby.data

import dev.bilby.BiliLog
import dev.bilby.api.BiliClient
import dev.bilby.api.BiliConstants
import dev.bilby.api.BiliResult
import dev.bilby.api.getData
import dev.bilby.api.pathOnly
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
data class VideoshotData(
    val pvdata: String = "",
    @SerialName("img_x_len") val imgXLen: Int = 10,
    @SerialName("img_y_len") val imgYLen: Int = 10,
    @SerialName("img_x_size") val imgXSize: Int = 160,
    @SerialName("img_y_size") val imgYSize: Int = 90,
    val image: List<String> = emptyList(),
    val index: List<Long> = emptyList(),
) {
    val isValid: Boolean
        get() = image.isNotEmpty() && imgXLen > 0 && imgYLen > 0 && imgXSize > 0 && imgYSize > 0

    fun resolveTimelineMs(durationMs: Long? = null): List<Long>? {
        if (index.isEmpty()) return null
        val rawTimeline = index.map { it.coerceAtLeast(0L) }
        val lastPoint = rawTimeline.lastOrNull() ?: return null
        val shouldConvertSeconds = durationMs != null &&
            durationMs > 0L &&
            lastPoint > 0L &&
            lastPoint < durationMs / 2L
        return if (shouldConvertSeconds) rawTimeline.map { it * 1000L } else rawTimeline
    }

    fun resolvePreviewFrameIndex(positionMs: Long, durationMs: Long? = null): Int? {
        if (image.isEmpty()) return null
        val perImage = imgXLen * imgYLen
        if (perImage <= 0) return null
        val totalFrames = image.size * perImage
        if (totalFrames <= 0) return null
        val safePositionMs = positionMs.coerceAtLeast(0L)
        val timelineMs = resolveTimelineMs(durationMs)
        if (timelineMs != null) {
            var low = 0
            var high = timelineMs.size - 1
            var resultIndex = 0
            while (low <= high) {
                val mid = (low + high) / 2
                if (timelineMs[mid] <= safePositionMs) {
                    resultIndex = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            return resultIndex.coerceIn(0, totalFrames - 1)
        }
        val safeDurationMs = durationMs?.coerceAtLeast(0L) ?: 0L
        if (safeDurationMs <= 0L) return null
        val ratio = (safePositionMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
        return (ratio * (totalFrames - 1)).roundToInt().coerceIn(0, totalFrames - 1)
    }

    /** @return Triple(雪碧图 URL, 格内 X 偏移像素, 格内 Y 偏移像素) */
    fun getPreviewInfo(positionMs: Long, durationMs: Long? = null): Triple<String, Int, Int>? {
        val perImage = imgXLen * imgYLen
        if (image.isEmpty() || perImage <= 0) return null
        val frameIndex = resolvePreviewFrameIndex(positionMs, durationMs) ?: return null
        val imageIndex = frameIndex / perImage
        if (imageIndex !in image.indices) return null
        val localIndex = frameIndex % perImage
        val row = localIndex / imgXLen
        val col = localIndex % imgXLen
        return Triple(image[imageIndex], col * imgXSize, row * imgYSize)
    }
}

class SeekPreviewRepository(private val client: BiliClient) {
    private val cache = ExpiringLruCache<Pair<String, Long>, VideoshotData>(
        maxSize = CACHE_SIZE,
        ttlNanos = CACHE_TTL_NANOS,
    )

    suspend fun getVideoshot(bvid: String, cid: Long): VideoshotData? {
        if (bvid.isBlank() || cid <= 0L) return null
        val key = bvid to cid
        cache.get(key)?.let { return it }
        val url = VIDEO_SHOT_URL
        return try {
            when (val result = client.getData<VideoshotData>(
                url,
                params = mapOf("bvid" to bvid, "cid" to cid.toString(), "index" to "1"),
            )) {
                is BiliResult.Ok -> {
                    val data = result.value.takeIf { it.isValid }
                    if (data != null) cache.put(key, data)
                    data
                }
                is BiliResult.ApiError -> {
                    BiliLog.w("雪碧图接口失败 url=${url.pathOnly()} code=${result.code} message=${result.message}")
                    null
                }
                is BiliResult.Failure -> {
                    BiliLog.w("雪碧图请求异常 url=${url.pathOnly()}", result.cause)
                    null
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) {
            BiliLog.w("雪碧图解析异常 url=${url.pathOnly()}", e)
            null
        }
    }

    private companion object {
        const val VIDEO_SHOT_URL = "${BiliConstants.WEB_HOST}/x/player/videoshot"
        const val CACHE_SIZE = 20
        const val CACHE_TTL_NANOS = 5L * 60L * 1_000_000_000L
    }
}
