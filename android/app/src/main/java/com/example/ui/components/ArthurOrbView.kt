package com.example.ui.components

import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.example.R
import com.example.ui.theme.OmniGptThemeTokens
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class ArthurOrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

/**
 * High-definition 60fps 7,200-dot 3D particle-mesh wave sphere (75 latitude rings x 96 meridians)
 * rendered on a completely transparent offscreen-composited Jetpack Compose Canvas with additive
 * BlendMode.Plus glow on wave crests, O(N) 256-bucket back-to-front counting sort, rich multi-color
 * 3D harmonic folds, and tactile yaw/pitch rotation physics with inertial momentum.
 */
@Composable
fun ArthurOrbView(
    state: ArthurOrbState,
    micAmplitude: Float,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = OmniGptThemeTokens.extended
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val orbDescription = stringResource(R.string.orb_content_description)

    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)

    // Smooth state blending weights
    val listeningWeight by animateFloatAsState(
        targetValue = if (state == ArthurOrbState.LISTENING) 1f else 0f,
        animationSpec = tween(durationMillis = 450),
        label = "orb_listen_w"
    )
    val thinkingWeight by animateFloatAsState(
        targetValue = if (state == ArthurOrbState.THINKING) 1f else 0f,
        animationSpec = tween(durationMillis = 400),
        label = "orb_think_w"
    )
    val speakingWeight by animateFloatAsState(
        targetValue = if (state == ArthurOrbState.SPEAKING) 1f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "orb_speak_w"
    )

    // Real-time microphone RMS smoothing
    val smoothMic by animateFloatAsState(
        targetValue = if (state == ArthurOrbState.LISTENING) micAmplitude.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "orb_mic_rms"
    )

    // Vocal cadence oscillator for Speaking state
    val infiniteTransition = rememberInfiniteTransition(label = "orb_speaking_cadence")
    val speakCadence by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1750, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_speak_phase"
    )

    // Precomputed 7,200-dot 3D spherical lattice & zero-GC scratch buffers
    val mesh = remember { ParticleSphereMesh.create() }
    val buffers = remember(mesh.count) { RenderBuffers(mesh.count) }
    val dotPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    // Additive BlendMode.Plus equivalent paint for radiant ridge crests inside offscreen layer
    val additiveGlowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        }
    }

    // Mutable 3D orientation & momentum physics state
    var wavePhase by remember { mutableFloatStateOf(0f) }
    var yawRad by remember { mutableFloatStateOf(0.42f) }
    var pitchRad by remember { mutableFloatStateOf(0.26f) }
    val physics = remember { RotationPhysicsState() }
    var isUserDragging by remember { mutableStateOf(false) }

    // Continuous 60fps simulation clock: wave propagation + axial spin + inertial momentum
    LaunchedEffect(Unit) {
        var lastNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now

            val waveSpeed = 0.75f +
                listeningWeight * (0.78f + smoothMic * 1.15f) +
                thinkingWeight * 1.95f +
                speakingWeight * 1.18f
            wavePhase = (wavePhase + dt * waveSpeed) % (400f * PI.toFloat())

            if (!isUserDragging) {
                val autoYawSpeed = 0.24f +
                    listeningWeight * (0.18f + smoothMic * 0.25f) +
                    thinkingWeight * 1.42f +
                    speakingWeight * 0.38f

                yawRad += (autoYawSpeed + physics.velYaw) * dt
                pitchRad = (pitchRad + physics.velPitch * dt).coerceIn(-1.42f, 1.42f)

                val decay = exp(-3.2f * dt)
                physics.velYaw *= decay
                physics.velPitch *= decay
                if (abs(physics.velYaw) < 0.002f) physics.velYaw = 0f
                if (abs(physics.velPitch) < 0.002f) physics.velPitch = 0f
            }
        }
    }

    // Pre-extract theme RGB channels (zero Color allocations inside the 7,200-dot inner loop)
    val idleTopRgb = remember(extended.orbCyan) { extended.orbCyan.toArgb() }
    val idleMidRgb = remember(extended.orbCobalt) { extended.orbCobalt.toArgb() }
    val idleBotRgb = remember(extended.orbSoftViolet) { extended.orbSoftViolet.toArgb() }

    val listenTopRgb = remember(extended.orbNeonCyan) { extended.orbNeonCyan.toArgb() }
    val listenMidRgb = remember(extended.orbNeonPurple) { extended.orbNeonPurple.toArgb() }
    val listenBotRgb = remember(extended.orbNeonMagenta) { extended.orbNeonMagenta.toArgb() }

    val thinkBlueRgb = remember(extended.orbCobalt) { extended.orbCobalt.toArgb() }
    val thinkVioletRgb = remember(extended.orbViolet) { extended.orbViolet.toArgb() }
    val thinkGoldRgb = remember(extended.orbGold) { extended.orbGold.toArgb() }

    val speakCoralRgb = remember(extended.orbCoral) { extended.orbCoral.toArgb() }
    val speakGoldRgb = remember(extended.orbGold) { extended.orbGold.toArgb() }
    val speakEmeraldRgb = remember(extended.orbEmerald) { extended.orbEmerald.toArgb() }
    val speakVioletRgb = remember(extended.orbViolet) { extended.orbViolet.toArgb() }

    val crestSparkRgb = remember(extended.orbCoreWhite) { extended.orbCoreWhite.toArgb() }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .semantics {
                contentDescription = orbDescription
                role = Role.Button
            }
            .testTag("arthur_orb_view")
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                val longPressMs = viewConfiguration.longPressTimeoutMillis

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    var lastPos = downPos
                    var lastTimeMs = down.uptimeMillis
                    var dragged = false
                    var longPressed = false
                    var hapticAccumRad = 0f

                    physics.velYaw = 0f
                    physics.velPitch = 0f

                    val longPressJob = scope.launch {
                        delay(longPressMs)
                        if (!dragged) {
                            longPressed = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnLongPress()
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                break
                            }

                            val pos = change.position
                            val totalDist = hypot(pos.x - downPos.x, pos.y - downPos.y)

                            if (!dragged && !longPressed && totalDist > touchSlop) {
                                dragged = true
                                isUserDragging = true
                                longPressJob.cancel()
                                lastPos = pos
                                lastTimeMs = change.uptimeMillis
                                continue
                            }

                            if (dragged) {
                                val dx = pos.x - lastPos.x
                                val dy = pos.y - lastPos.y
                                val dtSec = ((change.uptimeMillis - lastTimeMs).coerceAtLeast(1L)) / 1000f
                                val radiusPx = size.width.coerceAtLeast(1) * 0.42f

                                val dYaw = (dx / radiusPx) * 1.95f
                                val dPitch = (-dy / radiusPx) * 1.95f

                                yawRad += dYaw
                                pitchRad = (pitchRad + dPitch).coerceIn(-1.42f, 1.42f)

                                val instYawVel = (dYaw / dtSec).coerceIn(-8f, 8f)
                                val instPitchVel = (dPitch / dtSec).coerceIn(-6f, 6f)
                                physics.velYaw = physics.velYaw * 0.55f + instYawVel * 0.45f
                                physics.velPitch = physics.velPitch * 0.55f + instPitchVel * 0.45f

                                hapticAccumRad += hypot(dYaw, dPitch)
                                if (hapticAccumRad > 0.48f) {
                                    hapticAccumRad = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }

                                change.consume()
                                lastPos = pos
                                lastTimeMs = change.uptimeMillis
                            }
                        }
                    } finally {
                        longPressJob.cancel()
                        isUserDragging = false
                    }

                    if (!dragged && !longPressed) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnTap()
                    }
                }
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                // Offscreen compositing enables true additive BlendMode.Plus glow over transparent canvas
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            val minDim = size.minDimension
            val centerX = size.width * 0.5f
            val centerY = size.height * 0.5f

            val idleWeight = (1f - listeningWeight - thinkingWeight - speakingWeight).coerceIn(0f, 1f)

            val speakPulse = (
                0.5f +
                    0.32f * sin(speakCadence) +
                    0.18f * sin(speakCadence * 2.2f + 0.8f)
                ).coerceIn(0f, 1f)

            // Perspective projection scale calibrated for ultra-crisp 7,200-dot typography
            val cameraDist = 3.15f
            val expansion = 1f +
                listeningWeight * (0.045f + smoothMic * 0.115f) +
                speakingWeight * (0.022f + speakPulse * 0.058f) -
                thinkingWeight * 0.025f
            val baseSphereRadius = minDim * 0.368f * expansion
            val baseDotPx = (minDim * 0.00295f).coerceIn(0.85f, 2.75f)

            // Rich multi-layered 3D harmonic wave amplitudes
            val primaryAmp = 0.095f +
                listeningWeight * (0.072f + smoothMic * 0.165f) +
                thinkingWeight * 0.068f +
                speakingWeight * (0.068f + speakPulse * 0.115f)
            val diagAmp = 0.024f +
                listeningWeight * (0.036f + smoothMic * 0.082f) +
                thinkingWeight * 0.105f +
                speakingWeight * (0.042f + speakPulse * 0.062f)
            val pinchAmount = 0.068f +
                listeningWeight * (0.048f + smoothMic * 0.068f) +
                thinkingWeight * 0.062f +
                speakingWeight * 0.058f

            val cosYaw = cos(yawRad)
            val sinYaw = sin(yawRad)
            val effectivePitch = pitchRad + sin(wavePhase * 0.25f) * 0.065f * idleWeight
            val cosPitch = cos(effectivePitch)
            val sinPitch = sin(effectivePitch)

            val t = wavePhase
            val tSlow = t * 0.65f
            val tMed = t * 1.15f
            val tFast = t * 2.55f

            val count = mesh.count
            val phiArr = mesh.phi
            val thetaArr = mesh.theta
            val uxArr = mesh.ux
            val uyArr = mesh.uy
            val uzArr = mesh.uz

            val projX = buffers.projX
            val projY = buffers.projY
            val radArr = buffers.dotRadius
            val argbArr = buffers.dotArgb
            val glowArr = buffers.glowAlpha
            val dotBucket = buffers.dotBucket
            val bucketCounts = buffers.bucketCounts
            val bucketOffsets = buffers.bucketOffsets
            val sortOrder = buffers.sortOrder

            bucketCounts.fill(0)

            var i = 0
            while (i < count) {
                val phi0 = phiArr[i]
                val theta0 = thetaArr[i]
                val ux0 = uxArr[i]
                val uy0 = uyArr[i]
                val uz0 = uzArr[i]

                // Multi-layered 3D spherical harmonic topographic wave folds
                val w1 = sin(3f * theta0 + 2.4f * uy0 + tMed) * cos(2f * phi0 - tSlow)
                val w2 = cos(4f * theta0 - 2.75f * ux0 - t * 1.35f) * sin(3f * phi0 + t * 0.85f)
                val w3 = sin(6f * (theta0 + 0.85f * phi0) + tFast) * cos(2f * uz0 - t)
                val w4 = if (speakingWeight > 0.01f) {
                    sin(5f * phi0 - speakCadence * 1.55f) * cos(3f * theta0 + t) * speakingWeight * (0.52f + speakPulse * 0.72f)
                } else {
                    0f
                }

                val elevation = (w1 * 0.55f + w2 * 0.45f) * primaryAmp + w3 * diagAmp + w4 * 0.08f
                val normElev = (elevation / (primaryAmp + diagAmp + 0.001f)).coerceIn(-1f, 1f)

                // Tangential contour bunching: packs dots into dense glowing topographic ribbon folds
                val phi = phi0 + cos(3f * phi0 + t * 0.85f) * sin(3f * theta0 + tMed) * pinchAmount
                val theta = theta0 + sin(4f * theta0 - t * 1.35f) * cos(2f * phi0 - tSlow) * (pinchAmount * 0.88f)

                val cosPhi = cos(phi)
                val r = 1f + elevation
                val px = r * cosPhi * cos(theta)
                val py = r * sin(phi)
                val pz = r * cosPhi * sin(theta)

                // 3D Yaw -> Pitch camera space rotation
                val x1 = px * cosYaw + pz * sinYaw
                val z1 = -px * sinYaw + pz * cosYaw
                val y2 = py * cosPitch - z1 * sinPitch
                val z2 = py * sinPitch + z1 * cosPitch

                // Perspective projection with depth foreshortening
                val persp = cameraDist / (cameraDist - z2)
                projX[i] = centerX + x1 * baseSphereRadius * persp
                projY[i] = centerY + y2 * baseSphereRadius * persp

                // Depth attenuation: front ridges crisp & glowing, back interior receding softly
                val depthNorm = ((z2 + 1.32f) / 2.64f).coerceIn(0f, 1f)
                val depthPow = depthNorm * depthNorm
                val crestBoost = ((normElev + 0.18f) / 1.18f).coerceIn(0f, 1f)

                val radiusScale = (0.46f + depthNorm * 0.86f + crestBoost * depthNorm * 0.52f) * (persp * 0.78f)
                radArr[i] = baseDotPx * radiusScale

                val dotAlpha = (0.055f + depthPow * 0.76f + crestBoost * depthNorm * 0.28f)
                    .coerceIn(0.045f, 1f)

                // Additive BlendMode.Plus ridge glow intensity on elevated front-facing wave folds
                glowArr[i] = if (depthNorm > 0.56f && crestBoost > 0.50f) {
                    val dFactor = (depthNorm - 0.56f) / 0.44f
                    val cFactor = (crestBoost - 0.50f) / 0.50f
                    (dFactor * cFactor * (0.24f + listeningWeight * 0.10f + speakingWeight * speakPulse * 0.10f + thinkingWeight * 0.08f))
                        .coerceIn(0f, 0.36f)
                } else {
                    0f
                }

                // Multi-axis fold coordinates for rich iridescent color transitions along wave folds
                val foldWave = (0.5f + 0.5f * sin(2.4f * theta0 + 2.0f * phi0 + tSlow)).coerceIn(0f, 1f)
                val uVert = ((y2 + 1.15f) / 2.3f).coerceIn(0f, 1f)
                val uDiag = ((x1 * 0.52f + y2 * 0.52f + normElev * 0.42f + 1.15f) / 2.3f).coerceIn(0f, 1f)
                val uIdle = (uVert * 0.68f + foldWave * 0.22f + (1f - crestBoost) * 0.10f).coerceIn(0f, 1f)
                val uSpeak = ((uDiag * 0.58f + foldWave * 0.28f + crestBoost * 0.24f + 0.12f * sin(speakCadence))).coerceIn(0f, 1f)

                var outR = 0f
                var outG = 0f
                var outB = 0f

                if (idleWeight > 0.001f) {
                    val rgb = sampleThreeStopRgb(idleTopRgb, idleMidRgb, idleBotRgb, uIdle)
                    outR += ((rgb ushr 16) and 0xFF) * idleWeight
                    outG += ((rgb ushr 8) and 0xFF) * idleWeight
                    outB += (rgb and 0xFF) * idleWeight
                }
                if (listeningWeight > 0.001f) {
                    val tListen = (uDiag * 0.65f + foldWave * 0.20f + smoothMic * 0.25f * crestBoost).coerceIn(0f, 1f)
                    val rgb = sampleThreeStopRgb(listenTopRgb, listenMidRgb, listenBotRgb, tListen)
                    outR += ((rgb ushr 16) and 0xFF) * listeningWeight
                    outG += ((rgb ushr 8) and 0xFF) * listeningWeight
                    outB += (rgb and 0xFF) * listeningWeight
                }
                if (thinkingWeight > 0.001f) {
                    val tThink = (uDiag * 0.48f + crestBoost * 0.42f + foldWave * 0.10f).coerceIn(0f, 1f)
                    val rgb = sampleThreeStopRgb(thinkBlueRgb, thinkVioletRgb, thinkGoldRgb, tThink)
                    outR += ((rgb ushr 16) and 0xFF) * thinkingWeight
                    outG += ((rgb ushr 8) and 0xFF) * thinkingWeight
                    outB += (rgb and 0xFF) * thinkingWeight
                }
                if (speakingWeight > 0.001f) {
                    val rgb = sampleFourStopRgb(speakCoralRgb, speakGoldRgb, speakEmeraldRgb, speakVioletRgb, uSpeak)
                    outR += ((rgb ushr 16) and 0xFF) * speakingWeight
                    outG += ((rgb ushr 8) and 0xFF) * speakingWeight
                    outB += (rgb and 0xFF) * speakingWeight
                }

                // Crisp luminous highlight on front-facing ridge peaks
                val sparkMix = (crestBoost * depthPow * (0.30f + smoothMic * 0.22f + speakingWeight * speakPulse * 0.20f))
                    .coerceIn(0f, 0.56f)
                if (sparkMix > 0.01f) {
                    val sr = (crestSparkRgb ushr 16) and 0xFF
                    val sg = (crestSparkRgb ushr 8) and 0xFF
                    val sb = crestSparkRgb and 0xFF
                    outR += (sr - outR) * sparkMix
                    outG += (sg - outG) * sparkMix
                    outB += (sb - outB) * sparkMix
                }

                val alphaInt = (dotAlpha * 255f).toInt().coerceIn(0, 255)
                val rInt = outR.toInt().coerceIn(0, 255)
                val gInt = outG.toInt().coerceIn(0, 255)
                val bInt = outB.toInt().coerceIn(0, 255)
                argbArr[i] = (alphaInt shl 24) or (rInt shl 16) or (gInt shl 8) or bInt

                val bucket = (depthNorm * 255f).toInt().coerceIn(0, 255)
                dotBucket[i] = bucket
                bucketCounts[bucket]++

                i++
            }

            // O(N) 256-bucket counting sort back-to-front (zero allocations for all 7,200 dots)
            var runningOffset = 0
            for (b in 0 until 256) {
                bucketOffsets[b] = runningOffset
                runningOffset += bucketCounts[b]
            }
            for (idx in 0 until count) {
                val b = dotBucket[idx]
                val dest = bucketOffsets[b]
                sortOrder[dest] = idx
                bucketOffsets[b] = dest + 1
            }

            // Render back-to-front dots with additive BlendMode.Plus crest glow inside offscreen buffer
            drawIntoCanvas { composeCanvas ->
                val native = composeCanvas.nativeCanvas
                for (k in 0 until count) {
                    val idx = sortOrder[k]
                    val x = projX[idx]
                    val y = projY[idx]
                    val r = radArr[idx]
                    val argb = argbArr[idx]

                    dotPaint.color = argb
                    native.drawCircle(x, y, r, dotPaint)

                    val gAlpha = glowArr[idx]
                    if (gAlpha > 0f) {
                        val glowA = (gAlpha * 255f).toInt().coerceIn(0, 255)
                        additiveGlowPaint.color = (glowA shl 24) or (argb and 0x00FFFFFF)
                        native.drawCircle(x, y, r * 2.55f, additiveGlowPaint)
                    }
                }
            }
        }
    }
}

