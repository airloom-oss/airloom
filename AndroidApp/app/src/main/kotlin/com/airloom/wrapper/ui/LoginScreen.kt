package com.airloom.wrapper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * Step 4 from the setup sketches: offline Access Code login screen with guest join option.
 */
@Composable
fun LoginScreen(
    errorMessage: String?,
    onSubmitAccessCode: (String) -> Unit,
    onJoinAsGuest: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var accessCode by remember { mutableStateOf("") }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AirloomColors.Background)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            OfflineReadyBadge()

            Spacer(modifier = Modifier.height(22.dp))

            AirloomLogoMark(
                size = 98.dp,
                animated = true,
                showContainer = true,
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Airloom",
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 34.sp),
                color = AirloomColors.TextPrimary,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Turn your phone or computer into a walkie-talkie (with messaging) over BLE",
                style = MaterialTheme.typography.bodyMedium,
                color = AirloomColors.TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(28.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = AirloomColors.Surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, AirloomColors.Border),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Enter your access code",
                        style = MaterialTheme.typography.titleMedium,
                        color = AirloomColors.TextPrimary,
                    )

                    OutlinedTextField(
                        value = accessCode,
                        onValueChange = { raw ->
                            accessCode = raw.uppercase(Locale.US).filter { it.isLetterOrDigit() }.take(6)
                            if (errorMessage != null) onClearError()
                        },
                        placeholder = {
                            Text(
                                text = "A1BCD4",
                                color = AirloomColors.TextSecondary.copy(alpha = 0.55f),
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 4.sp,
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 24.sp,
                            letterSpacing = 5.sp,
                            textAlign = TextAlign.Center,
                            color = AirloomColors.SignalOrange,
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { onSubmitAccessCode(accessCode) },
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AirloomColors.SignalOrange,
                            unfocusedBorderColor = AirloomColors.Border,
                            focusedContainerColor = AirloomColors.Background,
                            unfocusedContainerColor = AirloomColors.Background,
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

                    Button(
                        onClick = { onSubmitAccessCode(accessCode) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AirloomColors.SignalOrange,
                            contentColor = Color(0xFF1A0B05),
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                    ) {
                        Text(
                            text = "Next",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedButton(
                onClick = onJoinAsGuest,
                border = BorderStroke(1.dp, AirloomColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = AirloomColors.MeshCyan,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    text = "Or join a session",
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Guests can join a session without having an account.\nGet a code at airloom.github.io/auth/sign-up",
                style = MaterialTheme.typography.bodyMedium,
                color = AirloomColors.TextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}
