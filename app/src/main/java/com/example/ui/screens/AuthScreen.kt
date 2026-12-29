package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.example.data.dsu.DsuTimerManager
import com.example.data.dsu.LocalDsuRuntime
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.validation.Validators
import com.example.ui.components.ChamferedFrameSurface
import com.example.ui.components.HyperAuthButton
import com.example.ui.components.HyperPrimaryButton
import com.example.ui.components.HyperTextField
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperTopBar
import com.example.ui.theme.HyperTheme
import com.example.ui.viewmodel.AuthStage
import com.example.ui.viewmodel.HyperUiState

/**
 * Authentication screen matching the web blueprint reference:
 * subtle monochrome hero backdrop + centered beveled `ChamferedFrameSurface` card with app mark.
 */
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
        transitionSpec = {
            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
            (slideInHorizontally(tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo)) { (it * 0.2f).toInt() * dir } +
                fadeIn(tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo))) togetherWith
                (slideOutHorizontally(tween(HyperMotion.PAGE_EXIT_MS)) { -(it * 0.12f).toInt() * dir } +
                    fadeOut(tween(160)))
        },
        label = "auth_stage"
    ) { stage ->
        when (stage) {
            AuthStage.WELCOME -> AuthWelcomeContent(
                isLoading = state.isAuthLoading,
                errorMessage = state.authWelcomeError,
                bannerMessage = state.statusBannerMessage,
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
private fun AuthHeroBackdrop(content: @Composable () -> Unit) {
    val bg = MaterialTheme.colorScheme.background
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_hero_banner),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (HyperTheme.colors.isDark) 0.16f else 0.08f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            bg.copy(alpha = 0.55f),
                            bg.copy(alpha = 0.85f),
                            bg
                        )
                    )
                )
        )
        content()
    }
}

@Composable
private fun AuthWelcomeContent(
    isLoading: Boolean,
    errorMessage: String?,
    bannerMessage: String?,
    onEmailClick: () -> Unit,
    onGoogleClick: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit
) {
    AuthHeroBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
            ) {
                ChamferedFrameSurface(cutSize = 18.dp, borderColor = HyperTheme.colors.subtleDivider) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.hyper_icon_fg),
                            contentDescription = "Hyper eSports logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, HyperTheme.colors.subtleDivider, RoundedCornerShape(16.dp))
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Text(
                            text = "Hyper eSports",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Compete. Conquer. Claim Your Rank.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                        val dsu = LocalDsuRuntime.current
                        val emailEl = dsu.element("auth.email_option")
                        val googleEl = dsu.element("auth.google_option")

                        if (emailEl.isVisible) {
                            HyperAuthButton(
                                text = emailEl.text("label", "Continue with Email"),
                                icon = Icons.Outlined.MailOutline,
                                onClick = { if (!isLoading && emailEl.isEnabled) onEmailClick() },
                                testTag = "auth_email_button"
                            )
                        }
                        if (emailEl.isVisible && googleEl.isVisible) {
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        if (googleEl.isVisible) {
                            HyperAuthButton(
                                text = if (isLoading) "Connecting to Google..." else googleEl.text("label", "Continue with Google"),
                                iconContainerColor = Color.White,
                                iconBorderColor = if (HyperTheme.colors.isDark) null else HyperTheme.colors.subtleDivider,
                                onClick = { if (!isLoading && googleEl.isEnabled) onGoogleClick() },
                                testTag = "auth_google_button",
                                leadingIcon = {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_google_logo),
                                        contentDescription = "Google",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            )
                        }

                        val welcomeNotice = errorMessage?.takeIf { it.isNotBlank() }
                            ?: bannerMessage?.takeIf { it.isNotBlank() }
                        if (welcomeNotice != null) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = HyperTheme.colors.deepSurface,
                                border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = welcomeNotice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HyperTheme.colors.supportingText
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                Text(
                    text = "By continuing, you agree to our",
                    style = MaterialTheme.typography.labelSmall,
                    color = HyperTheme.colors.mutedText
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(
                        onClick = onOpenTerms,
                        modifier = Modifier.testTag("auth_terms_link")
                    ) {
                        Text(
                            text = "Terms & Conditions",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = "•",
                        color = HyperTheme.colors.mutedText,
                        style = MaterialTheme.typography.labelSmall
                    )
                    TextButton(
                        onClick = onOpenPrivacy,
                        modifier = Modifier.testTag("auth_privacy_link")
                    ) {
                        Text(
                            text = "Privacy Policy",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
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
    AuthHeroBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            HyperTopBar(title = "Sign In", showBack = true, onBackClick = onBack)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                ChamferedFrameSurface(
                    cutSize = 16.dp,
                    modifier = Modifier.widthIn(max = 440.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp)
                    ) {
                        Text(
                            text = "SIGN IN WITH EMAIL",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Black
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "We will send an 8-digit verification code to continue.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        HyperTextField(
                            value = email,
                            onValueChange = onEmailChange,
                            label = "Email Address",
                            placeholder = "player@example.com",
                            leadingIcon = Icons.Outlined.MailOutline,
                            error = error,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            testTag = "auth_email_input"
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        HyperPrimaryButton(
                            text = "Send Code",
                            onClick = onContinue,
                            isLoading = isLoading,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "auth_send_otp_button"
                        )
                    }
                }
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
    AuthHeroBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            HyperTopBar(title = "Verify Email", showBack = true, onBackClick = onBack)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                ChamferedFrameSurface(
                    cutSize = 16.dp,
                    modifier = Modifier.widthIn(max = 440.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp)
                    ) {
                        Text(
                            text = "VERIFY 8-DIGIT CODE",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Black
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Sent to ${email.ifBlank { "your email" }}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyperTheme.colors.mutedText
                        )

                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = HyperTheme.colors.deepSurface,
                            border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = bannerMessage ?: "Enter the 8-digit code sent to your email. It expires in 10 minutes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HyperTheme.colors.supportingText
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        HyperTextField(
                            value = otp,
                            onValueChange = onOtpChange,
                            label = "8-Digit OTP",
                            placeholder = "12345678",
                            error = error,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            testTag = "auth_otp_input"
                        )

                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Attempts left: $attemptsRemaining",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = HyperTheme.colors.mutedText
                            )
                            val dsu = LocalDsuRuntime.current
                            val otpTimerCfg = dsu.timer(DsuTimerManager.TIMER_OTP_RESEND_COOLDOWN)
                            val otpTimerEl = dsu.element("auth.otp_resend_timer")
                            if (otpTimerEl.isVisible && otpTimerCfg.isVisible) {
                                TextButton(
                                    onClick = onResend,
                                    enabled = resendSeconds == 0 && !isLoading,
                                    modifier = Modifier.testTag("auth_resend_otp_button")
                                ) {
                                    val resendLabel = if (resendSeconds > 0) {
                                        "Resend in ${DsuTimerManager.formatRemaining(resendSeconds.toLong(), otpTimerCfg.displayFormat)}"
                                    } else {
                                        otpTimerEl.text("label", "Resend OTP")
                                    }
                                    Text(
                                        text = resendLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 0.5.sp
                                        ),
                                        color = if (resendSeconds > 0) HyperTheme.colors.mutedText
                                        else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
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
    }
}
