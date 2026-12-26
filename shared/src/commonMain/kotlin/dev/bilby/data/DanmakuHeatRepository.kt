// 二改新增：全片分段弹幕热度仓库（官方 pbp 接口已失效，按 BiliPai 本地分桶方案构建，并发限 3）
package dev.bilby.data

import dev.bilby.BiliLog
import dev.bilby.api.BiliResult
import dev.bilby.danmaku.DanmakuRepository
import dev.bilby.ui.player.progress.PbpProgressData
import dev.bilby.ui.player.progress.buildDanmakuDensityValues
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.coroutineContext

class DanmakuHeatRepository(private val danmakuRepository: DanmakuRepository) {
    private val cache = ExpiringLruCache<Long, PbpProgressData>(
        maxSize = CACHE_SIZE,
        ttlNanos = CACHE_TTL_NANOS,
    )

    suspend fun getHeat(cid: Long, durationMs: Long): PbpProgressData? {
        if (cid <= 0L || durationMs <= 0L) return null
        cache.get(cid)?.let { return it }

        val durationSeconds = durationMs / 1000L
        val segmentCount = ((durationMs + SEGMENT_LENGTH_MILLIS - 1L) / SEGMENT_LENGTH_MILLIS)
            .toInt()
            .coerceAtLeast(1)
        val semaphore = Semaphore(MAX_SEGMENT_PARALLELISM)
        val results = coroutineScope {
            (1..segmentCount).map { segmentIndex ->
                async {
                    semaphore.withPermit { danmakuRepository.getSegment(cid, segmentIndex) }
                }
            }.map { it.await() }
        }
        coroutineContext.ensureActive()

        val okSegments = results.mapNotNull { (it as? BiliResult.Ok)?.value }
        if (okSegments.isEmpty()) {
            BiliLog.w("弹幕热度分段全部拉取失败 cid=$cid segments=$segmentCount")
            return null
        }
        val positions = ArrayList<Long>()
        okSegments.forEach { segment ->
            segment.normal.forEach { positions.add(it.playTimeMillis) }
        }
        val values = buildDanmakuDensityValues(positions, durationSeconds)
        if (values.all { it == 0f }) return null
        val stepSeconds = (durationSeconds / 240).coerceIn(2L, 10L).toInt()
        val data = PbpProgressData(stepSeconds = stepSeconds, values = values)
        cache.put(cid, data)
        return data
    }

    private companion object {
        const val SEGMENT_LENGTH_MILLIS = 360_000L
        const val MAX_SEGMENT_PARALLELISM = 3
        const val CACHE_SIZE = 6
        const val CACHE_TTL_NANOS = 5L * 60L * 1_000_000_000L
    }
}
