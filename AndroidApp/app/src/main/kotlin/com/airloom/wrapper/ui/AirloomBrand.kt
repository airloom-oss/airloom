package com.airloom.wrapper.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SignalCellularOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Airloom tower-A emblem with radiating signal waves (and optional speech bubble / radio accents),
 * matching the hand-drawn app icon sketches.
 */
@Composable
fun AirloomLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    animated: Boolean = false,
    showContainer: Boolean = true,
) {
    val wavePhase = if (animated) {
        val transition = rememberInfiniteTransition(label = "airloomWave")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "airloomWavePhase",
        )
        value
    } else {
        0.5f
    }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val unit = minOf(w, h)

        if (showContainer) {
            drawRoundRect(
                color = AirloomColors.Surface,
                topLeft = Offset(unit * 0.04f, unit * 0.04f),
                size = Size(unit * 0.92f, unit * 0.92f),
                cornerRadius = CornerRadius(unit * 0.22f, unit * 0.22f),
            )
            drawRoundRect(
                color = AirloomColors.SignalOrange,
                topLeft = Offset(unit * 0.04f, unit * 0.04f),
                size = Size(unit * 0.92f, unit * 0.92f),
                cornerRadius = CornerRadius(unit * 0.22f, unit * 0.22f),
                style = Stroke(width = unit * 0.042f),
            )
        }

        // Radiating radio wave arcs above tower-A
        val waveAlphaOuter = if (animated) ((1f - wavePhase) * 0.95f).coerceIn(0.15f, 0.95f) else 0.95f
        val waveAlphaInner = if (animated) (((1f - ((wavePhase + 0.5f) % 1f)) * 0.95f)).coerceIn(0.2f, 0.95f) else 0.95f

        val outerRadius = unit * (if (animated) 0.22f + wavePhase * 0.08f else 0.24f)
        drawArc(
            color = AirloomColors.MeshCyan.copy(alpha = waveAlphaOuter),
            startAngle = 215f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(w / 2f - outerRadius, h * 0.37f - outerRadius),
            size = Size(outerRadius * 2f, outerRadius * 2f),
            style = Stroke(width = unit * 0.045f, cap = StrokeCap.Round),
        )

        val innerRadius = unit * 0.145f
        drawArc(
            color = AirloomColors.SignalOrange.copy(alpha = waveAlphaInner),
            startAngle = 215f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(w / 2f - innerRadius, h * 0.37f - innerRadius),
            size = Size(innerRadius * 2f, innerRadius * 2f),
            style = Stroke(width = unit * 0.045f, cap = StrokeCap.Round),
        )

        // Tower-shaped letter "A"
        val apex = Offset(w * 0.50f, h * 0.37f)
        val leftFoot = Offset(w * 0.33f, h * 0.78f)
        val rightFoot = Offset(w * 0.67f, h * 0.78f)
        val barLeft = Offset(w * 0.38f, h * 0.64f)
        val barRight = Offset(w * 0.62f, h * 0.64f)

        val strokeWidth = unit * 0.068f
        drawLine(AirloomColors.TextPrimary, apex, leftFoot, strokeWidth = strokeWidth, cap = StrokeCap.Round)
        drawLine(AirloomColors.TextPrimary, apex, rightFoot, strokeWidth = strokeWidth, cap = StrokeCap.Round)
        drawLine(AirloomColors.TextPrimary, barLeft, barRight, strokeWidth = unit * 0.056f, cap = StrokeCap.Round)
        drawCircle(color = AirloomColors.SignalOrange, radius = unit * 0.048f, center = apex)

        if (showContainer) {
            // Speech bubble accent on left
            drawRoundRect(
                color = AirloomColors.SurfaceElevated,
                topLeft = Offset(unit * 0.14f, unit * 0.45f),
                size = Size(unit * 0.17f, unit * 0.15f),
                cornerRadius = CornerRadius(unit * 0.06f, unit * 0.06f),
            )
            drawRoundRect(
                color = AirloomColors.MeshCyan,
                topLeft = Offset(unit * 0.14f, unit * 0.45f),
                size = Size(unit * 0.17f, unit * 0.15f),
                cornerRadius = CornerRadius(unit * 0.06f, unit * 0.06f),
                style = Stroke(width = unit * 0.025f),
            )

            // Mini walkie-talkie accent on right
            drawRoundRect(
                color = AirloomColors.SurfaceElevated,
                topLeft = Offset(unit * 0.71f, unit * 0.47f),
                size = Size(unit * 0.13f, unit * 0.19f),
                cornerRadius = CornerRadius(unit * 0.035f, unit * 0.035f),
            )
            drawRoundRect(
                color = AirloomColors.ReadyGreen,
                topLeft = Offset(unit * 0.71f, unit * 0.47f),
                size = Size(unit * 0.13f, unit * 0.19f),
                cornerRadius = CornerRadius(unit * 0.035f, unit * 0.035f),
                style = Stroke(width = unit * 0.025f),
            )
            drawLine(
                color = AirloomColors.ReadyGreen,
                start = Offset(unit * 0.775f, unit * 0.41f),
                end = Offset(unit * 0.775f, unit * 0.47f),
                strokeWidth = unit * 0.025f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun OfflineReadyBadge(
    modifier: Modifier = Modifier,
    label: String = "WORKS OFFLINE",
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(AirloomColors.MeshCyanDim)
            .border(1.dp, AirloomColors.MeshCyan.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SignalCellularOff,
            contentDescription = null,
            tint = AirloomColors.MeshCyan,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = AirloomColors.MeshCyan,
        )
    }
}
