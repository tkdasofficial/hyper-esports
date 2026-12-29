package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.dsu.LocalDsuRuntime
import com.example.ui.theme.HyperTheme
import com.example.util.LocalPerformanceProfile

enum class BottomNavTab(
    val route: String,
    val contentDescription: String,
    val icon: ImageVector,
    val testTag: String
) {
    HOME("home", "Home", Icons.Filled.Home, "nav_home"),
    MATCHES("matches", "Matches", Icons.Filled.SportsEsports, "nav_matches"),
    WALLET("wallet", "Wallet", Icons.Filled.AccountBalanceWallet, "nav_wallet"),
    LEADERBOARD("leaderboard", "Leaderboard", Icons.Filled.EmojiEvents, "nav_leaderboard")
}

/**
 * Accessible circular icon button: 48.dp touch target housing a smooth 38.dp circle.
 */
@Composable
fun HyperCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = HyperTheme.colors.cardSurface,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    iconSize: Dp = 18.dp,
    circleSize: Dp = 36.dp,
    borderColor: Color = HyperTheme.colors.subtleDivider,
    showBadgeDot: Boolean = false,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val animate = LocalPerformanceProfile.current.enableComplexAnimations
    val animContainerColor = if (animate) {
        animateColorAsState(
            targetValue = containerColor,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS),
            label = "circle_btn_bg"
        ).value
    } else containerColor
    val animTint = if (animate) {
        animateColorAsState(
            targetValue = iconTint,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS),
            label = "circle_btn_tint"
        ).value
    } else iconTint
    Box(
        modifier = modifier
            .size(48.dp)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.88f)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                role = Role.Button,
                onClick = onClick
            )
            .let { if (testTag != null) it.testTag(testTag) else it },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(circleSize),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(circleSize)
                    .clip(CircleShape)
                    .background(animContainerColor)
                    .border(1.dp, borderColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = animTint,
                    modifier = Modifier.size(iconSize)
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showBadgeDot,
                enter = scaleIn(animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(150)),
                exit = scaleOut(animationSpec = tween(140)) + fadeOut(tween(120)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-1).dp, y = 1.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                )
            }
        }
    }
}

/**
 * Standardized header for all four primary bottom-navigation pages:
 * - LEFT: Circular Profile button
 * - CENTER: Perfectly centered title independent of side buttons
 * - RIGHT: Circular Notification button (+ circular Search immediately left ONLY on Home)
 */
@Composable
fun HyperPrimaryTopBar(
    title: String,
    unreadNotificationsCount: Int,
    onProfileClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    showSearch: Boolean = false,
    onSearchClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dsu = LocalDsuRuntime.current
    val profileEl = dsu.element("global.top_bar.profile_button")
    val searchEl = dsu.element("global.top_bar.search_button")
    val notifEl = dsu.element("global.top_bar.notifications_button")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 6.dp)
        ) {
            if (profileEl.isVisible) {
                HyperCircleIconButton(
                    icon = Icons.Filled.Person,
                    contentDescription = profileEl.text("content_description", "Profile"),
                    onClick = { if (profileEl.isEnabled) onProfileClick() },
                    containerColor = HyperTheme.colors.cardSurface,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.CenterStart),
                    testTag = "primary_header_profile_button"
                )
            }

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    letterSpacing = (-0.2).sp
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = if (showSearch && searchEl.isVisible) 104.dp else 64.dp)
            )

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showSearch && onSearchClick != null && searchEl.isVisible) {
                    HyperCircleIconButton(
                        icon = Icons.Filled.Search,
                        contentDescription = searchEl.text("content_description", "Search tournaments"),
                        onClick = { if (searchEl.isEnabled) onSearchClick() },
                        containerColor = HyperTheme.colors.cardSurface,
                        iconTint = MaterialTheme.colorScheme.onSurface,
                        testTag = "home_search_button"
                    )
                }
                if (notifEl.isVisible) {
                    HyperCircleIconButton(
                        icon = Icons.Filled.Notifications,
                        contentDescription = notifEl.text("content_description", "Notifications"),
                        onClick = { if (notifEl.isEnabled) onNotificationsClick() },
                        containerColor = HyperTheme.colors.cardSurface,
                        iconTint = MaterialTheme.colorScheme.onSurface,
                        showBadgeDot = unreadNotificationsCount > 0,
                        testTag = "primary_header_notifications_button"
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
    }
}

