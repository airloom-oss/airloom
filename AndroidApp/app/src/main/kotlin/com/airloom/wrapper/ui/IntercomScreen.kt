package com.airloom.wrapper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airloom.wrapper.AirloomUiState
import com.airloom.wrapper.formatNodeId
import kotlin.math.abs

private val HOP_OPTIONS = listOf(1, 2, 3, 5)
private val METER_BAR_WEIGHTS = listOf(0.32f, 0.55f, 0.78f, 0.94f, 1.0f, 0.88f, 1.0f, 0.94f, 0.78f, 0.55f, 0.32f)

@Composable
fun IntercomScreen(
    state: AirloomUiState,
    onPttPressed: () -> Unit,
    onPttReleased: () -> Unit,
    onMaxHopsSelected: (Int) -> Unit,
    onLoopbackToggled: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isReceiving = !state.isTransmitting && state.activeSpeakerNodeId != 0

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HeaderBar(localNodeId = state.localNodeId)

                AirloomStatusCard(state = state, isReceiving = isReceiving)

                AnimatedVisibility(visible = !state.hasMicPermission) {
                    AirloomPermissionBanner(onRequestPermissions = onRequestPermissions)
                }

                AnimatedVisibility(visible = state.errorMessage != null) {
                    AirloomErrorBanner(
                        message = state.errorMessage.orEmpty(),
                        onDismiss = onDismissError,
                    )
                }
            }

            AirloomPttPanel(
                state = state,
                onPttPressed = onPttPressed,
                onPttReleased = onPttReleased,
                onRequestPermissions = onRequestPermissions,
            )

            AirloomControlsPanel(
                maxHops = state.maxHops,
                loopbackTestEnabled = state.loopbackTestEnabled,
                onMaxHopsSelected = onMaxHopsSelected,
                onLoopbackToggled = onLoopbackToggled,
            )
        }
    }
}

/**
 * Reusable live Push-to-Talk panel embedded inside ActiveSessionScreen and IntercomScreen.
 */
@Composable
fun AirloomPttPanel(
    state: AirloomUiState,
    onPttPressed: () -> Unit,
    onPttReleased: () -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isReceiving = !state.isTransmitting && state.activeSpeakerNodeId != 0
    val activeLevel = if (state.isTransmitting) state.txLevel else state.rxLevel
    val activeColor = when {
        state.isTransmitting -> AirloomColors.SignalOrange
        isReceiving -> AirloomColors.MeshCyan
        else -> AirloomColors.Border
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SignalMeter(
            level = activeLevel,
            isActive = state.isTransmitting || isReceiving,
            accentColor = activeColor,
            statusLabel = when {
                state.isTransmitting -> "TRANSMITTING · ${state.maxHops} HOP MAX"
                isReceiving -> "RECEIVING FROM ${formatNodeId(state.activeSpeakerNodeId)}"
                else -> "CHANNEL STANDBY"
            },
        )

        PushToTalkButton(
            isTransmitting = state.isTransmitting,
            isReceiving = isReceiving,
            hasMicPermission = state.hasMicPermission,
            onPressStart = onPttPressed,
            onPressEnd = onPttReleased,
            onRequestPermissions = onRequestPermissions,
        )
    }
}

