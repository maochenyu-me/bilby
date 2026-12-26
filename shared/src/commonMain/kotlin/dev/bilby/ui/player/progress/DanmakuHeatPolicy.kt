// 二改新增：弹幕热度山脊与峰值磁吸的纯数据策略（移植自 BiliPai PbpProgressPolicy）
package dev.bilby.ui.player.progress

data class PbpProgressData(
    val stepSeconds: Int,
    val values: List<Float>,
)

enum class PbpRidgeDensity {
    QUIET,
    NORMAL,
    HOT,
}

data class PbpRidgeSample(
    val fraction: Float,
    val intensity: Float,
    val density: PbpRidgeDensity,
)

fun normalizePbpProgressValues(values: List<Float>): List<Float> {
    if (values.isEmpty()) return emptyList()
    val peak = values.maxOrNull()?.takeIf { it > 0f } ?: return values.map { 0f }
    return values.map { value -> (value / peak).coerceIn(0f, 1f) }
}

fun resolvePbpRidgeDensity(normalizedIntensity: Float): PbpRidgeDensity {
    val value = normalizedIntensity.coerceIn(0f, 1f)
    return when {
        value < 0.30f -> PbpRidgeDensity.QUIET
        value < 0.70f -> PbpRidgeDensity.NORMAL
        else -> PbpRidgeDensity.HOT
    }
}

/** 把全片弹幕出现时间按秒桶聚合成计数序列（桶大小目标约 240 个采样点）。 */
fun buildDanmakuDensityValues(
    positionsMs: List<Long>,
    durationSeconds: Long,
    stepSeconds: Int = (durationSeconds / 240).coerceIn(2L, 10L).toInt(),
): List<Float> {
    if (durationSeconds <= 0L || stepSeconds <= 0) return emptyList()
    val bucketCount = ((durationSeconds + stepSeconds - 1L) / stepSeconds).toInt().coerceAtLeast(1)
    val counts = FloatArray(bucketCount)
    for (positionMs in positionsMs) {
        if (positionMs < 0L) continue
        val index = (positionMs / 1000L / stepSeconds).toInt()
        if (index < bucketCount) counts[index] += 1f
    }
    return counts.toList()
}

fun buildPbpRidgeSamples(
    data: PbpProgressData,
    durationMs: Long,
): List<PbpRidgeSample> {
    if (data.stepSeconds <= 0 || durationMs <= 0L || data.values.isEmpty()) return emptyList()
    val normalizedValues = normalizePbpProgressValues(data.values)
    val stepMs = data.stepSeconds * 1000L
    return normalizedValues.mapIndexed { index, intensity ->
        val sampleTimeMs = index * stepMs
        PbpRidgeSample(
            fraction = (sampleTimeMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
            intensity = intensity.coerceIn(0f, 1f),
            density = resolvePbpRidgeDensity(intensity),
        )
    }
}
