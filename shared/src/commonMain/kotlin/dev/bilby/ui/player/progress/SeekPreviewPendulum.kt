// 二改新增：进度条预览惯性倾斜（移植自 BiliPai SeekPreviewPendulumController，时钟改用 KMP elapsedRealtimeMillis）
package dev.bilby.ui.player.progress

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import dev.bilby.elapsedRealtimeMillis
import dev.bilby.ui.theme.rememberReducedMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val PENDULUM_IDLE_RESET_MS = 85L

fun resolveSeekPreviewPendulumTiltDeg(
    velocityXPxPerSec: Float,
    density: Float,
    fineScrubbingActive: Boolean,
): Float {
    if (!velocityXPxPerSec.isFinite() || !density.isFinite() || density <= 0f) return 0f
    val velocityDpPerSec = velocityXPxPerSec / density
    val maxTilt = if (fineScrubbingActive) 1.75f else 3.5f
    return maxTilt * (velocityDpPerSec / (abs(velocityDpPerSec) + 900f))
}

@Stable
class SeekPreviewPendulumController(
    private val scope: CoroutineScope,
    private val densityProvider: () -> Float,
    private val reducedMotionProvider: () -> Boolean,
) {
    private val velocityTracker = VelocityTracker()
    private val tiltAnim = Animatable(0f)
    private var animJob: Job? = null
    private var idleResetJob: Job? = null
    private var lastTargetTilt: Float = 0f
    private var idleResetDeadlineMs: Long = 0L

    val tiltDegrees: Float
        get() = tiltAnim.value

    fun onDragStart() {
        velocityTracker.resetTracking()
        idleResetJob?.cancel()
        idleResetJob = null
        idleResetDeadlineMs = 0L
        animateToTilt(0f, force = true)
    }

    fun onDragMove(change: PointerInputChange, fineScrubbingActive: Boolean) {
        velocityTracker.addPosition(change.uptimeMillis, change.position)
        if (reducedMotionProvider()) {
            idleResetJob?.cancel()
            idleResetJob = null
            idleResetDeadlineMs = 0L
            animateToTilt(0f)
            return
        }
        val targetTilt = resolveSeekPreviewPendulumTiltDeg(
            velocityXPxPerSec = velocityTracker.calculateVelocity().x,
            density = densityProvider(),
            fineScrubbingActive = fineScrubbingActive,
        )
        animateToTilt(targetTilt)
        idleResetDeadlineMs = elapsedRealtimeMillis() + PENDULUM_IDLE_RESET_MS
        if (idleResetJob?.isActive != true) {
            idleResetJob = scope.launch {
                while (true) {
                    val remaining = idleResetDeadlineMs - elapsedRealtimeMillis()
                    if (remaining <= 0L) break
                    delay(remaining)
                }
                animateToTilt(0f, force = true)
            }
        }
    }

    fun onDragEnd() {
        velocityTracker.resetTracking()
        idleResetJob?.cancel()
        idleResetJob = null
        idleResetDeadlineMs = 0L
        animateToTilt(0f, force = true)
    }

    private fun animateToTilt(target: Float, force: Boolean = false) {
        if (!force && abs(target - lastTargetTilt) < 0.08f) return
        lastTargetTilt = target
        animJob?.cancel()
        val reducedMotion = reducedMotionProvider()
        animJob = scope.launch {
            if (reducedMotion) {
                tiltAnim.snapTo(0f)
            } else {
                tiltAnim.animateTo(
                    targetValue = target,
                    animationSpec = spring(visibilityThreshold = 0.05f),
                )
            }
        }
    }
}

@Composable
fun rememberSeekPreviewPendulumController(enabled: Boolean): SeekPreviewPendulumController {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val densityState by rememberUpdatedState(density)
    val reducedMotion = rememberReducedMotion() || !enabled
    val reducedMotionState by rememberUpdatedState(reducedMotion)
    return remember(scope) {
        SeekPreviewPendulumController(
            scope = scope,
            densityProvider = { densityState },
            reducedMotionProvider = { reducedMotionState },
        )
    }
}