@Composable
private fun HeaderBar(localNodeId: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AirloomColors.SignalOrangeDim)
                    .border(1.dp, AirloomColors.SignalOrange.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CellTower,
                    contentDescription = null,
                    tint = AirloomColors.SignalOrange,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column {
                Text(
                    text = "Airloom",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AirloomColors.TextPrimary,
                )
                Text(
                    text = "OFF-GRID MESH INTERCOM",
                    style = MaterialTheme.typography.labelSmall,
                    color = AirloomColors.TextSecondary,
                )
            }
        }

        Surface(
            color = AirloomColors.SurfaceElevated,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, AirloomColors.Border),
        ) {
            Text(
                text = formatNodeId(localNodeId),
                style = MaterialTheme.typography.labelMedium,
                color = AirloomColors.MeshCyan,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
fun AirloomStatusCard(
    state: AirloomUiState,
    isReceiving: Boolean,
    modifier: Modifier = Modifier,
) {
    val coreDotColor = if (state.nativeBridgeReady) AirloomColors.ReadyGreen else AirloomColors.ErrorRed
    val transportDotColor = when {
        state.transportAttached -> AirloomColors.ReadyGreen
        state.loopbackTestEnabled -> AirloomColors.MeshCyan
        else -> AirloomColors.WarningAmber
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = AirloomColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, AirloomColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDotRow(
                    color = coreDotColor,
                    label = if (state.nativeBridgeReady) "Swift Mesh Core Ready" else "Swift Core Offline",
                )
                StatusDotRow(
                    color = transportDotColor,
                    label = when {
                        state.transportAttached -> "Radio Active"
                        state.loopbackTestEnabled -> "Loopback Mode"
                        else -> "Awaiting Radio"
                    },
                )
            }

            if (state.nativeBridgeError != null) {
                Text(
                    text = state.nativeBridgeError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AirloomColors.ErrorRed,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatChip(
                    label = "TX FRAMES",
                    value = state.txFrameCount.toString(),
                    accent = if (state.isTransmitting) AirloomColors.SignalOrange else AirloomColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                StatChip(
                    label = "RX FRAMES",
                    value = state.rxFrameCount.toString(),
                    accent = if (isReceiving) AirloomColors.MeshCyan else AirloomColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                StatChip(
                    label = "PACKETS",
                    value = state.broadcastPacketCount.toString(),
                    accent = AirloomColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StatusDotRow(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = AirloomColors.TextSecondary,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun StatChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(AirloomColors.SurfaceElevated)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = accent,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = AirloomColors.TextSecondary,
            fontSize = 9.sp,
        )
    }
}

@Composable
private fun SignalMeter(
    level: Float,
    isActive: Boolean,
    accentColor: Color,
    statusLabel: String,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(44.dp),
        ) {
            METER_BAR_WEIGHTS.forEachIndexed { index, weight ->
                val centerBias = 1f - (abs(index - METER_BAR_WEIGHTS.size / 2) * 0.08f)
                val targetHeightFraction = if (isActive) {
                    (0.18f + level * weight * centerBias * 0.9f).coerceIn(0.18f, 1f)
                } else {
                    0.14f
                }
                val animatedFraction by animateFloatAsState(
                    targetValue = targetHeightFraction,
                    animationSpec = tween(durationMillis = 70),
                    label = "meterBar$index",
                )
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height((44f * animatedFraction).dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            if (isActive) accentColor else AirloomColors.Border.copy(alpha = 0.7f),
                        ),
                )
            }
        }

        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelMedium,
            color = if (isActive) accentColor else AirloomColors.TextSecondary,
        )
    }
}

@Composable
private fun PushToTalkButton(
    isTransmitting: Boolean,
    isReceiving: Boolean,
    hasMicPermission: Boolean,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val pulseTransition = rememberInfiniteTransition(label = "pttPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pttPulseScale",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isTransmitting) 0.95f else 1.0f,
        animationSpec = tween(durationMillis = 90),
        label = "pttPressScale",
    )

    val ringColor = when {
        isTransmitting -> AirloomColors.SignalOrange
        isReceiving -> AirloomColors.MeshCyan
        else -> AirloomColors.Border
    }

    val buttonBrush = when {
        isTransmitting -> Brush.radialGradient(
            colors = listOf(Color(0xFFFF8659), AirloomColors.SignalOrange, Color(0xFFC4421A)),
        )
        isReceiving -> Brush.radialGradient(
            colors = listOf(AirloomColors.MeshCyanDim, AirloomColors.SurfaceElevated),
        )
        else -> Brush.radialGradient(
            colors = listOf(Color(0xFF28323D), AirloomColors.SurfaceElevated),
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(220.dp),
    ) {
        if (isTransmitting || isReceiving) {
            Box(
                modifier = Modifier
                    .size(196.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(ringColor.copy(alpha = 0.16f))
                    .border(2.dp, ringColor.copy(alpha = 0.4f), CircleShape),
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(182.dp)
                .scale(pressScale)
                .clip(CircleShape)
                .background(buttonBrush)
                .border(
                    width = if (isTransmitting) 3.dp else 2.dp,
                    color = ringColor,
                    shape = CircleShape,
                )
                .pointerInput(hasMicPermission) {
                    if (!hasMicPermission) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            val up = waitForUpOrCancellation()
                            if (up != null) {
                                onRequestPermissions()
                            }
                        }
                    } else {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onPressStart()
                            waitForUpOrCancellation()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPressEnd()
                        }
                    }
                },
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = when {
                        !hasMicPermission -> Icons.Rounded.MicOff
                        isReceiving && !isTransmitting -> Icons.Rounded.GraphicEq
                        else -> Icons.Rounded.Mic
                    },
                    contentDescription = "Push to talk",
                    tint = when {
                        isTransmitting -> Color(0xFF1A0B05)
                        isReceiving -> AirloomColors.MeshCyan
                        !hasMicPermission -> AirloomColors.WarningAmber
                        else -> AirloomColors.TextPrimary
                    },
                    modifier = Modifier.size(52.dp),
                )
                Text(
                    text = when {
                        !hasMicPermission -> "ENABLE MIC"
                        isTransmitting -> "RELEASE TO STOP"
                        isReceiving -> "HOLD TO REPLY"
                        else -> "HOLD TO TALK"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = when {
                        isTransmitting -> Color(0xFF1A0B05)
                        isReceiving -> AirloomColors.MeshCyan
                        !hasMicPermission -> AirloomColors.WarningAmber
                        else -> AirloomColors.TextSecondary
                    },
                )
            }
        }
    }
}