/**
 * Standardized header for secondary pages matching the web blueprint BackTopBar:
 * Circular bordered Back button on left, left-aligned bold title next to it, optional right action.
 */
@Composable
fun HyperTopBar(
    title: String,
    modifier: Modifier = Modifier,
    showBack: Boolean = false,
    onBackClick: (() -> Unit)? = null,
    rightContent: (@Composable RowScope.() -> Unit)? = null,
    showDivider: Boolean = true
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = 6.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBack && onBackClick != null) {
                HyperCircleIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBackClick,
                    containerColor = HyperTheme.colors.cardSurface,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    testTag = "topbar_back_button"
                )
            } else {
                Spacer(modifier = Modifier.width(10.dp))
            }

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    letterSpacing = (-0.2).sp
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rightContent?.invoke(this)
            }
        }
        if (showDivider) {
            HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
        }
    }
}

/**
 * Fixed 4-item icon-only bottom navigation bar matching the web blueprint.
 * Active: 40.dp primary circle with onPrimary icon inside a 48.dp touch target.
 * Inactive: muted icon with no heavy backing circle.
 */
@Composable
fun HyperBottomBar(
    currentRoute: String,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val profile = LocalPerformanceProfile.current
    val animate = profile.enableComplexAnimations
    val dsu = LocalDsuRuntime.current
    val orderedTabs = remember(dsu.state) {
        val tabByRoute = BottomNavTab.entries.associateBy { it.route }
        val configured = dsu.bottomNavItems().mapNotNull { nav ->
            val tab = tabByRoute[nav.route] ?: return@mapNotNull null
            tab to nav
        }
        configured.ifEmpty { BottomNavTab.entries.map { it to null } }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(HyperTheme.colors.navContainer),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider(thickness = 1.dp, color = HyperTheme.colors.subtleDivider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .height(60.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            orderedTabs.forEach { (tab, navCfg) ->
                val selected = currentRoute == tab.route
                val tabEnabled = navCfg?.availability != com.example.data.dsu.DsuAvailabilityState.DISABLED
                val tabContentDesc = navCfg?.label?.takeIf { it.isNotBlank() } ?: tab.contentDescription
                val interactionSource = remember { MutableInteractionSource() }
                val targetBg = if (selected) HyperTheme.colors.navActiveItem else Color.Transparent
                val targetTint = if (selected) HyperTheme.colors.navActiveIcon else HyperTheme.colors.navInactiveIcon
                val activeBg = if (animate) {
                    animateColorAsState(
                        targetValue = targetBg,
                        animationSpec = tween(durationMillis = HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo),
                        label = "nav_bg_${tab.name}"
                    ).value
                } else targetBg
                val iconTint = if (animate) {
                    animateColorAsState(
                        targetValue = targetTint,
                        animationSpec = tween(durationMillis = HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo),
                        label = "nav_tint_${tab.name}"
                    ).value
                } else targetTint
                val pillScale = if (animate) {
                    animateFloatAsState(
                        targetValue = if (selected) 1f else 0.82f,
                        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
                        label = "nav_pill_scale_${tab.name}"
                    ).value
                } else 1f
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.86f)
                            .clip(CircleShape)
                            .clickable(
                                enabled = tabEnabled,
                                interactionSource = interactionSource,
                                indication = androidx.compose.material3.ripple(bounded = true),
                                role = Role.Tab,
                                onClick = { onTabSelected(tab) }
                            )
                            .testTag(tab.testTag),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .let { base ->
                                    if (animate) {
                                        base.graphicsLayer {
                                            scaleX = pillScale
                                            scaleY = pillScale
                                        }
                                    } else base
                                }
                                .let {
                                    if (selected && HyperTheme.colors.isDark && profile.enableGlowsAndShadows) {
                                        it.shadow(
                                            elevation = 10.dp,
                                            shape = CircleShape,
                                            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                            spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        )
                                    } else it
                                }
                                .clip(CircleShape)
                                .background(activeBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tabContentDesc,
                                tint = iconTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

@Composable
fun HyperLogoMark(
    size: Dp = 76.dp,
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.hyper_icon_fg)
    } else null

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier.size(size)
    ) {
        AsyncImage(
            model = R.drawable.hyper_icon_fg,
            contentDescription = "Hyper eSports Logo",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size)
        )
    }
}

/**
 * Primary capsule-shaped action button.
 */
@Composable
fun HyperPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    height: Dp = 44.dp,
    leadingIcon: ImageVector? = null,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled && !isLoading,
        interactionSource = interactionSource,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = HyperTheme.colors.elevatedSurface,
            disabledContentColor = HyperTheme.colors.mutedText
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
        modifier = modifier
            .height(height)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.96f, enabled = enabled && !isLoading)
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        AnimatedContent(
            targetState = isLoading,
            transitionSpec = {
                (fadeIn(tween(150)) + scaleIn(initialScale = 0.9f, animationSpec = tween(150))) togetherWith
                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.9f, animationSpec = tween(120)))
            },
            label = "primary_button_content"
        ) { loading ->
            if (loading) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (leadingIcon != null) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = text.uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Secondary rounded action button (elevated fill + subtle border outline).
 */
@Composable
fun HyperSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    leadingIcon: ImageVector? = null,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        border = BorderStroke(
            1.dp,
            if (enabled) HyperTheme.colors.subtleDivider else HyperTheme.colors.subtleDivider.copy(alpha = 0.5f)
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = HyperTheme.colors.elevatedSurface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = HyperTheme.colors.cardSurface,
            disabledContentColor = HyperTheme.colors.mutedText.copy(alpha = 0.6f)
        ),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        modifier = modifier
            .height(height)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.96f, enabled = enabled)
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Capsule-shaped outlined button: transparent bg, primary border, primary text & icons.
 */
