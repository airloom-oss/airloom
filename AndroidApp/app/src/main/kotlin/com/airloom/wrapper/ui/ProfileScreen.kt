package com.airloom.wrapper.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airloom.wrapper.AirloomRoute
import com.airloom.wrapper.AirloomUiState
import com.airloom.wrapper.formatNodeId

/**
 * Profile & radio diagnostics screen: displays the user's access code, local node ID,
 * Swift mesh core status, max relay hops, and local audio loopback controls.
 */
@Composable
fun ProfileScreen(
    state: AirloomUiState,
    onBack: () -> Unit,
    onHostSession: () -> Unit,
    onNavigate: (AirloomRoute) -> Unit,
    onMaxHopsSelected: (Int) -> Unit,
    onLoopbackToggled: (Boolean) -> Unit,
    onCodeCopied: (String) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = AirloomColors.TextPrimary,
                )
            }
            Text(
                text = "Profile & Mesh Setup",
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                color = AirloomColors.TextPrimary,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Access Code card
            Surface(
                color = AirloomColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AirloomColors.SignalOrange.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (state.isGuest) "Guest Profile" else state.username,
                            style = MaterialTheme.typography.titleMedium,
                            color = AirloomColors.TextPrimary,
                        )
                        Text(
                            text = "ACCESS CODE",
                            style = MaterialTheme.typography.labelSmall,
                            color = AirloomColors.TextSecondary,
                        )
                        Text(
                            text = state.accessCode.ifBlank { "GUEST" },
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 4.sp,
                                fontSize = 24.sp,
                            ),
                            color = AirloomColors.SignalOrange,
                        )
                        Text(
                            text = "Node ID: ${formatNodeId(state.localNodeId)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AirloomColors.MeshCyan,
                        )
                    }

                    if (state.accessCode.isNotBlank()) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.accessCode))
                                onCodeCopied("Copied access code ${state.accessCode}")
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy access code",
                                tint = AirloomColors.MeshCyan,
                            )
                        }
                    }
                }
            }

            // Reuses the real Swift Core status card & ControlsPanel from IntercomScreen.kt
            AirloomStatusCard(
                state = state,
                isReceiving = !state.isTransmitting && state.activeSpeakerNodeId != 0,
            )

            AirloomControlsPanel(
                maxHops = state.maxHops,
                loopbackTestEnabled = state.loopbackTestEnabled,
                onMaxHopsSelected = onMaxHopsSelected,
                onLoopbackToggled = onLoopbackToggled,
            )

            Spacer(modifier = Modifier.height(6.dp))

            OutlinedButton(
                onClick = onSignOut,
                border = BorderStroke(1.dp, AirloomColors.ErrorRed.copy(alpha = 0.55f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = AirloomColors.ErrorRed,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Logout,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(text = "Sign out", fontWeight = FontWeight.SemiBold)
            }
        }

        AirloomBottomBar(
            currentRoute = AirloomRoute.PROFILE,
            onNavigate = onNavigate,
            onQuickHost = onHostSession,
        )
    }
}
