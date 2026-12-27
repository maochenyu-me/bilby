package dev.bilby.data

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本地 LRC 解析、解码、按 bvid + cid 持久化的回归测试。 */
class LocalLrcTest {

    @Test
    fun `标准 LRC 支持多时间标签与元信息`() {
        val text = """
            [ti:测试歌曲]
            [ar:歌手]
            [offset:500]
            [00:01.00][00:10.50]重复歌词
            [00:05.250]第二句
            [00:08.1]<00:08.10>增强<00:08.80>歌词
        """.trimIndent()

        val result = LrcParser.parse(text)
        assertTrue(result is LrcParseResult.Success)
        val lyrics = (result as LrcParseResult.Success).lyrics
        assertEquals("测试歌曲", lyrics.title)
        assertEquals("歌手", lyrics.artist)
        assertEquals(500L, lyrics.offsetMillis)
        assertEquals(
            listOf(500L, 4_750L, 7_600L, 10_000L),
            lyrics.cues.map { it.fromMillis },
        )
        assertEquals("重复歌词", lyrics.cues[0].text)
        assertEquals("第二句", lyrics.cues[1].text)
        assertEquals("增强歌词", lyrics.cues[2].text)
        assertEquals("重复歌词", lyrics.cues[3].text)
        assertEquals(7_600L, lyrics.cues[1].toMillis)
    }

    @Test
    fun `同一时间戳的多行歌词合并为一句且 fromMillis 唯一递增`() {
        val text = """
            [03:52.316]监制：依酱
            [03:52.316]企宣：李喆渊
            [03:54.616]出品人：赵宗
        """.trimIndent()

        val result = LrcParser.parse(text)
        assertTrue(result is LrcParseResult.Success)
        val cues = (result as LrcParseResult.Success).lyrics.cues
        assertEquals(2, cues.size)
        assertEquals(232_316L, cues[0].fromMillis)
        assertEquals("监制：依酱\n企宣：李喆渊", cues[0].text)
        assertEquals(234_616L, cues[0].toMillis)
        assertTrue(cues.zipWithNext().all { (a, b) -> a.fromMillis < b.fromMillis })
    }

    @Test
    fun `无时间标签和空正文给出明确错误`() {
        assertEquals(LrcParseError.NoTimedLines, (LrcParser.parse("没有时间") as LrcParseResult.Failure).error)
        assertEquals(LrcParseError.NoLyrics, (LrcParser.parse("[00:01.00]") as LrcParseResult.Failure).error)
        assertEquals(LrcParseError.Empty, (LrcParser.parse("  ") as LrcParseResult.Failure).error)
    }

    @Test
    fun `解码识别 UTF-8 BOM、UTF-16 和 GB18030`() {
        val text = "[00:01.00]中文歌词"
        val utf8 = LrcDecoder.decode(text.toByteArray(StandardCharsets.UTF_8))
        assertTrue(utf8 is LrcDecodeResult.Success)
        assertEquals(text, (utf8 as LrcDecodeResult.Success).text)

        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(StandardCharsets.UTF_8)
        assertTrue(LrcDecoder.decode(utf8Bom) is LrcDecodeResult.Success)

        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(StandardCharsets.UTF_16LE)
        assertEquals(text, (LrcDecoder.decode(utf16Le) as LrcDecodeResult.Success).text)

        val gb = LrcDecoder.decode(text.toByteArray(charset("GBK")))
        assertTrue(gb is LrcDecodeResult.Success)
        assertEquals(text, (gb as LrcDecodeResult.Success).text)
    }

    @Test
    fun `按 bvid 与 cid 独立保存、读取、移除`() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("bilby-lrc-test").toFile()
        try {
            val file = File(dir, "local-lrc.json")
            val store = LocalLrcStore(file = file, clock = { 1234L })
            val lyrics = (LrcParser.parse("[00:01.00]歌词") as LrcParseResult.Success).lyrics
            val raw = "[00:01.00]歌词".toByteArray(StandardCharsets.UTF_8)

            assertTrue(store.save("BV1", 100L, "a.lrc", raw, lyrics))
            assertTrue(store.save("BV1", 200L, "b.lrc", raw, lyrics))
            assertFalse(store.save("", 100L, "a.lrc", raw, lyrics))
            assertNull(store.entry("BV1", 300L))

            val reloaded = LocalLrcStore(file = file)
            reloaded.ensureLoaded()
            val entry = reloaded.entry("BV1", 100L)
            assertNotNull(entry)
            assertEquals("a.lrc", entry!!.fileName)
            assertEquals(1, entry.lyrics.cues.size)
            assertEquals(Base64.getEncoder().encodeToString(raw), entry.rawBase64)

            assertTrue(reloaded.remove("BV1", 100L))
            assertNull(reloaded.entry("BV1", 100L))
            assertNotNull(reloaded.entry("BV1", 200L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `旧版本已保存的同时间戳歌词读取时自动合并`() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("bilby-lrc-legacy").toFile()
        try {
            val file = File(dir, "local-lrc.json")
            val store = LocalLrcStore(file = file)
            val raw = "[00:01.00]第一行\n[00:01.00]第二行".toByteArray(StandardCharsets.UTF_8)
            val legacyLyrics = LrcLyrics(
                cues = listOf(
                    dev.bilby.player.SubtitleCue(1_000L, 1_001L, "第一行"),
                    dev.bilby.player.SubtitleCue(1_000L, 2_000L, "第二行"),
                ),
            )
            assertTrue(store.save("BV1", 100L, "legacy.lrc", raw, legacyLyrics))
            val entry = store.entry("BV1", 100L)
            assertEquals(1, entry!!.lyrics.cues.size)
            assertEquals("第一行\n第二行", entry.lyrics.cues[0].text)
            assertEquals(2_000L, entry.lyrics.cues[0].toMillis)
        } finally {
            dir.deleteRecursively()
        }
    }
}
