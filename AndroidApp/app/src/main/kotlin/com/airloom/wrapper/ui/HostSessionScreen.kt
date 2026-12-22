package com.airloom.wrapper.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airloom.wrapper.DeviceConnectionMode
import com.airloom.wrapper.MAX_SESSION_MEMBERS

/**
 * Step 5B from the sketches: Host a session configuration screen
 * (up to 8 members, device connection radio options, late-join toggle).
 */
@Composable
fun HostSessionScreen(
    defaultUsername: String,
    onBack: () -> Unit,
    onStartHosting: (name: String, mode: DeviceConnectionMode, allowLateJoin: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var sessionName by remember(defaultUsername) { mutableStateOf("${defaultUsername}'s session") }
    var selectedMode by remember { mutableStateOf(DeviceConnectionMode.ALL_PLATFORMS_BLE) }
    var allowLateJoin by remember { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        // Top App Bar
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
                text = "Host a session",
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                color = AirloomColors.TextPrimary,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "Max $MAX_SESSION_MEMBERS",
                style = MaterialTheme.typography.labelSmall,
                color = AirloomColors.MeshCyan,
                modifier = Modifier.padding(end = 12.dp),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Session Name
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Name:",
                    style = MaterialTheme.typography.titleMedium,
                    color = AirloomColors.TextPrimary,
                )
                OutlinedTextField(
                    value = sessionName,
                    onValueChange = { sessionName = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "John_Doe's session",
                            color = AirloomColors.TextSecondary.copy(alpha = 0.6f),
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AirloomColors.SignalOrange,
                        unfocusedBorderColor = AirloomColors.Border,
                        focusedContainerColor = AirloomColors.Surface,
                        unfocusedContainerColor = AirloomColors.Surface,
                        focusedTextColor = AirloomColors.TextPrimary,
                        unfocusedTextColor = AirloomColors.TextPrimary,
                        cursorColor = AirloomColors.SignalOrange,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Device Connection Mode Radio Options (BLE across all platforms)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Device Connection (BLE)",
                    style = MaterialTheme.typography.titleMedium,
                    color = AirloomColors.TextPrimary,
                )
                Text(
                    text = "All platforms communicate via shared Bluetooth LE GATT mesh.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AirloomColors.TextSecondary,
                    fontSize = 12.sp,
                )

                DeviceConnectionMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedMode = mode },
                        color = if (isSelected) AirloomColors.SurfaceElevated else AirloomColors.Surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) AirloomColors.SignalOrange else AirloomColors.Border,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedMode = mode },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = AirloomColors.SignalOrange,
                                    unselectedColor = AirloomColors.TextSecondary,
                                ),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = AirloomColors.TextPrimary,
                                )
                                Text(
                                    text = mode.subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AirloomColors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }

            // Allow late join toggle
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = AirloomColors.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AirloomColors.Border),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "People can join after you start the session",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AirloomColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = allowLateJoin,
                        onCheckedChange = { allowLateJoin = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF1A0B05),
                            checkedTrackColor = AirloomColors.SignalOrange,
                            uncheckedThumbColor = AirloomColors.TextSecondary,
                            uncheckedTrackColor = AirloomColors.SurfaceElevated,
                            uncheckedBorderColor = AirloomColors.Border,
                        ),
                    )
                }
            }
        }

        // Start button pinned cleanly at bottom
        BoxFooterButton(
            label = "Start",
            onClick = { onStartHosting(sessionName, selectedMode, allowLateJoin) },
        )
    }
}

@Composable
fun BoxFooterButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = AirloomColors.Surface,
        border = BorderStroke(1.dp, AirloomColors.Border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Button(
            onClick = onClick,
            colors = ButtonDefaults.buttonColors(
                containerColor = AirloomColors.SignalOrange,
                contentColor = Color(0xFF1A0B05),
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .height(52.dp),
        ) {
            Text(
                text = label,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
