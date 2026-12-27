// 二改新增：听视频手动 LRC 歌词解析器（无外部依赖，覆盖常见 LRC 写法）
package dev.bilby.data

import dev.bilby.player.SubtitleCue

/** 二改新增：LRC 解析失败的原因，界面按类型给出明确提示。 */
sealed interface LrcParseError {
    data object Empty : LrcParseError
    data object TooLarge : LrcParseError
    data object NoTimedLines : LrcParseError
    data object NoLyrics : LrcParseError
    data object InvalidEncoding : LrcParseError
}

/** 二改新增：解析结果。失败时带原因，不静默变成空歌词。 */
sealed interface LrcParseResult {
    data class Success(val lyrics: LrcLyrics) : LrcParseResult
    data class Failure(val error: LrcParseError) : LrcParseResult
}

/** 二改新增：解析后的 LRC 歌词，保留元信息与可直接给歌词视图使用的 cues。 */
data class LrcLyrics(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val by: String = "",
    val offsetMillis: Long = 0L,
    val cues: List<SubtitleCue>,
) {
    val isEmpty: Boolean get() = cues.isEmpty()
}

/**
 * 二改新增：解析 LRC 原始文本。
 *
 * 兼容：标准 `[mm:ss]` / `[mm:ss.x]` / `[mm:ss.xx]` / `[mm:ss.xxx]`、一行多时间标签、
 * 增强 LRC 行尾 `<mm:ss.xx>` 标签、`[ti:]` `[ar:]` `[al:]` `[by:]` `[offset:]` 元信息。
 * `offset` 正数表示歌词提前显示，负数表示延后，与主流播放器一致。
 */
object LrcParser {
    /** 单文件字符数上限：避免误选超大文本导致解析与持久化异常。 */
    const val DEFAULT_MAX_CHARS = 500_000

    private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val META_TAG = Regex("""^\[([a-zA-Z]+):(.*)]$""")
    private val ENHANCED_TIME_TAG = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    fun parse(text: String, maxChars: Int = DEFAULT_MAX_CHARS): LrcParseResult {
        val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.length > maxChars) return LrcParseResult.Failure(LrcParseError.TooLarge)
        if (normalized.isBlank()) return LrcParseResult.Failure(LrcParseError.Empty)

        var title = ""
        var artist = ""
        var album = ""
        var by = ""
        var offset = 0L

        val entries = mutableListOf<RawLine>()
        var order = 0
        for (rawLine in normalized.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val meta = META_TAG.matchEntire(line)
            if (meta != null && TIME_TAG.find(line) == null) {
                val key = meta.groupValues[1].lowercase()
                val value = meta.groupValues[2].trim()
                when (key) {
                    "ti" -> title = value
                    "ar" -> artist = value
                    "al" -> album = value
                    "by" -> by = value
                    "offset" -> value.toLongOrNull()?.let { offset = it }
                }
                continue
            }

            val timeTags = TIME_TAG.findAll(line).toList()
            if (timeTags.isEmpty()) continue
            val lyricText = ENHANCED_TIME_TAG.replace(line.substring(timeTags.last().range.last + 1), "")
                .trim()
            if (lyricText.isEmpty()) continue
            timeTags.forEach { match ->
                val millis = parseTimeMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                if (millis != null) entries.add(RawLine(millis, lyricText, order++))
            }
        }

        if (entries.isEmpty()) {
            val hasTimeTags = TIME_TAG.containsMatchIn(normalized)
            return LrcParseResult.Failure(if (hasTimeTags) LrcParseError.NoLyrics else LrcParseError.NoTimedLines)
        }

        // 正 offset 提前显示：时间整体减 offset；负数延后：时间整体加。
        val adjusted = entries
            .map { RawLine((it.timeMillis - offset).coerceAtLeast(0L), it.text, it.order) }
            .sortedWith(compareBy<RawLine> { it.timeMillis }.thenBy { it.order })

        val cues = mergeSameTimeCues(adjusted.map { SubtitleCue(it.timeMillis, it.timeMillis + 1L, it.text) })
        return LrcParseResult.Success(
            LrcLyrics(
                title = title,
                artist = artist,
                album = album,
                by = by,
                offsetMillis = offset,
                cues = cues,
            ),
        )
    }

    private fun parseTimeMillis(minutes: String, seconds: String, fraction: String?): Long? {
        val m = minutes.toLongOrNull() ?: return null
        val s = seconds.toLongOrNull() ?: return null
        if (s >= 60L) return null
        val millis = when (fraction?.length ?: 0) {
            0 -> 0L
            1 -> (fraction!!.toLongOrNull() ?: return null) * 100L
            2 -> (fraction!!.toLongOrNull() ?: return null) * 10L
            else -> (fraction!!.take(3).toLongOrNull() ?: return null)
        }
        return (m * 60_000L + s * 1_000L + millis).coerceAtLeast(0L)
    }

    private data class RawLine(val timeMillis: Long, val text: String = "", val order: Int = 0)
}

/** 二改新增：把相同时间戳的歌词行按原顺序合并成一句（多行文本），保证 fromMillis 严格递增。 */
fun mergeSameTimeCues(cues: List<SubtitleCue>): List<SubtitleCue> {
    if (cues.isEmpty()) return emptyList()
    val grouped = linkedMapOf<Long, MutableList<String>>()
    for (cue in cues) {
        grouped.getOrPut(cue.fromMillis) { mutableListOf() }.add(cue.text)
    }
    val merged = grouped.entries.toList()
    return merged.mapIndexed { index, entry ->
        val to = if (index + 1 < merged.size) merged[index + 1].key else entry.key + 1_000L
        SubtitleCue(fromMillis = entry.key, toMillis = to, text = entry.value.joinToString("\n"))
    }
}