private class RotationPhysicsState(
    var velYaw: Float = 0f,
    var velPitch: Float = 0f
)

internal class ParticleSphereMesh(
    val count: Int,
    val phi: FloatArray,
    val theta: FloatArray,
    val ux: FloatArray,
    val uy: FloatArray,
    val uz: FloatArray
) {
    companion object {
        const val LAT_ROWS = 75
        const val LON_COLS = 96

        /**
         * Generates 7,200 luminous dots arranged in 75 latitude rings x 96 aligned longitude
         * meridians so 3D harmonic wave folds coalesce into high-definition glowing contours.
         */
        fun create(): ParticleSphereMesh {
            val total = LAT_ROWS * LON_COLS
            val maxLatRad = 1.40f // ±80° preserves clean meridian ribbons without polar clumping

            val phi = FloatArray(total)
            val theta = FloatArray(total)
            val ux = FloatArray(total)
            val uy = FloatArray(total)
            val uz = FloatArray(total)

            var idx = 0
            val twoPi = (2.0 * PI).toFloat()
            for (row in 0 until LAT_ROWS) {
                val v = row.toFloat() / (LAT_ROWS - 1).toFloat()
                val lat = -maxLatRad + v * (2f * maxLatRad)
                val cosLat = cos(lat)
                val sinLat = sin(lat)

                for (col in 0 until LON_COLS) {
                    val lon = (col.toFloat() / LON_COLS.toFloat()) * twoPi
                    phi[idx] = lat
                    theta[idx] = lon
                    ux[idx] = cosLat * cos(lon)
                    uy[idx] = sinLat
                    uz[idx] = cosLat * sin(lon)
                    idx++
                }
            }

            return ParticleSphereMesh(
                count = total,
                phi = phi,
                theta = theta,
                ux = ux,
                uy = uy,
                uz = uz
            )
        }
    }
}

