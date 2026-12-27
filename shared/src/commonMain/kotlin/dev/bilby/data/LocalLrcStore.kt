// 二改新增：听视频手动 LRC 歌词持久化存储（按 bvid + cid 区分分 P，存原始文本与解析结果）
package dev.bilby.data

import dev.bilby.BiliLog
import dev.bilby.player.SubtitleCue
import java.io.File
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 二改新增：一条按 P 保存的手动歌词。 */
data class LocalLrcEntry(
    val bvid: String,
    val cid: Long,
    val fileName: String,
    val savedAtMillis: Long,
    val rawBase64: String,
    val lyrics: LrcLyrics,
) {
    val hasLyrics: Boolean get() = lyrics.cues.isNotEmpty()
}

/** 二改新增：按键查询的手动 LRC JSON 存储。 */
class LocalLrcStore(
    private val file: File,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private var loaded = false
    private val _entries = MutableStateFlow<Map<LrcKey, LocalLrcEntry>>(emptyMap())
    val entries: StateFlow<Map<LrcKey, LocalLrcEntry>> = _entries.asStateFlow()

    /** 二改新增：读取指定 P 的手动歌词；无记录或 bvid/cid 无效时返回 null。 */
    fun entry(bvid: String, cid: Long): LocalLrcEntry? {
        if (bvid.isBlank() || cid <= 0L) return null
        return _entries.value[LrcKey(bvid, cid)]?.let { entry ->
            // 兼容旧版本已保存的未合并歌词，避免同时间戳 cue 再次引发列表 key 冲突。
            val merged = mergeSameTimeCues(entry.lyrics.cues)
            if (merged == entry.lyrics.cues) entry else entry.copy(lyrics = entry.lyrics.copy(cues = merged))
        }
    }

    suspend fun ensureLoaded() {
        if (loaded) return
        lock.withLock {
            if (loaded) return
            _entries.value = readFromDisk()
            loaded = true
        }
    }

    /** 二改新增：保存手动歌词。解析失败由调用方在保存前拦截，不覆盖已有有效歌词。 */
    suspend fun save(
        bvid: String,
        cid: Long,
        fileName: String,
        rawBytes: ByteArray,
        lyrics: LrcLyrics,
    ): Boolean {
        if (bvid.isBlank() || cid <= 0L || lyrics.cues.isEmpty()) return false
        return lock.withLock {
            ensureLoadedLocked()
            val entry = LocalLrcEntry(
                bvid = bvid,
                cid = cid,
                fileName = fileName,
                savedAtMillis = clock(),
                rawBase64 = Base64.getEncoder().encodeToString(rawBytes),
                lyrics = lyrics,
            )
            val next = _entries.value + (LrcKey(bvid, cid) to entry)
            if (!writeToDisk(next)) return@withLock false
            _entries.value = next
            true
        }
    }

    /** 二改新增：移除指定 P 的手动歌词，返回是否确有删除。 */
    suspend fun remove(bvid: String, cid: Long): Boolean = lock.withLock {
        ensureLoadedLocked()
        val key = LrcKey(bvid, cid)
        if (!_entries.value.containsKey(key)) return@withLock false
        val next = _entries.value - key
        if (!writeToDisk(next)) return@withLock false
        _entries.value = next
        true
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            _entries.value = readFromDiskBlocking()
            loaded = true
        }
    }

    private suspend fun readFromDisk(): Map<LrcKey, LocalLrcEntry> = withContext(Dispatchers.IO) {
        readFromDiskBlocking()
    }

    private fun readFromDiskBlocking(): Map<LrcKey, LocalLrcEntry> {
        if (!file.isFile) return emptyMap()
        return runCatching {
            json.decodeFromString<StoredLocalLrc>(file.readText())
                .items
                .filter { it.bvid.isNotBlank() && it.cid > 0L }
                .associateBy { LrcKey(it.bvid, it.cid) }
                .mapValues { (_, stored) -> stored.toEntry() }
        }.onFailure {
            BiliLog.w("Failed to read local lrc file=${file.name}", it)
        }.getOrDefault(emptyMap())
    }

    private suspend fun writeToDisk(entries: Map<LrcKey, LocalLrcEntry>): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            if (entries.isEmpty()) {
                temp.delete()
                file.delete()
                return@runCatching
            }
            val payload = StoredLocalLrc(
                version = STORE_VERSION,
                items = entries.values
                    .sortedByDescending { it.savedAtMillis }
                    .map { it.toStored() },
            )
            temp.writeText(json.encodeToString(StoredLocalLrc.serializer(), payload))
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText())
                temp.delete()
            }
        }.onFailure {
            BiliLog.w("Failed to write local lrc file=${file.name}", it)
        }.isSuccess
    }

    @Serializable
    private data class StoredLocalLrc(
        val version: Int = STORE_VERSION,
        val items: List<StoredLrcEntry> = emptyList(),
    )

    @Serializable
    private data class StoredLrcEntry(
        val bvid: String = "",
        val cid: Long = 0L,
        val fileName: String = "",
        val savedAtMillis: Long = 0L,
        val rawBase64: String = "",
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val by: String = "",
        val offsetMillis: Long = 0L,
        val cues: List<StoredCue> = emptyList(),
    )

    @Serializable
    private data class StoredCue(
        val fromMillis: Long = 0L,
        val toMillis: Long = 0L,
        val text: String = "",
    )

    private fun LocalLrcEntry.toStored() = StoredLrcEntry(
        bvid = bvid,
        cid = cid,
        fileName = fileName,
        savedAtMillis = savedAtMillis,
        rawBase64 = rawBase64,
        title = lyrics.title,
        artist = lyrics.artist,
        album = lyrics.album,
        by = lyrics.by,
        offsetMillis = lyrics.offsetMillis,
        cues = lyrics.cues.map { StoredCue(it.fromMillis, it.toMillis, it.text) },
    )

    private fun StoredLrcEntry.toEntry() = LocalLrcEntry(
        bvid = bvid,
        cid = cid,
        fileName = fileName,
        savedAtMillis = savedAtMillis,
        rawBase64 = rawBase64,
        lyrics = LrcLyrics(
            title = title,
            artist = artist,
            album = album,
            by = by,
            offsetMillis = offsetMillis,
            cues = mergeSameTimeCues(cues.map { SubtitleCue(it.fromMillis, it.toMillis, it.text) }),
        ),
    )

    private companion object {
        const val STORE_VERSION = 1
    }
}

/** 二改新增：手动歌词唯一键，按视频 + 分 P 隔离。 */
data class LrcKey(val bvid: String, val cid: Long)