@Composable
fun HyperOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    leadingIcon: ImageVector? = null,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContentColor = HyperTheme.colors.mutedText.copy(alpha = 0.6f)
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
        modifier = modifier
            .height(height)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.96f, enabled = enabled)
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Equal-weight capsule authentication button: circular icon left, centered text, chevron right.
 */
@Composable
fun HyperAuthButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null
) {
    HyperAuthButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        testTag = testTag,
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
    )
}

@Composable
fun HyperAuthButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconContainerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    iconBorderColor: Color? = null,
    testTag: String? = null,
    leadingIcon: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.97f)
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = iconContainerColor,
                border = iconBorderColor?.let { androidx.compose.foundation.BorderStroke(1.dp, it) },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    leadingIcon()
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 44.dp)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = HyperTheme.colors.mutedText,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(20.dp)
            )
        }
    }
}

/**
 * Compact blueprint filter chip (30.dp visual pill inside a 48.dp accessible touch target).
 */
@Composable
fun HyperCapsuleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val animate = LocalPerformanceProfile.current.enableComplexAnimations
    val targetBg = if (selected) MaterialTheme.colorScheme.primary else HyperTheme.colors.cardSurface
    val targetBorder = if (selected) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider
    val targetContent = if (selected) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.mutedText
    val bgColor = if (animate) {
        animateColorAsState(
            targetValue = targetBg,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS, easing = HyperMotion.EaseOutExpo),
            label = "chip_bg"
        ).value
    } else targetBg
    val borderColor = if (animate) {
        animateColorAsState(
            targetValue = targetBorder,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS, easing = HyperMotion.EaseOutExpo),
            label = "chip_border"
        ).value
    } else targetBorder
    val contentColor = if (animate) {
        animateColorAsState(
            targetValue = targetContent,
            animationSpec = tween(HyperMotion.CHIP_COLOR_MS, easing = HyperMotion.EaseOutExpo),
            label = "chip_content"
        ).value
    } else targetContent
    Box(
        modifier = modifier
            .height(48.dp)
            .hyperPressScale(interactionSource = interactionSource, pressedScale = 0.93f)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                role = Role.Button,
                onClick = onClick
            )
            .let { if (testTag != null) it.testTag(testTag) else it },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(30.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(
                    width = 1.dp,
                    color = borderColor,
                    shape = CircleShape
                )
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                    fontSize = 11.sp,
                    letterSpacing = 0.2.sp
                ),
                color = contentColor,
                maxLines = 1
            )
            if (trailingIcon != null) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