private class RenderBuffers(count: Int) {
    val projX = FloatArray(count)
    val projY = FloatArray(count)
    val dotRadius = FloatArray(count)
    val dotArgb = IntArray(count)
    val glowAlpha = FloatArray(count)
    val dotBucket = IntArray(count)
    val bucketCounts = IntArray(256)
    val bucketOffsets = IntArray(256)
    val sortOrder = IntArray(count)
}

private fun lerpRgb(c1: Int, c2: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    val r1 = (c1 ushr 16) and 0xFF
    val g1 = (c1 ushr 8) and 0xFF
    val b1 = c1 and 0xFF
    val r2 = (c2 ushr 16) and 0xFF
    val g2 = (c2 ushr 8) and 0xFF
    val b2 = c2 and 0xFF
    val r = (r1 + (r2 - r1) * f).toInt()
    val g = (g1 + (g2 - g1) * f).toInt()
    val b = (b1 + (b2 - b1) * f).toInt()
    return (r shl 16) or (g shl 8) or b
}

private fun sampleThreeStopRgb(c0: Int, c1: Int, c2: Int, t: Float): Int {
    val clamped = t.coerceIn(0f, 1f)
    return if (clamped < 0.5f) {
        lerpRgb(c0, c1, clamped * 2f)
    } else {
        lerpRgb(c1, c2, (clamped - 0.5f) * 2f)
    }
}

private fun sampleFourStopRgb(c0: Int, c1: Int, c2: Int, c3: Int, t: Float): Int {
    val scaled = t.coerceIn(0f, 1f) * 3f
    return when {
        scaled < 1f -> lerpRgb(c0, c1, scaled)
        scaled < 2f -> lerpRgb(c1, c2, scaled - 1f)
        else -> lerpRgb(c2, c3, scaled - 2f)
    }
}
