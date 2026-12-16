package com.cray.childcare.shared.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cray.childcare.shared.model.MockingStyle
import kotlin.math.PI
import kotlin.math.sin

/**
 * Playful animated cartoon mocking face shown on the lock screen when a child's screen time is up.
 */
@Composable
fun MockingFaceCanvas(
    style: MockingStyle,
    modifier: Modifier = Modifier,
    size: Dp = 220.dp
) {
    val infinite = rememberInfiniteTransition(label = "mockingFace")

    val headTilt by infinite.animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "headTilt"
    )

    val tongueWiggle by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(320, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tongueWiggle"
    )

    val bounce by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bounce"
    )

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f + (bounce - 0.5f) * h * 0.04f
        val radius = minOf(w, h) * 0.34f
        val stretch = (bounce - 0.5f) * 0.12f

        scale(scaleX = 1f + stretch, scaleY = 1f - stretch * 0.85f, pivot = Offset(cx, cy)) {
            rotate(degrees = headTilt * 1.3f, pivot = Offset(cx, cy)) {
                when (style) {
                    MockingStyle.TONGUE_OUT -> drawTongueOutFace(cx, cy, radius, tongueWiggle, bounce)
                    MockingStyle.SILLY_WINK -> drawSillyWinkFace(cx, cy, radius, tongueWiggle, bounce)
                    MockingStyle.LAUGHING_CLOWN -> drawLaughingClownFace(cx, cy, radius, tongueWiggle, bounce)
                    MockingStyle.SLEEPY_OWL -> drawSleepyOwlFace(cx, cy, radius, bounce)
                    MockingStyle.COMO_CHICK -> drawComoChickFace(cx, cy, radius, tongueWiggle, bounce)
                    MockingStyle.LARVA_RED -> drawLarvaFace(cx, cy, radius, tongueWiggle, bounce, isRed = true)
                    MockingStyle.LARVA_YELLOW -> drawLarvaFace(cx, cy, radius, tongueWiggle, bounce, isRed = false)
                    MockingStyle.CHEEKY_BUNNY -> drawCheekyBunnyFace(cx, cy, radius, tongueWiggle, bounce)
                    MockingStyle.SILLY_FROG -> drawSillyFrogFace(cx, cy, radius, tongueWiggle, bounce)
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTongueOutFace(
    cx: Float,
    cy: Float,
    r: Float,
    wiggle: Float,
    bounce: Float
) {
    // Flapping "nyah-nyah!" teasing cartoon hands beside ears
    val handOffset = wiggle * r * 0.12f
    drawCircle(Color(0xFFFFE082), radius = r * 0.24f, center = Offset(cx - r * 1.15f, cy - r * 0.05f + handOffset))
    drawCircle(Color(0xFFFFA000), radius = r * 0.24f, center = Offset(cx - r * 1.15f, cy - r * 0.05f + handOffset), style = Stroke(width = r * 0.04f))
    drawCircle(Color(0xFFFFE082), radius = r * 0.24f, center = Offset(cx + r * 1.15f, cy - r * 0.05f - handOffset))
    drawCircle(Color(0xFFFFA000), radius = r * 0.24f, center = Offset(cx + r * 1.15f, cy - r * 0.05f - handOffset), style = Stroke(width = r * 0.04f))

    // Drop shadow
    drawCircle(Color(0x33000000), radius = r * 1.04f, center = Offset(cx, cy + r * 0.08f))
    // Main cartoon yellow face
    drawCircle(Color(0xFFFFD54F), radius = r, center = Offset(cx, cy))
    drawCircle(Color(0xFFFFA000), radius = r, center = Offset(cx, cy), style = Stroke(width = r * 0.06f))

    // Rosy cheeks
    drawCircle(Color(0x88FF7043), radius = r * 0.16f, center = Offset(cx - r * 0.52f, cy + r * 0.15f))
    drawCircle(Color(0x88FF7043), radius = r * 0.16f, center = Offset(cx + r * 0.52f, cy + r * 0.15f))

    // Goofy eyes (one bigger, pupils orbiting playfully)
    val leftEyeCenter = Offset(cx - r * 0.34f, cy - r * 0.22f)
    val rightEyeCenter = Offset(cx + r * 0.34f, cy - r * 0.22f)
    drawCircle(Color.White, radius = r * 0.24f, center = leftEyeCenter)
    drawCircle(Color.White, radius = r * 0.20f, center = rightEyeCenter)
    drawCircle(Color(0xFF212121), radius = r * 0.24f, center = leftEyeCenter, style = Stroke(width = r * 0.04f))
    drawCircle(Color(0xFF212121), radius = r * 0.20f, center = rightEyeCenter, style = Stroke(width = r * 0.04f))

    // Cross-eyed / goofy pupils
    val pupilShift = wiggle * r * 0.05f
    drawCircle(Color(0xFF1A1A1A), radius = r * 0.09f, center = Offset(leftEyeCenter.x + r * 0.07f + pupilShift, leftEyeCenter.y))
    drawCircle(Color(0xFF1A1A1A), radius = r * 0.08f, center = Offset(rightEyeCenter.x - r * 0.06f - pupilShift, rightEyeCenter.y - r * 0.03f))
    // Eye highlights
    drawCircle(Color.White, radius = r * 0.03f, center = Offset(leftEyeCenter.x + r * 0.04f, leftEyeCenter.y - r * 0.04f))
    drawCircle(Color.White, radius = r * 0.03f, center = Offset(rightEyeCenter.x - r * 0.08f, rightEyeCenter.y - r * 0.06f))

    // Mischievous angled eyebrows
    val browLift = bounce * r * 0.06f
    drawLine(
        color = Color(0xFF4E342E),
        start = Offset(cx - r * 0.58f, cy - r * 0.48f - browLift),
        end = Offset(cx - r * 0.14f, cy - r * 0.56f),
        strokeWidth = r * 0.07f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color(0xFF4E342E),
        start = Offset(cx + r * 0.14f, cy - r * 0.56f),
        end = Offset(cx + r * 0.58f, cy - r * 0.44f - browLift),
        strokeWidth = r * 0.07f,
        cap = StrokeCap.Round
    )

    // Wide open mocking mouth
    val mouthPath = Path().apply {
        moveTo(cx - r * 0.45f, cy + r * 0.22f)
        quadraticTo(cx, cy + r * 0.65f, cx + r * 0.45f, cy + r * 0.22f)
        close()
    }
    drawPath(mouthPath, Color(0xFF880E4F))

    // Wiggling pink tongue sticking out!
    val tongueOffsetX = wiggle * r * 0.10f
    val tongueTop = cy + r * 0.30f
    val tongueW = r * 0.36f
    val tongueH = r * 0.48f
    drawRoundRect(
        color = Color(0xFFFF4081),
        topLeft = Offset(cx - tongueW / 2f + tongueOffsetX, tongueTop),
        size = Size(tongueW, tongueH),
        cornerRadius = CornerRadius(tongueW / 2f, tongueW / 2f)
    )
    // Tongue center crease
    drawLine(
        color = Color(0xFFC2185B),
        start = Offset(cx + tongueOffsetX, tongueTop + r * 0.06f),
        end = Offset(cx + tongueOffsetX, tongueTop + tongueH * 0.72f),
        strokeWidth = r * 0.04f,
        cap = StrokeCap.Round
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSillyWinkFace(
    cx: Float,
    cy: Float,
    r: Float,
    wiggle: Float,
    bounce: Float
) {
    drawCircle(Color(0xFFFFCA28), radius = r, center = Offset(cx, cy))
    drawCircle(Color(0xFFF57F17), radius = r, center = Offset(cx, cy), style = Stroke(width = r * 0.06f))

    // Left eye winking (curved chevron)
    val winkPath = Path().apply {
        moveTo(cx - r * 0.50f, cy - r * 0.18f)
        quadraticTo(cx - r * 0.30f, cy - r * 0.34f, cx - r * 0.12f, cy - r * 0.14f)
    }
    drawPath(winkPath, Color(0xFF212121), style = Stroke(width = r * 0.08f, cap = StrokeCap.Round))

    // Right eye wide open & goofy
    val rightEye = Offset(cx + r * 0.34f, cy - r * 0.22f)
    drawCircle(Color.White, radius = r * 0.25f, center = rightEye)
    drawCircle(Color(0xFF212121), radius = r * 0.25f, center = rightEye, style = Stroke(width = r * 0.04f))
    drawCircle(
        Color(0xFF1A1A1A),
        radius = r * 0.10f,
        center = Offset(rightEye.x + wiggle * r * 0.07f, rightEye.y + sin(bounce * PI).toFloat() * r * 0.05f)
    )

    // Cheeky grin + side tongue
    val smile = Path().apply {
        moveTo(cx - r * 0.44f, cy + r * 0.20f)
        quadraticTo(cx, cy + r * 0.55f, cx + r * 0.44f, cy + r * 0.16f)
    }
    drawPath(smile, Color(0xFF4E342E), style = Stroke(width = r * 0.08f, cap = StrokeCap.Round))

    // Side tongue
    drawRoundRect(
        color = Color(0xFFFF5252),
        topLeft = Offset(cx + r * 0.10f + wiggle * r * 0.05f, cy + r * 0.30f),
        size = Size(r * 0.26f, r * 0.36f),
        cornerRadius = CornerRadius(r * 0.13f, r * 0.13f)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLaughingClownFace(
    cx: Float,
    cy: Float,
    r: Float,
    wiggle: Float,
    bounce: Float
) {
    // Colorful hair tufts
    drawCircle(Color(0xFFFF5252), radius = r * 0.28f, center = Offset(cx - r * 0.92f, cy - r * 0.25f))
    drawCircle(Color(0xFF448AFF), radius = r * 0.28f, center = Offset(cx + r * 0.92f, cy - r * 0.25f))
    drawCircle(Color(0xFF69F0AE), radius = r * 0.24f, center = Offset(cx - r * 0.80f, cy - r * 0.62f))
    drawCircle(Color(0xFFFFAB40), radius = r * 0.24f, center = Offset(cx + r * 0.80f, cy - r * 0.62f))

    // White clown face
    drawCircle(Color(0xFFFFF8E1), radius = r, center = Offset(cx, cy))
    drawCircle(Color(0xFFFF8F00), radius = r, center = Offset(cx, cy), style = Stroke(width = r * 0.05f))

    // Happy laughing eyes (arcs)
    val leftArc = Path().apply {
        moveTo(cx - r * 0.52f, cy - r * 0.20f)
        quadraticTo(cx - r * 0.34f, cy - r * 0.42f, cx - r * 0.16f, cy - r * 0.20f)
    }
    val rightArc = Path().apply {
        moveTo(cx + r * 0.16f, cy - r * 0.20f)
        quadraticTo(cx + r * 0.34f, cy - r * 0.42f, cx + r * 0.52f, cy - r * 0.20f)
    }
    drawPath(leftArc, Color(0xFF263238), style = Stroke(width = r * 0.08f, cap = StrokeCap.Round))
    drawPath(rightArc, Color(0xFF263238), style = Stroke(width = r * 0.08f, cap = StrokeCap.Round))

    // Big red bouncing clown nose
    drawCircle(
        Color(0xFFD50000),
        radius = r * (0.20f + bounce * 0.03f),
        center = Offset(cx + wiggle * r * 0.03f, cy + r * 0.02f)
    )
    drawCircle(Color(0x88FFFFFF), radius = r * 0.05f, center = Offset(cx - r * 0.06f, cy - r * 0.04f))

    // Huge laughing smile
    val mouth = Path().apply {
        moveTo(cx - r * 0.52f, cy + r * 0.28f)
        quadraticTo(cx, cy + r * 0.78f, cx + r * 0.52f, cy + r * 0.28f)
        close()
    }
    drawPath(mouth, Color(0xFFD50000))
    val innerMouth = Path().apply {
        moveTo(cx - r * 0.38f, cy + r * 0.33f)
        quadraticTo(cx, cy + r * 0.62f, cx + r * 0.38f, cy + r * 0.33f)
        close()
    }
    drawPath(innerMouth, Color(0xFFFFFFFF))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSleepyOwlFace(
    cx: Float,
    cy: Float,
    r: Float,
    bounce: Float
) {
    // Owl ear tufts
    val leftEar = Path().apply {
        moveTo(cx - r * 0.75f, cy - r * 0.50f)
        lineTo(cx - r * 0.90f, cy - r * 1.05f)
        lineTo(cx - r * 0.25f, cy - r * 0.85f)
        close()
    }
    val rightEar = Path().apply {
        moveTo(cx + r * 0.75f, cy - r * 0.50f)
        lineTo(cx + r * 0.90f, cy - r * 1.05f)
        lineTo(cx + r * 0.25f, cy - r * 0.85f)
        close()
    }
    drawPath(leftEar, Color(0xFF5C6BC0))
    drawPath(rightEar, Color(0xFF5C6BC0))

    // Owl head
    drawCircle(Color(0xFF7986CB), radius = r, center = Offset(cx, cy))
    drawCircle(Color(0xFF3949AB), radius = r, center = Offset(cx, cy), style = Stroke(width = r * 0.06f))

    // Big owl eye rings
    val leftEye = Offset(cx - r * 0.34f, cy - r * 0.14f)
    val rightEye = Offset(cx + r * 0.34f, cy - r * 0.14f)
    drawCircle(Color(0xFFE8EAF6), radius = r * 0.30f, center = leftEye)
    drawCircle(Color(0xFFE8EAF6), radius = r * 0.30f, center = rightEye)

    // Half-closed sleepy eyelids
    drawLine(
        Color(0xFF283593),
        start = Offset(leftEye.x - r * 0.24f, leftEye.y),
        end = Offset(leftEye.x + r * 0.24f, leftEye.y),
        strokeWidth = r * 0.08f,
        cap = StrokeCap.Round
    )
    drawLine(
        Color(0xFF283593),
        start = Offset(rightEye.x - r * 0.24f, rightEye.y),
        end = Offset(rightEye.x + r * 0.24f, rightEye.y),
        strokeWidth = r * 0.08f,
        cap = StrokeCap.Round
    )

    // Beak
    val beak = Path().apply {
        moveTo(cx - r * 0.14f, cy + r * 0.10f)
        lineTo(cx + r * 0.14f, cy + r * 0.10f)
        lineTo(cx, cy + r * 0.34f)
        close()
    }
    drawPath(beak, Color(0xFFFFB300))

    // Yawning mouth bubble
    drawCircle(
        Color(0xFF3F51B5),
        radius = r * (0.10f + bounce * 0.06f),
        center = Offset(cx, cy + r * 0.50f)
    )
}

/** Cute chubby Como-style yellow baby chick with bouncy top tuft, rosy cheeks & cheeky tongue! */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawComoChickFace(
    cx: Float,
    cy: Float,
    r: Float,
    wiggle: Float,
    bounce: Float
) {
    val wingFlap = wiggle * r * 0.14f
    // Little flapping yellow wings
    drawOval(
        color = Color(0xFFFFEE58),
        topLeft = Offset(cx - r * 1.24f, cy - r * 0.05f - wingFlap),
        size = Size(r * 0.45f, r * 0.56f)
    )
    drawOval(
        color = Color(0xFFFBC02D),
        topLeft = Offset(cx - r * 1.24f, cy - r * 0.05f - wingFlap),
        size = Size(r * 0.45f, r * 0.56f),
        style = Stroke(width = r * 0.045f)
    )
    drawOval(
        color = Color(0xFFFFEE58),
        topLeft = Offset(cx + r * 0.79f, cy - r * 0.05f + wingFlap),
        size = Size(r * 0.45f, r * 0.56f)
    )
    drawOval(
        color = Color(0xFFFBC02D),
        topLeft = Offset(cx + r * 0.79f, cy - r * 0.05f + wingFlap),
        size = Size(r * 0.45f, r * 0.56f),
        style = Stroke(width = r * 0.045f)
    )

    // Iconic curly Como feather tuft on top of head
    val tuftPath = Path().apply {
        moveTo(cx, cy - r * 0.94f)
        quadraticTo(cx - r * 0.28f, cy - r * 1.38f, cx - r * 0.05f, cy - r * 1.25f)
        quadraticTo(cx + r * 0.25f, cy - r * 1.48f, cx + r * 0.14f, cy - r * 0.95f)
    }
    drawPath(tuftPath, Color(0xFFFFF176))
    drawPath(tuftPath, Color(0xFFF9A825), style = Stroke(width = r * 0.055f, cap = StrokeCap.Round))

    // Chubby round chick body/head (slightly wider at bottom)
    drawOval(
        color = Color(0xFFFFF176),
        topLeft = Offset(cx - r * 1.04f, cy - r * 0.96f),
        size = Size(r * 2.08f, r * 1.94f)
    )
    drawOval(
        color = Color(0xFFF9A825),
        topLeft = Offset(cx - r * 1.04f, cy - r * 0.96f),
        size = Size(r * 2.08f, r * 1.94f),
        style = Stroke(width = r * 0.06f)
    )

    // Big cute rosy cheeks
    drawOval(
        color = Color(0xAAFF80AB),
        topLeft = Offset(cx - r * 0.76f, cy + r * 0.04f),
        size = Size(r * 0.36f, r * 0.24f)
    )
    drawOval(
        color = Color(0xAAFF80AB),
        topLeft = Offset(cx + r * 0.40f, cy + r * 0.04f),
        size = Size(r * 0.36f, r * 0.24f)
    )

    // Big sparkly kawaii eyes (one winking playfully!)
    val leftEye = Offset(cx - r * 0.36f, cy - r * 0.16f)
    val rightEye = Offset(cx + r * 0.36f, cy - r * 0.16f)
    drawCircle(Color(0xFF212121), radius = r * 0.17f, center = leftEye)
    drawCircle(Color.White, radius = r * 0.065f, center = Offset(leftEye.x - r * 0.05f, leftEye.y - r * 0.05f))
    drawCircle(Color.White, radius = r * 0.03f, center = Offset(leftEye.x + r * 0.05f, leftEye.y + r * 0.05f))

    // Right eye cheeky happy wink arc
    val winkArc = Path().apply {
        moveTo(rightEye.x - r * 0.17f, rightEye.y + r * 0.02f)
        quadraticTo(rightEye.x, rightEye.y - r * 0.20f, rightEye.x + r * 0.17f, rightEye.y + r * 0.04f)
    }
    drawPath(winkArc, Color(0xFF212121), style = Stroke(width = r * 0.075f, cap = StrokeCap.Round))

    // Cute orange open beak + tiny wiggling teasing tongue!
    val upperBeak = Path().apply {
        moveTo(cx - r * 0.24f, cy + r * 0.08f)
        quadraticTo(cx, cy - r * 0.08f, cx + r * 0.24f, cy + r * 0.08f)
        quadraticTo(cx, cy + r * 0.22f, cx - r * 0.24f, cy + r * 0.08f)
        close()
    }
    drawPath(upperBeak, Color(0xFFFF7043))
    val lowerBeak = Path().apply {
        moveTo(cx - r * 0.18f, cy + r * 0.14f)
        quadraticTo(cx, cy + r * 0.44f, cx + r * 0.18f, cy + r * 0.14f)
        close()
    }
    drawPath(lowerBeak, Color(0xFFE64A19))

    // Mini wiggling pink tongue
    drawRoundRect(
        color = Color(0xFFFF4081),
        topLeft = Offset(cx - r * 0.11f + wiggle * r * 0.06f, cy + r * 0.20f),
        size = Size(r * 0.22f, r * 0.30f + bounce * r * 0.05f),
        cornerRadius = CornerRadius(r * 0.11f, r * 0.11f)
    )
}

/** Hilarious Larva-style Red or Yellow cartoon caterpillar with giant googly eyes & goofy grin! */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLarvaFace(
    cx: Float,
    cy: Float,
    r: Float,
    wiggle: Float,
    bounce: Float,
    isRed: Boolean
) {
    val bodyColor = if (isRed) Color(0xFFFF3D3D) else Color(0xFFFFEB3B)
    val bellyColor = if (isRed) Color(0xFFFFCC80) else Color(0xFFFFF9C4)
    val outlineColor = if (isRed) Color(0xFFB71C1C) else Color(0xFFF57F17)

    // Bouncy Larva antennae on top
    val antWobble = wiggle * r * 0.12f
    if (isRed) {
        // Two wiggly red antennae
        drawLine(outlineColor, Offset(cx - r * 0.26f, cy - r * 0.96f), Offset(cx - r * 0.44f + antWobble, cy - r * 1.32f), strokeWidth = r * 0.08f, cap = StrokeCap.Round)
        drawLine(outlineColor, Offset(cx + r * 0.26f, cy - r * 0.96f), Offset(cx + r * 0.44f - antWobble, cy - r * 1.32f), strokeWidth = r * 0.08f, cap = StrokeCap.Round)
        drawCircle(bodyColor, radius = r * 0.11f, center = Offset(cx - r * 0.44f + antWobble, cy - r * 1.32f))
        drawCircle(bodyColor, radius = r * 0.11f, center = Offset(cx + r * 0.44f - antWobble, cy - r * 1.32f))
    } else {
        // Classic Yellow Larva single silly bouncy antenna
        drawLine(outlineColor, Offset(cx, cy - r * 0.96f), Offset(cx + antWobble * 1.4f, cy - r * 1.35f), strokeWidth = r * 0.09f, cap = StrokeCap.Round)
        drawCircle(bodyColor, radius = r * 0.13f, center = Offset(cx + antWobble * 1.4f, cy - r * 1.35f))
    }

    // Chubby sausage/pill caterpillar body
    drawRoundRect(
        color = bodyColor,
        topLeft = Offset(cx - r * 0.86f, cy - r * 1.02f),
        size = Size(r * 1.72f, r * 2.04f),
        cornerRadius = CornerRadius(r * 0.86f, r * 0.86f)
    )
    // Soft striped belly accent
    drawOval(
        color = bellyColor,
        topLeft = Offset(cx - r * 0.58f, cy + r * 0.46f),
        size = Size(r * 1.16f, r * 0.48f)
    )
    drawRoundRect(
        color = outlineColor,
        topLeft = Offset(cx - r * 0.86f, cy - r * 1.02f),
        size = Size(r * 1.72f, r * 2.04f),
        cornerRadius = CornerRadius(r * 0.86f, r * 0.86f),
        style = Stroke(width = r * 0.06f)
    )

    // Giant popping mismatched Larva googly eyes!
    val leftEye = Offset(cx - r * 0.34f, cy - r * 0.34f)
    val rightEye = Offset(cx + r * 0.34f, cy - r * 0.36f)
    val leftR = if (isRed) r * 0.34f else r * 0.30f
    val rightR = if (isRed) r * 0.26f else r * 0.34f
    drawCircle(Color.White, radius = leftR, center = leftEye)
    drawCircle(Color.White, radius = rightR, center = rightEye)
    drawCircle(Color(0xFF212121), radius = leftR, center = leftEye, style = Stroke(width = r * 0.045f))
    drawCircle(Color(0xFF212121), radius = rightR, center = rightEye, style = Stroke(width = r * 0.045f))

    // Crazy rolling tiny pupils
    drawCircle(Color(0xFF111111), radius = r * 0.09f, center = Offset(leftEye.x + r * 0.08f + wiggle * r * 0.06f, leftEye.y + bounce * r * 0.05f))
    drawCircle(Color(0xFF111111), radius = r * 0.085f, center = Offset(rightEye.x - r * 0.08f - wiggle * r * 0.06f, rightEye.y - bounce * r * 0.04f))

    // Huge hilarious wide-open Larva mouth
    val mouthPath = Path().apply {
        moveTo(cx - r * 0.56f, cy + r * 0.14f)
        quadraticTo(cx, cy + r * 0.78f, cx + r * 0.56f, cy + r * 0.14f)
        close()
    }
    drawPath(mouthPath, Color(0xFF6A0026))
    // Silly buck tooth!
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(cx - r * 0.18f, cy + r * 0.15f),
        size = Size(r * 0.22f, r * 0.18f),
        cornerRadius = CornerRadius(r * 0.05f, r * 0.05f)
    )
    // Giant floppy wiggling pink tongue
    val tongueX = cx - r * 0.20f + wiggle * r * 0.12f
    drawRoundRect(
        color = Color(0xFFFF4081),
        topLeft = Offset(tongueX, cy + r * 0.32f),
        size = Size(r * 0.40f, r * 0.48f),
        cornerRadius = CornerRadius(r * 0.20f, r * 0.20f)
    )
}

/** Cute pastel Cheeky Bunny with one floppy ear, buck teeth & teasing tongue! */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCheekyBunnyFace(
    cx: Float,
    cy: Float,
    r: Float,
    wiggle: Float,
    bounce: Float
) {
    // Tall left bunny ear
    drawOval(Color(0xFFFFF8FA), topLeft = Offset(cx - r * 0.62f, cy - r * 1.65f), size = Size(r * 0.42f, r * 0.96f))
    drawOval(Color(0xFFF48FB1), topLeft = Offset(cx - r * 0.52f, cy - r * 1.50f), size = Size(r * 0.22f, r * 0.68f))
    drawOval(Color(0xFFEC407A), topLeft = Offset(cx - r * 0.62f, cy - r * 1.65f), size = Size(r * 0.42f, r * 0.96f), style = Stroke(width = r * 0.045f))

    // Floppy right bunny ear bouncing!
    rotate(degrees = 32f + wiggle * 10f, pivot = Offset(cx + r * 0.38f, cy - r * 0.85f)) {
        drawOval(Color(0xFFFFF8FA), topLeft = Offset(cx + r * 0.20f, cy - r * 1.60f), size = Size(r * 0.42f, r * 0.92f))
        drawOval(Color(0xFFF48FB1), topLeft = Offset(cx + r * 0.30f, cy - r * 1.46f), size = Size(r * 0.22f, r * 0.64f))
        drawOval(Color(0xFFEC407A), topLeft = Offset(cx + r * 0.20f, cy - r * 1.60f), size = Size(r * 0.42f, r * 0.92f), style = Stroke(width = r * 0.045f))
    }

    // Round white-pink bunny face
    drawCircle(Color(0xFFFFF8FA), radius = r * 0.95f, center = Offset(cx, cy + r * 0.05f))
    drawCircle(Color(0xFFEC407A), radius = r * 0.95f, center = Offset(cx, cy + r * 0.05f), style = Stroke(width = r * 0.055f))

    // Rosy cheeks
    drawCircle(Color(0x99FF80AB), radius = r * 0.19f, center = Offset(cx - r * 0.55f, cy + r * 0.22f))
    drawCircle(Color(0x99FF80AB), radius = r * 0.19f, center = Offset(cx + r * 0.55f, cy + r * 0.22f))

    // Winking left eye + big sparkly right eye
    val winkPath = Path().apply {
        moveTo(cx - r * 0.50f, cy - r * 0.08f)
        quadraticTo(cx - r * 0.32f, cy - r * 0.26f, cx - r * 0.14f, cy - r * 0.08f)
    }
    drawPath(winkPath, Color(0xFF3E2723), style = Stroke(width = r * 0.075f, cap = StrokeCap.Round))
    drawCircle(Color(0xFF3E2723), radius = r * 0.15f, center = Offset(cx + r * 0.34f, cy - r * 0.10f))
    drawCircle(Color.White, radius = r * 0.055f, center = Offset(cx + r * 0.29f, cy - r * 0.15f))

    // Twitching pink nose
    drawOval(Color(0xFFFF4081), topLeft = Offset(cx - r * 0.13f, cy + r * 0.06f + bounce * r * 0.03f), size = Size(r * 0.26f, r * 0.17f))

    // Cheeky bunny smile + buck tooth + side tongue
    val smile = Path().apply {
        moveTo(cx - r * 0.32f, cy + r * 0.32f)
        quadraticTo(cx, cy + r * 0.56f, cx + r * 0.32f, cy + r * 0.32f)
    }
    drawPath(smile, Color(0xFF4E342E), style = Stroke(width = r * 0.065f, cap = StrokeCap.Round))
    drawRoundRect(
        color = Color(0xFFFF4081),
        topLeft = Offset(cx + r * 0.04f + wiggle * r * 0.05f, cy + r * 0.38f),
        size = Size(r * 0.24f, r * 0.30f),
        cornerRadius = CornerRadius(r * 0.12f, r * 0.12f)
    )
}

/** Chubby green Silly Frog with giant top eyes & curling teasing pink frog tongue! */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSillyFrogFace(
    cx: Float,
    cy: Float,
    r: Float,
    wiggle: Float,
    bounce: Float
) {
    // Giant frog eye bumps on top of head
    val leftEye = Offset(cx - r * 0.52f, cy - r * 0.68f)
    val rightEye = Offset(cx + r * 0.52f, cy - r * 0.68f)
    drawCircle(Color(0xFF66BB6A), radius = r * 0.42f, center = leftEye)
    drawCircle(Color(0xFF66BB6A), radius = r * 0.42f, center = rightEye)
    drawCircle(Color(0xFF2E7D32), radius = r * 0.42f, center = leftEye, style = Stroke(width = r * 0.05f))
    drawCircle(Color(0xFF2E7D32), radius = r * 0.42f, center = rightEye, style = Stroke(width = r * 0.05f))

    // Wide chubby frog face
    drawOval(Color(0xFF66BB6A), topLeft = Offset(cx - r * 1.08f, cy - r * 0.62f), size = Size(r * 2.16f, r * 1.56f))
    drawOval(Color(0xFF2E7D32), topLeft = Offset(cx - r * 1.08f, cy - r * 0.62f), size = Size(r * 2.16f, r * 1.56f), style = Stroke(width = r * 0.055f))

    // Giant white eyeballs + goofy pupils
    drawCircle(Color.White, radius = r * 0.29f, center = leftEye)
    drawCircle(Color.White, radius = r * 0.29f, center = rightEye)
    drawCircle(Color(0xFF1B1B1B), radius = r * 0.12f, center = Offset(leftEye.x + wiggle * r * 0.07f, leftEye.y + bounce * r * 0.04f))
    drawCircle(Color(0xFF1B1B1B), radius = r * 0.12f, center = Offset(rightEye.x - wiggle * r * 0.07f, rightEye.y - bounce * r * 0.04f))
    drawCircle(Color.White, radius = r * 0.045f, center = Offset(leftEye.x - r * 0.05f, leftEye.y - r * 0.06f))
    drawCircle(Color.White, radius = r * 0.045f, center = Offset(rightEye.x - r * 0.05f, rightEye.y - r * 0.06f))

    // Rosy cheeks
    drawCircle(Color(0x99FF8A80), radius = r * 0.19f, center = Offset(cx - r * 0.68f, cy + r * 0.16f))
    drawCircle(Color(0x99FF8A80), radius = r * 0.19f, center = Offset(cx + r * 0.68f, cy + r * 0.16f))

    // Wide cheeky frog grin
    val grin = Path().apply {
        moveTo(cx - r * 0.66f, cy + r * 0.18f)
        quadraticTo(cx, cy + r * 0.64f, cx + r * 0.66f, cy + r * 0.18f)
    }
    drawPath(grin, Color(0xFF1B5E20), style = Stroke(width = r * 0.075f, cap = StrokeCap.Round))

    // Long bouncy frog tongue sticking out!
    val tongueLen = r * (0.46f + bounce * 0.22f)
    drawRoundRect(
        color = Color(0xFFFF4081),
        topLeft = Offset(cx - r * 0.16f + wiggle * r * 0.09f, cy + r * 0.34f),
        size = Size(r * 0.32f, tongueLen),
        cornerRadius = CornerRadius(r * 0.16f, r * 0.16f)
    )
}
