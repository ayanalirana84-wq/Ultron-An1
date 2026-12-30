package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.ui.theme.UltronCrimson
import com.example.ui.theme.UltronCrimsonBright
import com.example.voice.UltronFaceMode
import kotlin.math.sin

/**
 * Animated Ultron centerpiece combining the concentric crimson & white HUD rings
 * with the custom red-and-black armored robot face and mode-driven animations:
 * - IDLE: subtle breathing pulse + soft eye glow
 * - LISTENING: expanding crimson sonar pulse + bright eye glow
 * - SPEAKING: glowing mouth visualizer aligned over the jaw slit, driven by audioLevel
 * - THINKING: horizontal eye scan sweep across the visor + faster HUD ring rotation
 */
@Composable
fun UltronFaceOrb(
    mode: UltronFaceMode,
    audioLevel: Float = 0f,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "ultron_face")

    val breathing by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathing"
    )

    val listeningPulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "listening_pulse"
    )

    val orbitRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mode == UltronFaceMode.THINKING) 5000 else 18000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_rotation"
    )

    val eyeScan by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eye_scan"
    )

    val smoothAudio by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 70),
        label = "smooth_audio"
    )

    val faceScale = when (mode) {
        UltronFaceMode.IDLE -> breathing
        UltronFaceMode.LISTENING -> 1f + 0.03f * sin(listeningPulse * Math.PI.toFloat() * 2f) + smoothAudio * 0.04f
        UltronFaceMode.SPEAKING -> 1f + smoothAudio * 0.05f
        UltronFaceMode.THINKING -> 1f + 0.02f * sin(eyeScan * Math.PI.toFloat())
    }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val orbMin = if (maxWidth < maxHeight) maxWidth else maxHeight

        // Background HUD rings and glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension
            val center = Offset(size.width / 2f, size.height / 2f)
            val r = minDim * 0.45f * faceScale

            // Ambient radial crimson glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        UltronCrimson.copy(alpha = if (mode == UltronFaceMode.IDLE) 0.28f else 0.44f),
                        UltronCrimson.copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = r * 1.25f
                ),
                radius = r * 1.25f,
                center = center
            )

            // Listening expanding sonar ring
            if (mode == UltronFaceMode.LISTENING) {
                val sonarRadius = r * (0.92f + listeningPulse * 0.25f)
                drawCircle(
                    color = UltronCrimsonBright.copy(alpha = (1f - listeningPulse) * 0.58f),
                    radius = sonarRadius,
                    center = center,
                    style = Stroke(width = minDim * 0.008f)
                )
            }

            // Outer dotted circle
            drawCircle(
                color = UltronCrimson.copy(alpha = 0.42f),
                radius = r * 1.03f,
                center = center,
                style = Stroke(
                    width = minDim * 0.007f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(minDim * 0.01f, minDim * 0.032f), 0f)
                )
            )

            // Thin segmented crimson outer arcs
            rotate(degrees = orbitRotation * 0.5f, pivot = center) {
                val arcR = r * 0.94f
                val arcBox = Size(arcR * 2, arcR * 2)
                val arcTopLeft = Offset(center.x - arcR, center.y - arcR)
                val strokeThin = Stroke(width = minDim * 0.006f, cap = StrokeCap.Round)
                drawArc(UltronCrimson.copy(alpha = 0.55f), -70f, 55f, false, arcTopLeft, arcBox, style = strokeThin)
                drawArc(UltronCrimson.copy(alpha = 0.55f), 20f, 65f, false, arcTopLeft, arcBox, style = strokeThin)
                drawArc(UltronCrimson.copy(alpha = 0.55f), 120f, 70f, false, arcTopLeft, arcBox, style = strokeThin)
                drawArc(UltronCrimson.copy(alpha = 0.55f), 230f, 45f, false, arcTopLeft, arcBox, style = strokeThin)
            }

            // Main thick crimson HUD ring
            drawCircle(
                color = UltronCrimson,
                radius = r * 0.80f,
                center = center,
                style = Stroke(width = minDim * 0.030f)
            )

            // White segmented inner arcs
            rotate(degrees = -orbitRotation, pivot = center) {
                val whiteR = r * 0.65f
                val whiteBox = Size(whiteR * 2, whiteR * 2)
                val whiteTopLeft = Offset(center.x - whiteR, center.y - whiteR)
                val whiteStroke = Stroke(width = minDim * 0.020f, cap = StrokeCap.Butt)
                drawArc(Color.White, -85f, 68f, false, whiteTopLeft, whiteBox, style = whiteStroke)
                drawArc(Color.White, 5f, 68f, false, whiteTopLeft, whiteBox, style = whiteStroke)
                drawArc(Color.White, 95f, 68f, false, whiteTopLeft, whiteBox, style = whiteStroke)
                drawArc(Color.White, 185f, 68f, false, whiteTopLeft, whiteBox, style = whiteStroke)
            }
        }

        // Red-and-black face drawable + dynamic eye glow, scan, and speaking mouth overlay
        val faceBoxSize = orbMin * 0.52f
        Box(
            modifier = Modifier
                .size(faceBoxSize)
                .graphicsLayer {
                    scaleX = faceScale
                    scaleY = faceScale
                },
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ultron_face),
                contentDescription = "Ultron face",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                // Aspect ratio of ultron_face.png is 330:488 (width fits inside square)
                val imgAspect = 330f / 488f
                val drawnH = size.height
                val drawnW = drawnH * imgAspect
                val offsetX = (size.width - drawnW) / 2f

                val eyeY = drawnH * 0.535f
                val leftEyeCenter = Offset(offsetX + drawnW * 0.28f, eyeY)
                val rightEyeCenter = Offset(offsetX + drawnW * 0.72f, eyeY)
                val eyeGlowAlpha = when (mode) {
                    UltronFaceMode.IDLE -> 0.18f + (breathing - 0.96f) * 2.5f
                    UltronFaceMode.LISTENING -> 0.48f
                    UltronFaceMode.SPEAKING -> 0.42f + smoothAudio * 0.25f
                    UltronFaceMode.THINKING -> 0.35f
                }.coerceIn(0.15f, 0.75f)

                // Soft glowing aura around both eyes
                val eyeGlowRadius = drawnW * 0.18f
                listOf(leftEyeCenter, rightEyeCenter).forEach { eyeCenter ->
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = eyeGlowAlpha),
                                UltronCrimsonBright.copy(alpha = eyeGlowAlpha * 0.65f),
                                Color.Transparent
                            ),
                            center = eyeCenter,
                            radius = eyeGlowRadius
                        ),
                        radius = eyeGlowRadius,
                        center = eyeCenter
                    )
                }

                // Thinking eye scan sweep across the visor
                if (mode == UltronFaceMode.THINKING) {
                    val scanX = offsetX + drawnW * (0.5f + eyeScan * 0.30f)
                    drawLine(
                        color = UltronCrimsonBright.copy(alpha = 0.92f),
                        start = Offset(scanX, drawnH * 0.48f),
                        end = Offset(scanX, drawnH * 0.58f),
                        strokeWidth = drawnW * 0.045f,
                        cap = StrokeCap.Round
                    )
                }

                // Speaking mouth glow / equalizer bars over chin mouth slit driven by audioLevel
                if (mode == UltronFaceMode.SPEAKING || (mode == UltronFaceMode.LISTENING && smoothAudio > 0.08f)) {
                    val mouthY = drawnH * 0.815f
                    val mouthW = drawnW * 0.30f
                    val barCount = 5
                    val barStep = mouthW / barCount
                    val maxBarH = drawnH * (0.018f + smoothAudio * 0.075f)
                    for (i in 0 until barCount) {
                        val weight = when (i) {
                            2 -> 1.0f
                            1, 3 -> 0.75f
                            else -> 0.5f
                        }
                        val barH = (maxBarH * weight).coerceAtLeast(drawnH * 0.014f)
                        val bx = offsetX + drawnW * 0.5f - mouthW / 2f + i * barStep + barStep * 0.16f
                        val bw = barStep * 0.68f
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.92f),
                            topLeft = Offset(bx, mouthY - barH / 2f),
                            size = Size(bw, barH),
                            cornerRadius = CornerRadius(bw / 2f, bw / 2f)
                        )
                    }
                }
            }
        }
    }
}
