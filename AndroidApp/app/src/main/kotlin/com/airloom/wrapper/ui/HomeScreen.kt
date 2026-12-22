package com.airloom.wrapper.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airloom.wrapper.AirloomRoute
import com.airloom.wrapper.FriendEntry

/**
 * Step 5A from the sketches: Home screen with Host/Join actions, Friends list,
 * Upgrade Now banner, and bottom navigation bar (Home, +, Profile).
 */
@Composable
fun HomeScreen(
    username: String,
    friends: List<FriendEntry>,
    currentRoute: AirloomRoute,
    onOpenMenu: () -> Unit,
    onHostSession: () -> Unit,
    onJoinSession: () -> Unit,
    onStartWithFriend: (FriendEntry) -> Unit,
    onUpgradeClick: () -> Unit,
    onNavigate: (AirloomRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding(),
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onOpenMenu) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = "Menu",
                        tint = AirloomColors.TextPrimary,
                    )
                }
                AirloomLogoMark(size = 32.dp, showContainer = false)
                Text(
                    text = "Airloom",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                    color = AirloomColors.TextPrimary,
                )
            }

            Surface(
                color = AirloomColors.SurfaceElevated,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, AirloomColors.Border),
                modifier = Modifier.clickable { onNavigate(AirloomRoute.PROFILE) },
            ) {
                Text(
                    text = username,
                    style = MaterialTheme.typography.labelMedium,
                    color = AirloomColors.MeshCyan,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        // Main Scrollable Content
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Host a session (primary pill button)
            Button(
                onClick = onHostSession,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AirloomColors.SignalOrange,
                    contentColor = Color(0xFF1A0B05),
                ),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(
                    text = "Host a session",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Join a session (secondary button)
            OutlinedButton(
                onClick = onJoinSession,
                border = BorderStroke(1.5.dp, AirloomColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = AirloomColors.Surface,
                    contentColor = AirloomColors.TextPrimary,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(
                    text = "Join a session",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Friends",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                    color = AirloomColors.TextPrimary,
                )
                Text(
                    text = "Tap → to start a session",
                    style = MaterialTheme.typography.labelSmall,
                    color = AirloomColors.TextSecondary,
                )
            }

            friends.forEach { friend ->
                FriendCard(
                    friend = friend,
                    onClick = { onStartWithFriend(friend) },
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Upgrade Now Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(AirloomColors.SurfaceElevated, Color(0xFF1F2B38)),
                        ),
                    )
                    .border(1.dp, AirloomColors.SignalOrange.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onUpgradeClick)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = AirloomColors.SignalOrange,
                        )
                        Column {
                            Text(
                                text = "Upgrade Now",
                                style = MaterialTheme.typography.titleMedium,
                                color = AirloomColors.TextPrimary,
                            )
                            Text(
                                text = "Extended relay presets & priority perks",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AirloomColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ArrowForward,
                        contentDescription = "Upgrade details",
                        tint = AirloomColors.SignalOrange,
                    )
                }
            }
        }

        AirloomBottomBar(
            currentRoute = currentRoute,
            onNavigate = onNavigate,
            onQuickHost = onHostSession,
        )
    }
}

@Composable
private fun FriendCard(
    friend: FriendEntry,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = AirloomColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, AirloomColors.Border),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AirloomColors.MeshCyanDim)
                        .border(1.dp, AirloomColors.MeshCyan.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = friend.initial,
                        style = MaterialTheme.typography.titleMedium,
                        color = AirloomColors.MeshCyan,
                    )
                }
                Column {
                    Text(
                        text = friend.username,
                        style = MaterialTheme.typography.titleMedium,
                        color = AirloomColors.TextPrimary,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (friend.isOnline) AirloomColors.ReadyGreen else AirloomColors.TextSecondary,
                                ),
                        )
                        Text(
                            text = if (friend.isOnline) "Online" else "Offline",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (friend.isOnline) AirloomColors.ReadyGreen else AirloomColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(AirloomColors.SurfaceElevated)
                    .border(1.dp, AirloomColors.Border, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowForward,
                    contentDescription = "Start session with ${friend.username}",
                    tint = AirloomColors.TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
fun AirloomBottomBar(
    currentRoute: AirloomRoute,
    onNavigate: (AirloomRoute) -> Unit,
    onQuickHost: () -> Unit,
) {
    Surface(
        color = AirloomColors.Surface,
        border = BorderStroke(1.dp, AirloomColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onNavigate(AirloomRoute.HOME) }) {
                Icon(
                    imageVector = Icons.Rounded.Home,
                    contentDescription = "Home",
                    tint = if (currentRoute == AirloomRoute.HOME) AirloomColors.SignalOrange else AirloomColors.TextSecondary,
                    modifier = Modifier.size(28.dp),
                )
            }
            IconButton(onClick = onQuickHost) {
                Icon(
                    imageVector = Icons.Rounded.AddCircleOutline,
                    contentDescription = "Host a session",
                    tint = AirloomColors.TextPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(onClick = { onNavigate(AirloomRoute.PROFILE) }) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = "Profile",
                    tint = if (currentRoute == AirloomRoute.PROFILE) AirloomColors.SignalOrange else AirloomColors.TextSecondary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}
