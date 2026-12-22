package com.airloom.wrapper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * Allows signed-in users and guests (no account required) to join a nearby session via its 6-char code.
 */
@Composable
fun JoinSessionScreen(
    isGuest: Boolean,
    defaultDisplayName: String,
    errorMessage: String?,
    onBack: () -> Unit,
    onJoin: (code: String, displayName: String) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sessionCode by remember { mutableStateOf("") }
    var displayName by remember(defaultDisplayName, isGuest) {
        mutableStateOf(if (isGuest) "Broski" else defaultDisplayName)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding()
            .imePadding(),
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
                text = if (isGuest) "Join as Guest" else "Join a session",
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                color = AirloomColors.TextPrimary,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (isGuest) {
                OfflineReadyBadge(label = "NO ACCOUNT NEEDED")
            }

            Surface(
                color = AirloomColors.Surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, AirloomColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Session Code",
                        style = MaterialTheme.typography.titleMedium,
                        color = AirloomColors.TextPrimary,
                    )

                    OutlinedTextField(
                        value = sessionCode,
                        onValueChange = { raw ->
                            sessionCode = raw.uppercase(Locale.US).filter { it.isLetterOrDigit() }.take(6)
                            if (errorMessage != null) onClearError()
                        },
                        placeholder = {
                            Text(
                                text = "Y9QZ3X",
                                color = AirloomColors.TextSecondary.copy(alpha = 0.55f),
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 4.sp,
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 26.sp,
                            letterSpacing = 5.sp,
                            textAlign = TextAlign.Center,
                            color = AirloomColors.MeshCyan,
                        ),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AirloomColors.MeshCyan,
                            unfocusedBorderColor = AirloomColors.Border,
                            focusedContainerColor = AirloomColors.Background,
                            unfocusedContainerColor = AirloomColors.Background,
                            cursorColor = AirloomColors.MeshCyan,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = "Your Display Name",
                        style = MaterialTheme.typography.titleMedium,
                        color = AirloomColors.TextPrimary,
                    )

                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        singleLine = true,
                        placeholder = {
                            Text(text = "Broski", color = AirloomColors.TextSecondary.copy(alpha = 0.55f))
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AirloomColors.SignalOrange,
                            unfocusedBorderColor = AirloomColors.Border,
                            focusedContainerColor = AirloomColors.Background,
                            unfocusedContainerColor = AirloomColors.Background,
                            focusedTextColor = AirloomColors.TextPrimary,
                            unfocusedTextColor = AirloomColors.TextPrimary,
                            cursorColor = AirloomColors.SignalOrange,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    AnimatedVisibility(visible = errorMessage != null) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = AirloomColors.ErrorRed,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Ask the session host for the 6-character code shown at the top of their lobby screen.",
                style = MaterialTheme.typography.bodyMedium,
                color = AirloomColors.TextSecondary,
            )
        }

        BoxFooterButton(
            label = "Join Session",
            onClick = { onJoin(sessionCode, displayName) },
        )
    }
}
