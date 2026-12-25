package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.validation.Validators
import com.example.ui.components.HyperAuthButton
import com.example.ui.components.HyperLogoMark
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.AuthStage
import com.example.ui.viewmodel.HyperUiState

@Composable
fun AuthScreen(
    state: HyperUiState,
    onOpenEmail: () -> Unit,
    onBackToWelcome: () -> Unit,
    onBackToEmail: () -> Unit,
    onEmailChanged: (String) -> Unit,
    onSendOtp: (String?) -> Unit,
    onOtpChanged: (String) -> Unit,
    onVerifyOtp: () -> Unit,
    onResendOtp: () -> Unit,
    onGoogleSignInClick: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit
) {
    when (state.authStage) {
        AuthStage.EMAIL_ENTRY -> BackHandler { onBackToWelcome() }
        AuthStage.OTP_ENTRY -> BackHandler { onBackToEmail() }
        AuthStage.WELCOME -> {}
    }

    AnimatedContent(
        targetState = state.authStage,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "auth_stage"
    ) { stage ->
        when (stage) {
            AuthStage.WELCOME -> AuthWelcomeContent(
                isLoading = state.isAuthLoading,
                errorMessage = state.authWelcomeError,
                onEmailClick = onOpenEmail,
                onGoogleClick = onGoogleSignInClick,
                onOpenTerms = onOpenTerms,
                onOpenPrivacy = onOpenPrivacy
            )
            AuthStage.EMAIL_ENTRY -> AuthEmailContent(
                email = state.authEmailInput,
                error = state.authEmailError,
                isLoading = state.isAuthLoading,
                onBack = onBackToWelcome,
                onEmailChange = onEmailChanged,
                onContinue = { onSendOtp(Validators.validateEmail(state.authEmailInput)) }
            )
            AuthStage.OTP_ENTRY -> AuthOtpContent(
                email = state.authEmailInput,
                otp = state.otpInput,
                error = state.otpError,
                attemptsRemaining = state.otpAttemptsRemaining,
                resendSeconds = state.otpResendSeconds,
                isLoading = state.isAuthLoading,
                bannerMessage = state.statusBannerMessage,
                onBack = onBackToEmail,
                onOtpChange = onOtpChanged,
                onVerify = onVerifyOtp,
                onResend = onResendOtp
            )
        }
    }
}

@Composable
private fun AuthWelcomeContent(
    isLoading: Boolean,
    errorMessage: String?,
    onEmailClick: () -> Unit,
    onGoogleClick: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HyperLogoMark(size = 84.dp)
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "HYPER ESPORTS",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Compete. Conquer. Claim Your Rank.",
                style = MaterialTheme.typography.bodyLarge,
                color = HyperTheme.colors.mutedText,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(44.dp))

            HyperAuthButton(
                text = "Continue with Email",
                icon = Icons.Filled.Email,
                onClick = { if (!isLoading) onEmailClick() },
                testTag = "auth_email_button"
            )
            Spacer(modifier = Modifier.height(12.dp))
            HyperAuthButton(
                text = if (isLoading) "Connecting to Google..." else "Continue with Google",
                icon = Icons.Filled.AccountCircle,
                onClick = { if (!isLoading) onGoogleClick() },
                testTag = "auth_google_button"
            )

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = CrimsonRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(bottom = 16.dp)
        ) {
            Text(
                text = "By continuing, you agree to our",
                style = MaterialTheme.typography.bodySmall,
                color = HyperTheme.colors.mutedText
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(
                    onClick = onOpenTerms,
                    shape = CircleShape,
                    modifier = Modifier.testTag("auth_terms_link")
                ) {
                    Text(
                        text = "Terms & Conditions",
                        style = MaterialTheme.typography.labelMedium,
                        color = CrimsonRed
                    )
                }
                Text(
                    text = "•",
                    color = HyperTheme.colors.mutedText,
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(
                    onClick = onOpenPrivacy,
                    shape = CircleShape,
                    modifier = Modifier.testTag("auth_privacy_link")
                ) {
                    Text(
                        text = "Privacy Policy",
                        style = MaterialTheme.typography.labelMedium,
                        color = CrimsonRed
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthEmailContent(
    email: String,
    error: String?,
    isLoading: Boolean,
    onBack: () -> Unit,
    onEmailChange: (String) -> Unit,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(title = "Sign In", showBack = true, onBackClick = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
                Text(
                    text = "Enter your email",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "We will send an 8-digit verification code to continue.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyperTheme.colors.mutedText
                )
                Spacer(modifier = Modifier.height(24.dp))
                HyperTextField(
                    value = email,
                    onValueChange = onEmailChange,
                    label = "Email Address",
                    placeholder = "player@example.com",
                    leadingIcon = Icons.Filled.Email,
                    error = error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    testTag = "auth_email_input"
                )
                Spacer(modifier = Modifier.height(20.dp))
                HyperPrimaryButton(
                    text = "Continue",
                    onClick = onContinue,
                    isLoading = isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "auth_send_otp_button"
                )
            }
        }
    }
}

@Composable
private fun AuthOtpContent(
    email: String,
    otp: String,
    error: String?,
    attemptsRemaining: Int,
    resendSeconds: Int,
    isLoading: Boolean,
    bannerMessage: String?,
    onBack: () -> Unit,
    onOtpChange: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HyperTopBar(title = "Verify Email", showBack = true, onBackClick = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
                Text(
                    text = "Enter 8-digit code",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Sent to ${email.ifBlank { "your email" }}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyperTheme.colors.mutedText
                )

                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = HyperTheme.colors.coralTint,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = bannerMessage ?: "Enter the 8-digit code sent to your email. It expires in 10 minutes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
                HyperTextField(
                    value = otp,
                    onValueChange = onOtpChange,
                    label = "8-Digit OTP",
                    placeholder = "12345678",
                    error = error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    testTag = "auth_otp_input"
                )

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Attempts left: $attemptsRemaining",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyperTheme.colors.mutedText
                    )
                    TextButton(
                        onClick = onResend,
                        enabled = resendSeconds == 0 && !isLoading,
                        shape = CircleShape,
                        modifier = Modifier.testTag("auth_resend_otp_button")
                    ) {
                        Text(
                            text = if (resendSeconds > 0) "Resend in ${resendSeconds}s" else "Resend OTP",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (resendSeconds > 0) HyperTheme.colors.mutedText else CrimsonRed
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HyperPrimaryButton(
                    text = "Verify & Continue",
                    onClick = onVerify,
                    isLoading = isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "auth_verify_otp_button"
                )
            }
        }
    }
}
