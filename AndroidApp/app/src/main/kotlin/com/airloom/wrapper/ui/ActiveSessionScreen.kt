package com.airloom.wrapper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airloom.wrapper.AirloomUiState
import com.airloom.wrapper.ChatMessage
import com.airloom.wrapper.SessionConfig

/**
 * Step 6 from the sketches: Active session view with left participant rail & leave icon,
 * online peer header with Walkie-Talkie button (opens live PTT powered by AirloomAudioEngine + AirloomNative),
 * chat bubbles, and attachment/message composer.
 */
@Composable
fun ActiveSessionScreen(
    session: SessionConfig,
    state: AirloomUiState,
    onSendMessage: (String) -> Unit,
    onSendAttachment: (String) -> Unit,
    onToggleWalkieTalkie: (Boolean) -> Unit,
    onPttPressed: () -> Unit,
    onPttReleased: () -> Unit,
    onMaxHopsSelected: (Int) -> Unit,
    onLoopbackToggled: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onDismissError: () -> Unit,
    onLeaveSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf("") }
    var showAttachTray by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val peer = session.members.firstOrNull { !it.isYou } ?: session.members.first()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        // Top session name bar
        Surface(
            color = AirloomColors.Surface,
            border = BorderStroke(1.dp, AirloomColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = session.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                        color = AirloomColors.TextPrimary,
                    )
                    Text(
                        text = "CODE ${session.code} • ${session.members.size} users",
                        style = MaterialTheme.typography.labelSmall,
                        color = AirloomColors.TextSecondary,
                    )
                }

                // Walkie-Talkie / Call toggle button (Step 6 sketch phone icon)
                Surface(
                    color = if (state.isWalkieTalkieOpen) AirloomColors.SignalOrange else AirloomColors.SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (state.isWalkieTalkieOpen) AirloomColors.SignalOrange else AirloomColors.Border,
                    ),
                ) {
                    IconButton(onClick = { onToggleWalkieTalkie(!state.isWalkieTalkieOpen) }) {
                        Icon(
                            imageVector = if (state.isWalkieTalkieOpen) Icons.Rounded.Close else Icons.Rounded.Phone,
                            contentDescription = if (state.isWalkieTalkieOpen) "Close walkie-talkie" else "Open walkie-talkie",
                            tint = if (state.isWalkieTalkieOpen) Color(0xFF1A0B05) else AirloomColors.SignalOrange,
                        )
                    }
                }
            }
        }

        // Body: slim participant rail on left + chat / walkie-talkie pane on right
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            // Left Participant Rail with leave icon at bottom (matching sketch)
            Column(
                modifier = Modifier
                    .width(56.dp)
                    .fillMaxHeight()
                    .background(AirloomColors.Surface)
                    .border(width = 1.dp, color = AirloomColors.Border)
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    session.members.forEach { member ->
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (member.isYou) AirloomColors.SignalOrangeDim else AirloomColors.MeshCyanDim,
                                )
                                .border(
                                    1.dp,
                                    if (member.isYou) AirloomColors.SignalOrange else AirloomColors.MeshCyan,
                                    CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = member.username,
                                tint = if (member.isYou) AirloomColors.SignalOrange else AirloomColors.MeshCyan,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                IconButton(onClick = onLeaveSession) {
                    Icon(
                        imageVector = Icons.Rounded.ExitToApp,
                        contentDescription = "Leave session",
                        tint = AirloomColors.ErrorRed,
                    )
                }
            }

            // Right Chat + Embedded Live Walkie-Talkie Column
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                // Active peer strip ("Broski / Online")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AirloomColors.SurfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(AirloomColors.ReadyGreen),
                        )
                        Text(
                            text = peer.username,
                            style = MaterialTheme.typography.titleMedium,
                            color = AirloomColors.TextPrimary,
                        )
                        Text(
                            text = "Online",
                            style = MaterialTheme.typography.labelSmall,
                            color = AirloomColors.ReadyGreen,
                        )
                    }

                    Text(
                        text = if (state.isWalkieTalkieOpen) "PTT LIVE" else "CHAT",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.isWalkieTalkieOpen) AirloomColors.SignalOrange else AirloomColors.MeshCyan,
                    )
                }

                // Expandable Live Push-to-Talk Intercom Panel (real AirloomAudioEngine + AirloomNative)
                AnimatedVisibility(
                    visible = state.isWalkieTalkieOpen,
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .background(AirloomColors.Background)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AnimatedVisibility(visible = !state.hasMicPermission) {
                            AirloomPermissionBanner(onRequestPermissions = onRequestPermissions)
                        }
                        AnimatedVisibility(visible = state.errorMessage != null) {
                            AirloomErrorBanner(
                                message = state.errorMessage.orEmpty(),
                                onDismiss = onDismissError,
                            )
                        }
                        AirloomStatusCard(
                            state = state,
                            isReceiving = !state.isTransmitting && state.activeSpeakerNodeId != 0,
                        )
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

                // Messages List
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        MessageBubble(message = message)
                    }
                }

                // Quick Attachment Tray
                AnimatedVisibility(visible = showAttachTray) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AirloomColors.Surface)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AssistChip(
                            onClick = {
                                onSendAttachment("Shared photo")
                                showAttachTray = false
                            },
                            label = { Text("Photo") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = AirloomColors.SurfaceElevated,
                                labelColor = AirloomColors.TextPrimary,
                                leadingIconContentColor = AirloomColors.MeshCyan,
                            ),
                        )
                        AssistChip(
                            onClick = {
                                showAttachTray = false
                                onToggleWalkieTalkie(true)
                            },
                            label = { Text("PTT Voice") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = AirloomColors.SurfaceElevated,
                                labelColor = AirloomColors.TextPrimary,
                                leadingIconContentColor = AirloomColors.SignalOrange,
                            ),
                        )
                        AssistChip(
                            onClick = {
                                onSendAttachment("Shared location ping")
                                showAttachTray = false
                            },
                            label = { Text("Ping") },
                            leadingIcon = {
                                Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = AirloomColors.SurfaceElevated,
                                labelColor = AirloomColors.TextPrimary,
                                leadingIconContentColor = AirloomColors.ReadyGreen,
                            ),
                        )
                    }
                }

                // Message Input Bar ("+  Enter message  ↑")
                Surface(
                    color = AirloomColors.Surface,
                    border = BorderStroke(1.dp, AirloomColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        IconButton(
                            onClick = { showAttachTray = !showAttachTray },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(AirloomColors.SurfaceElevated),
                        ) {
                            Icon(
                                imageVector = if (showAttachTray) Icons.Rounded.Close else Icons.Rounded.Add,
                                contentDescription = "Attach",
                                tint = AirloomColors.TextPrimary,
                            )
                        }

                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            placeholder = {
                                Text(
                                    text = "Enter message",
                                    color = AirloomColors.TextSecondary.copy(alpha = 0.7f),
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (draft.isNotBlank()) {
                                        onSendMessage(draft)
                                        draft = ""
                                    }
                                },
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AirloomColors.SignalOrange,
                                unfocusedBorderColor = AirloomColors.Border,
                                focusedContainerColor = AirloomColors.Background,
                                unfocusedContainerColor = AirloomColors.Background,
                                focusedTextColor = AirloomColors.TextPrimary,
                                unfocusedTextColor = AirloomColors.TextPrimary,
                                cursorColor = AirloomColors.SignalOrange,
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f),
                        )

                        IconButton(
                            onClick = {
                                if (draft.isNotBlank()) {
                                    onSendMessage(draft)
                                    draft = ""
                                }
                            },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(AirloomColors.SignalOrange),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "Send message",
                                tint = Color(0xFF1A0B05),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    val arrangement = if (message.isOutgoing) Arrangement.End else Arrangement.Start
    val bubbleColor = if (message.isOutgoing) AirloomColors.SignalOrangeDim else AirloomColors.SurfaceElevated
    val borderColor = if (message.isOutgoing) AirloomColors.SignalOrange.copy(alpha = 0.45f) else AirloomColors.Border

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = arrangement,
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (message.isOutgoing) 16.dp else 4.dp,
                bottomEnd = if (message.isOutgoing) 4.dp else 16.dp,
            ),
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.widthIn(max = 240.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (message.attachmentLabel != null) {
                    Box(
                        modifier = Modifier
                            .size(width = 180.dp, height = 100.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AirloomColors.Background)
                            .border(1.dp, AirloomColors.Border, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = AirloomColors.MeshCyan,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = message.attachmentLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = AirloomColors.TextSecondary,
                            )
                        }
                    }
                } else {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AirloomColors.TextPrimary,
                    )
                }

                Text(
                    text = message.timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = AirloomColors.TextSecondary,
                    fontSize = 10.sp,
                )
            }
        }
    }
}
