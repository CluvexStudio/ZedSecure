@file:OptIn(ExperimentalForeignApi::class)

package dev.cluvex.zedsecure.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

@Composable
actual fun rememberGlassTilt(enabled: Boolean): State<Float> {
    val angle = remember { mutableFloatStateOf(GlassLightAngle) }
    val manager = remember { CMMotionManager() }
    LifecycleResumeEffect(enabled) {
        if (!enabled || !manager.deviceMotionAvailable) {
            angle.floatValue = GlassLightAngle
            return@LifecycleResumeEffect onPauseOrDispose { }
        }
        manager.deviceMotionUpdateInterval = 1.0 / 30.0
        manager.startDeviceMotionUpdatesToQueue(NSOperationQueue.mainQueue) { motion, _ ->
            val gravity = motion?.gravity ?: return@startDeviceMotionUpdatesToQueue
            gravity.useContents {
                val roll = (atan2(-x, sqrt(y * y + z * z)) * 180.0 / PI).toFloat()
                val target = (GlassLightAngle + roll * 1.5f).coerceIn(-45f, 135f)
                angle.floatValue = angle.floatValue * 0.8f + target * 0.2f
            }
        }
        onPauseOrDispose { manager.stopDeviceMotionUpdates() }
    }
    return angle
}