fun HyperTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    error: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    leadingIcon: ImageVector? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    readOnly: Boolean = false,
    testTag: String? = null
) {
    val fieldShape = RoundedCornerShape(16.dp)
    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label, style = MaterialTheme.typography.bodyMedium) },
            placeholder = if (placeholder.isNotEmpty()) {
                { Text(placeholder, style = MaterialTheme.typography.bodyMedium) }
            } else null,
            isError = error != null,
            singleLine = singleLine,
            minLines = minLines,
            readOnly = readOnly,
            leadingIcon = if (leadingIcon != null) {
                {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else null,
            trailingIcon = trailingContent,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            shape = fieldShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = HyperTheme.colors.subtleDivider,
                focusedLabelColor = MaterialTheme.colorScheme.onSurface,
                unfocusedLabelColor = HyperTheme.colors.mutedText,
                cursorColor = MaterialTheme.colorScheme.primary,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedContainerColor = HyperTheme.colors.deepSurface,
                unfocusedContainerColor = HyperTheme.colors.deepSurface,
                focusedPlaceholderColor = HyperTheme.colors.mutedText,
                unfocusedPlaceholderColor = HyperTheme.colors.mutedText,
                errorBorderColor = MaterialTheme.colorScheme.primary,
                errorLabelColor = HyperTheme.colors.supportingText,
                errorContainerColor = HyperTheme.colors.deepSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .let { if (testTag != null) it.testTag(testTag) else it }
        )
        AnimatedVisibility(
            visible = error != null,
            enter = expandVertically(tween(180, easing = HyperMotion.EaseOutExpo)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(120))
        ) {
            Text(
                text = error.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 10.dp, top = 4.dp)
            )
        }
    }
}

/**
 * Capsule badge tag.
 */
@Composable
fun HyperBadge(
    text: String,
    backgroundColor: Color = HyperTheme.colors.badgeNeutralBg,
    contentColor: Color = HyperTheme.colors.badgeNeutralText,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(backgroundColor)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
fun HyperEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(21.dp),
        color = HyperTheme.colors.cardSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(HyperTheme.colors.deepSurface)
                    .border(1.dp, HyperTheme.colors.subtleDivider, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = HyperTheme.colors.supportingText,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = HyperTheme.colors.mutedText,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onActionClick != null) {
                Spacer(modifier = Modifier.height(16.dp))
                HyperPrimaryButton(text = actionLabel, height = 40.dp, onClick = onActionClick)
            }
        }
    }
}

@Composable
fun HyperConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "Cancel"
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = HyperTheme.colors.mutedText,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm, shape = CircleShape) {
                Text(
                    confirmText,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = CircleShape) {
                Text(
                    dismissText,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    )
}

@Composable
fun SectionHeader(
    title: String,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
        if (actionText != null && onActionClick != null) {
            TextButton(
                onClick = onActionClick,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
            ) {
                Text(
                    text = actionText,
                    style = MaterialTheme.typography.labelMedium,
                    color = HyperTheme.colors.supportingText
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = HyperTheme.colors.supportingText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Automatically inserts "/" separators for DD/MM/YYYY date input as the user types digits.
 */
class DobVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text.take(8)
        val formatted = buildString {
            for (i in digits.indices) {
                append(digits[i])
                if ((i == 1 || i == 3) && i != digits.lastIndex) {
                    append('/')
                }
            }
        }
        val origLen = digits.length
        val formattedLen = formatted.length

        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val clamped = offset.coerceIn(0, origLen)
                val mapped = when {
                    clamped <= 2 -> clamped
                    clamped <= 4 -> clamped + 1
                    else -> clamped + 2
                }
                return mapped.coerceIn(0, formattedLen)
            }

            override fun transformedToOriginal(offset: Int): Int {
                val clamped = offset.coerceIn(0, formattedLen)
                val mapped = when {
                    clamped <= 2 -> clamped
                    clamped <= 5 -> clamped - 1
                    else -> clamped - 2
                }
                return mapped.coerceIn(0, origLen)
            }
        }
        return TransformedText(AnnotatedString(formatted), offsetMapping)
    }
}
