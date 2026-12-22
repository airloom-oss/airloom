package com.airloom.wrapper.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airloom.wrapper.MAX_SESSION_MEMBERS
import com.airloom.wrapper.SessionConfig
import com.airloom.wrapper.SessionMember

/**
 * Step 5C from the sketches: Lobby showing prominent session CODE (e.g. Y9QZ3X),
 * connected members (up to 8), user count badge, and Start button.
 */
@Composable
fun SessionLobbyScreen(
    session: SessionConfig,
    onBack: () -> Unit,
    onStartSession: () -> Unit,
    onCodeCopied: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding(),
    ) {
        // Header with prominent CODE display
        Surface(
            color = AirloomColors.Surface,
            border = BorderStroke(1.dp, AirloomColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = AirloomColors.TextPrimary,
                        )
                    }
                    Text(
                        text = "CODE:",
                        style = MaterialTheme.typography.labelMedium,
                        color = AirloomColors.TextSecondary,
                    )
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(session.code))
                            onCodeCopied("Copied session code ${session.code}")
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy session code",
                            tint = AirloomColors.MeshCyan,
                        )
                    }
                }

                Text(
                    text = session.code,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 38.sp,
                        letterSpacing = 6.sp,
                    ),
                    color = AirloomColors.SignalOrange,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "${session.name} • ${session.connectionMode.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AirloomColors.TextSecondary,
                    fontSize = 12.sp,
                )
            }
        }

        // Members list (up to 8)
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    text = "WAITING ROOM (${session.members.size} / $MAX_SESSION_MEMBERS)",
                    style = MaterialTheme.typography.labelSmall,
                    color = AirloomColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            items(session.members) { member ->
                LobbyMemberRow(member = member)
            }
        }

        // Bottom bar with user count + Start button
        Surface(
            color = AirloomColors.Surface,
            border = BorderStroke(1.dp, AirloomColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = null,
                        tint = AirloomColors.MeshCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "${session.members.size} ${if (session.members.size == 1) "user" else "users"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = AirloomColors.TextPrimary,
                    )
                    if (session.allowLateJoin) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "• Late join enabled",
                            style = MaterialTheme.typography.labelSmall,
                            color = AirloomColors.ReadyGreen,
                        )
                    }
                }

                Button(
                    onClick = onStartSession,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AirloomColors.SignalOrange,
                        contentColor = Color(0xFF1A0B05),
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(
                        text = "Start",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun LobbyMemberRow(member: SessionMember) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = AirloomColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (member.isYou) AirloomColors.SignalOrange.copy(alpha = 0.55f) else AirloomColors.Border,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (member.isYou) AirloomColors.SignalOrangeDim else AirloomColors.MeshCyanDim)
                    .border(
                        1.dp,
                        if (member.isYou) AirloomColors.SignalOrange else AirloomColors.MeshCyan,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = if (member.isYou) AirloomColors.SignalOrange else AirloomColors.MeshCyan,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = member.displayLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = AirloomColors.TextPrimary,
                )
                Text(
                    text = if (member.isHost) "Host • Ready" else "Connected",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AirloomColors.ReadyGreen,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
