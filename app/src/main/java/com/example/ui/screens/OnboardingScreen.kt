package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.validation.Validators
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.DobVisualTransformation
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.components.MicroTagBadge
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.HyperUiState

/**
 * Onboarding screen matching the web blueprint reference:
 * centered beveled `ChamferedFrameSurface` card with 2-segment progress bar and italic headline.
 */
@Composable
fun OnboardingScreen(
    state: HyperUiState,
    onPersonalCompleted: (legalName: String, username: String, dob: String) -> Unit,
    onGameCompleted: (ign: String, uid: String) -> Unit,
    onBackToPersonal: () -> Unit,
    onCancelToAuth: () -> Unit
) {
    val isStepTwo = state.registrationStep == 2

    BackHandler {
        if (isStepTwo) onBackToPersonal() else onCancelToAuth()
    }

    var legalName by remember(state.prefillGoogleName, state.profile.legalName) {
        mutableStateOf(state.prefillGoogleName ?: state.profile.legalName)
    }
    var username by remember(state.profile.username) { mutableStateOf(state.profile.username) }
    var dobDigits by remember(state.profile.dateOfBirth) {
        mutableStateOf(state.profile.dateOfBirth.filter { it.isDigit() }.take(8))
    }
    val dobVisualTransformation = remember { DobVisualTransformation() }

    var nameErr by remember { mutableStateOf<String?>(null) }
    var usernameErr by remember { mutableStateOf<String?>(null) }
    var dobErr by remember { mutableStateOf<String?>(null) }

    var ign by remember(state.profile.ign) { mutableStateOf(state.profile.ign) }
    var uid by remember(state.profile.gameUid) { mutableStateOf(state.profile.gameUid) }
    var ignErr by remember { mutableStateOf<String?>(null) }
    var uidErr by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(
            title = "Getting Started",
            showBack = true,
            onBackClick = { if (isStepTwo) onBackToPersonal() else onCancelToAuth() }
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            ChamferedFrameSurface(
                cutSize = 16.dp,
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    // 2-segment progress bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        val stepTwoColor by animateColorAsState(
                            targetValue = if (isStepTwo) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider,
                            animationSpec = tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo),
                            label = "onboard_step2_bar"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(stepTwoColor)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (isStepTwo) "STEP 2 OF 2  •  GAME DETAILS" else "STEP 1 OF 2  •  PERSONAL DETAILS",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            fontSize = 10.sp
                        ),
                        color = HyperTheme.colors.mutedText
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    AnimatedContent(
                        targetState = isStepTwo,
                        transitionSpec = {
                            val dir = if (targetState) 1 else -1
                            (slideInHorizontally(tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo)) { (it * 0.18f).toInt() * dir } +
                                fadeIn(tween(HyperMotion.CONTENT_SWAP_MS))) togetherWith
                                (slideOutHorizontally(tween(180)) { -(it * 0.10f).toInt() * dir } +
                                    fadeOut(tween(140)))
                        },
                        label = "onboarding_step_content"
                    ) { stepTwo ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                    if (!stepTwo) {
                        Text(
                            text = "COMPLETE PROFILE",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Black
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Enter your personal details to reserve tournament slots.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText
                        )

                        Spacer(modifier = Modifier.height(20.dp))
                        HyperTextField(
                            value = legalName,
                            onValueChange = {
                                legalName = it
                                nameErr = null
                            },
                            label = "Legal Name",
                            placeholder = "Full legal name",
                            leadingIcon = Icons.Filled.Person,
                            error = nameErr,
                            testTag = "onboard_legal_name"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        HyperTextField(
                            value = username,
                            onValueChange = {
                                username = it
                                usernameErr = null
                            },
                            label = "Username",
                            placeholder = "shadow_player",
                            leadingIcon = Icons.Filled.AlternateEmail,
                            error = usernameErr,
                            testTag = "onboard_username"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        HyperTextField(
                            value = dobDigits,
                            onValueChange = { raw ->
                                dobDigits = raw.filter { it.isDigit() }.take(8)
                                dobErr = null
                            },
                            label = "Date of Birth (DD/MM/YYYY)",
                            placeholder = "01/01/2001",
                            leadingIcon = Icons.Filled.CalendarToday,
                            error = dobErr,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            visualTransformation = dobVisualTransformation,
                            testTag = "onboard_dob"
                        )

                        Spacer(modifier = Modifier.height(22.dp))
                        HyperPrimaryButton(
                            text = "Continue",
                            isLoading = state.isAuthLoading,
                            onClick = {
                                val formattedDob = Validators.formatDobDigits(dobDigits)
                                val nErr = Validators.validateLegalName(legalName)
                                val uErr = Validators.validateUsername(username, emptySet())
                                val dErr = Validators.validateDateOfBirth(formattedDob)
                                nameErr = nErr
                                usernameErr = uErr
                                dobErr = dErr
                                if (nErr == null && uErr == null && dErr == null) {
                                    onPersonalCompleted(legalName, username, formattedDob)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "onboard_step1_continue"
                        )
                        if (!state.onboardingError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = state.onboardingError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        Text(
                            text = "LINK FREE FIRE",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Black
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Free Fire is the supported launch title for Hyper eSports.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText
                        )

                        Spacer(modifier = Modifier.height(16.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = HyperTheme.colors.deepSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SportsEsports,
                                        contentDescription = "Garena Free Fire",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Garena Free Fire",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Launch Title • BR, CS & LW",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.mutedText
                                    )
                                }
                                MicroTagBadge(text = "ACTIVE", inverted = true)
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        HyperTextField(
                            value = ign,
                            onValueChange = {
                                ign = it
                                ignErr = null
                            },
                            label = "In-Game Name (IGN)",
                            placeholder = "HX_AARAV",
                            leadingIcon = Icons.Filled.SportsEsports,
                            error = ignErr,
                            testTag = "onboard_ign"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        HyperTextField(
                            value = uid,
                            onValueChange = { raw ->
                                uid = raw.filter { it.isDigit() }.take(12)
                                uidErr = null
                            },
                            label = "Game UID",
                            placeholder = "2489103472",
                            leadingIcon = Icons.Filled.Tag,
                            error = uidErr,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            testTag = "onboard_uid"
                        )

                        Spacer(modifier = Modifier.height(22.dp))
                        HyperPrimaryButton(
                            text = "Finish Registration",
                            isLoading = state.isAuthLoading,
                            onClick = {
                                val iErr = Validators.validateIgn(ign)
                                val uErr = Validators.validateGameUid(uid)
                                ignErr = iErr
                                uidErr = uErr
                                if (iErr == null && uErr == null) {
                                    onGameCompleted(ign, uid)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "onboard_finish_button"
                        )
                        if (!state.onboardingError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = state.onboardingError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    }
                    }
                }
            }
        }
    }
}