@Composable
fun AirloomControlsPanel(
    maxHops: Int,
    loopbackTestEnabled: Boolean,
    onMaxHopsSelected: (Int) -> Unit,
    onLoopbackToggled: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = AirloomColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, AirloomColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Max Relay Hops",
                        style = MaterialTheme.typography.titleMedium,
                        color = AirloomColors.TextPrimary,
                    )
                    Text(
                        text = "Packet TTL sent to Swift router",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AirloomColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HOP_OPTIONS.forEach { hops ->
                        val selected = hops == maxHops
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 36.dp, height = 32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) AirloomColors.SignalOrange else AirloomColors.SurfaceElevated,
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) AirloomColors.SignalOrange else AirloomColors.Border,
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable { onMaxHopsSelected(hops) },
                        ) {
                            Text(
                                text = hops.toString(),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) Color(0xFF1A0B05) else AirloomColors.TextPrimary,
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(AirloomColors.Border),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Local Audio Loopback",
                        style = MaterialTheme.typography.titleMedium,
                        color = AirloomColors.TextPrimary,
                    )
                    Text(
                        text = "Test mic & speaker before radio transport is wired",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AirloomColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = loopbackTestEnabled,
                    onCheckedChange = onLoopbackToggled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF061B26),
                        checkedTrackColor = AirloomColors.MeshCyan,
                        uncheckedThumbColor = AirloomColors.TextSecondary,
                        uncheckedTrackColor = AirloomColors.SurfaceElevated,
                        uncheckedBorderColor = AirloomColors.Border,
                    ),
                )
            }
        }
    }
}

@Composable
fun AirloomPermissionBanner(onRequestPermissions: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = AirloomColors.SignalOrangeDim,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, AirloomColors.SignalOrange.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Microphone & nearby radio access needed",
                style = MaterialTheme.typography.bodyMedium,
                color = AirloomColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onRequestPermissions,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AirloomColors.SignalOrange,
                    contentColor = Color(0xFF1A0B05),
                ),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(text = "Grant", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun AirloomErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF2D1618),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, AirloomColors.ErrorRed.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = AirloomColors.ErrorRed,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss error",
                    tint = AirloomColors.ErrorRed,
                )
            }
        }
    }
}
