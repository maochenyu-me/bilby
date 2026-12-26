package dev.bilby.ui.player.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressScrubPolicyTest {
    private val configAllOn = ProgressScrubConfig(fineScrubbingEnabled = true, snapAndOriginCancelEnabled = true)

    @Test
    fun fineScrubbingUsesHysteresisThresholds() {
        assertFalse(resolveFineScrubbingActive(false, true, 35.9f, 36f, 12f))
        assertTrue(resolveFineScrubbingActive(false, true, 36f, 36f, 12f))
        assertTrue(resolveFineScrubbingActive(true, true, 20f, 36f, 12f))
        assertFalse(resolveFineScrubbingActive(true, true, 12f, 36f, 12f))
        assertFalse(resolveFineScrubbingActive(false, false, 100f, 36f, 12f))
    }

    @Test
    fun fineScrubMapsFullWidthToQuarterWindow() {
        // 600s 时长，25% 窗口为 150s；全宽 1000px 内右移 100px 对应 +15s。
        val pos = resolveFineScrubPositionMs(
            anchorPositionMs = 300_000L,
            anchorTouchX = 100f,
            currentTouchX = 200f,
            containerWidthPx = 1000f,
            durationMs = 600_000L,
        )
        assertEquals(315_000L, pos)
    }

    @Test
    fun fineScrubExitKeepsContinuousAnchor() {
        val session = ProgressScrubSession()
        session.start(100_000L, touchX = 100f, touchY = 300f, containerWidthPx = 1000f, durationMs = 600_000L, relativeDragEnabled = true)
        // 上滑 50px 进入精准（enter=40px）
        val fine = session.update(100f, 250f, 1000f, 600_000L, configAllOn, 40f, 10f, emptyList(), "cancel")
        assertTrue(fine.enteredFineScrubbing)
        // 退出精准后改相对锚点续滑，不应跳回手指绝对 X 对应的时刻
        val exited = session.update(100f, 295f, 1000f, 600_000L, configAllOn, 40f, 10f, emptyList(), "cancel")
        assertFalse(exited.fineScrubbingActive)
        assertEquals(fine.targetPositionMs, exited.targetPositionMs)
    }

    @Test
    fun originCancelOnlyAfterLeavingOrigin() {
        val session = ProgressScrubSession()
        session.start(100_000L, touchX = 100f, touchY = 200f, containerWidthPx = 1000f, durationMs = 600_000L, relativeDragEnabled = true)
        // 未离开阈值(8s)就回到原点不算取消（相对位移：先向右 3s 再向左 3s）
        val touchDelta3s = (3_000.0 / 600_000.0 * 1000.0).toFloat()
        session.update(100f + touchDelta3s, 200f, 1000f, 600_000L, configAllOn, 40f, 10f, emptyList(), "cancel")
        val nearOrigin = session.update(100f, 200f, 1000f, 600_000L, configAllOn, 40f, 10f, emptyList(), "cancel")
        assertFalse(nearOrigin.cancelledAtOrigin)

        // 向右离开超过 8s，再回到原点容差(5s)内 => 取消
        val touchDelta20s = (20_000.0 / 600_000.0 * 1000.0).toFloat()
        val away = session.update(100f + touchDelta20s, 200f, 1000f, 600_000L, configAllOn, 40f, 10f, emptyList(), "cancel")
        assertFalse(away.cancelledAtOrigin)
        val cancel = session.update(100f + touchDelta3s, 200f, 1000f, 600_000L, configAllOn, 40f, 10f, emptyList(), "cancel")
        assertTrue(cancel.cancelledAtOrigin)
        assertEquals("cancel", cancel.snapLabel)
        assertNull(session.resolveCommitPositionMs())

        // 取消态下再拖走可恢复跳转
        val resumed = session.update(100f + touchDelta20s * 2, 200f, 1000f, 600_000L, configAllOn, 40f, 10f, emptyList(), "cancel")
        assertFalse(resumed.cancelledAtOrigin)
        assertNotNull(session.resolveCommitPositionMs())
    }

    @Test
    fun snapAppliesInNormalModeButNotFineMode() {
        val snaps = listOf(ProgressScrubSnapPoint(60_000L, ProgressScrubSnapKind.CHAPTER, "第一章"))
        val snapped = resolveProgressScrubTarget(
            rawTargetPositionMs = 62_500L,
            originPositionMs = 0L,
            durationMs = 600_000L,
            hasLeftOrigin = true,
            fineScrubbingActive = false,
            snapAndOriginCancelEnabled = true,
            snapPoints = snaps,
            originCancelLabel = "cancel",
        )
        assertEquals(60_000L, snapped.positionMs)
        assertEquals(ProgressScrubSnapKind.CHAPTER, snapped.snapKind)

        val fine = resolveProgressScrubTarget(
            rawTargetPositionMs = 62_500L,
            originPositionMs = 0L,
            durationMs = 600_000L,
            hasLeftOrigin = true,
            fineScrubbingActive = true,
            snapAndOriginCancelEnabled = true,
            snapPoints = snaps,
            originCancelLabel = "cancel",
        )
        assertEquals(62_500L, fine.positionMs)
        assertEquals(ProgressScrubSnapKind.NONE, fine.snapKind)
    }

    @Test
    fun extractSnapPointsDropsPeaksNearChapters() {
        val duration = 600_000L
        val chapters = listOf(SeekViewPoint("开场", 50_000L, 120_000L))
        val peaks = listOf(
            PbpRidgeSample(0f, 0.1f, PbpRidgeDensity.QUIET),
            PbpRidgeSample(50_800f / duration, 0.9f, PbpRidgeDensity.HOT), // 距章节 0.13% < 1.5%
            PbpRidgeSample(0.5f, 0.2f, PbpRidgeDensity.NORMAL),
            PbpRidgeSample(0.85f, 0.95f, PbpRidgeDensity.HOT), // 独立高能点
            PbpRidgeSample(0.86f, 0.94f, PbpRidgeDensity.HOT),
        )
        val points = extractProgressSnapPoints(duration, chapters, peaks, "章节", "高能时刻")
        val chaptersOnly = points.filter { it.kind == ProgressScrubSnapKind.CHAPTER }
        val highlights = points.filter { it.kind == ProgressScrubSnapKind.PEAK_HIGHLIGHT }
        assertEquals(1, chaptersOnly.size)
        assertEquals("开场", chaptersOnly[0].label)
        assertEquals(1, highlights.size)
        assertTrue(kotlin.math.abs(highlights[0].positionMs - 510_000L) < 2_000L)
    }

    @Test
    fun touchMappingRespectsThumbInset() {
        assertEquals(0L, resolveSeekPositionFromTouch(24f, 1024f, 100_000L, insetPx = 24f))
        assertEquals(50_000L, resolveSeekPositionFromTouch(512f, 1024f, 100_000L, insetPx = 24f))
        assertEquals(100_000L, resolveSeekPositionFromTouch(1000f, 1024f, 100_000L, insetPx = 24f))
    }

    @Test
    fun filmstripAndCropHelpersBehaveAsExpected() {
        val portrait = resolveFilmstripDimensions(360f, null, 9f / 16f)
        val landscape = resolveFilmstripDimensions(360f, null, 16f / 9f)
        assertTrue(portrait.stripHeightDp > landscape.stripHeightDp)
        assertTrue(portrait.tileWidthDp < landscape.tileWidthDp)

        val crop = resolveSeekPreviewSourceCrop(160, 90, 9f / 16f)
        assertEquals(51, crop.width)
        assertEquals(90, crop.height)
        assertEquals(54, crop.offsetX)
        val landscapeCrop = resolveSeekPreviewSourceCrop(160, 90, 16f / 9f)
        assertEquals(160, landscapeCrop.width)
        assertEquals(0, landscapeCrop.offsetX)
    }

    @Test
    fun heatPolicyNormalizesAndRanksDensity() {
        val values = buildDanmakuDensityValues(listOf(0L, 500L, 3_000L, 65_000L), durationSeconds = 120L, stepSeconds = 2)
        assertEquals(2f, values[0], 0.001f) // 0s 与 0.5s 都落在第 0 桶（0..2s）
        val samples = buildPbpRidgeSamples(PbpProgressData(stepSeconds = 2, values = listOf(1f, 2f, 4f)), durationMs = 12_000L)
        assertEquals(3, samples.size)
        assertEquals(1.0f, samples[2].intensity, 0.001f)
        assertEquals(PbpRidgeDensity.HOT, samples[2].density)
        assertEquals(0.5f, samples[1].intensity, 0.001f)
        assertEquals(PbpRidgeDensity.NORMAL, samples[1].density)
        assertEquals(PbpRidgeDensity.HOT, resolvePbpRidgeDensity(0.7f))
        assertEquals(PbpRidgeDensity.QUIET, resolvePbpRidgeDensity(0.29f))
    }

    @Test
    fun pendulumTiltIsSignedAndHalvesInFineMode() {
        val normal = resolveSeekPreviewPendulumTiltDeg(900f * 3f, 1f, false)
        val fine = resolveSeekPreviewPendulumTiltDeg(900f * 3f, 1f, true)
        assertTrue(normal > 0f)
        assertEquals(normal / 2f, fine, 0.001f)
        assertEquals(0f, resolveSeekPreviewPendulumTiltDeg(Float.NaN, 3f, false), 0.001f)
    }
}
