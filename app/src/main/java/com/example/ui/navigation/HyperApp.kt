package com.example.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.ui.components.HyperConfirmDialog
import com.example.ui.components.HyperMotion
import com.example.ui.components.HyperSplashOverlay
import com.example.ui.components.HyperTouchRippleOverlay
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.model.LeaderboardCategory
import com.example.navigation.AppDeepLink
import com.example.ui.components.BottomNavTab
import com.example.ui.components.HyperBottomBar
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CreateTeamScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LeaderboardScreen
import com.example.ui.screens.MatchesScreen
import com.example.ui.screens.MyTeamDashboardScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PlayerDetailsScreen
import com.example.ui.screens.PrivacyPolicyScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.SearchScreen
import com.example.data.dsu.DsuEvalContext
import com.example.data.dsu.DsuRuntimeHandle
import com.example.data.dsu.DsuValidator
import com.example.data.dsu.LocalDsuRuntime
import com.example.ui.dsu.DynamicPageScreen
import com.example.data.payment.EvidenceProcessingState
import com.example.data.payment.PaymentEvidenceRoute
import com.example.ui.components.PaymentProcessingOverlay
import com.example.ui.screens.AiSupportChatScreen
import com.example.ui.screens.PaymentEvidenceReceiverSheet
import com.example.ui.screens.PaymentOrderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TeamDetailsScreen
import com.example.ui.screens.TeamSettingsScreen
import com.example.ui.screens.TeamsScreen
import com.example.ui.screens.TermsScreen
import com.example.ui.screens.TournamentDetailsScreen
import com.example.ui.screens.TransactionDetailsScreen
import com.example.ui.screens.WalletScreen
import com.example.ui.viewmodel.HyperViewModel
import com.example.util.LocalPerformanceProfile

object HyperRoutes {
    const val AUTH = "auth"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val MATCHES = "matches"
    const val WALLET = "wallet"
    const val LEADERBOARD = "leaderboard"
    const val TOURNAMENT_DETAILS = "tournament_details/{tournamentId}"
    const val PROFILE = "profile"
    const val PLAYER_DETAILS = "player_details"
    const val NOTIFICATIONS = "notifications"
    const val SETTINGS = "settings"
    const val SUPPORT = "support"
    const val AI_SUPPORT_CHAT = "ai_support_chat"
    const val TERMS = "terms"
    const val PRIVACY = "privacy"
    const val TEAMS = "teams"
    const val CREATE_TEAM = "create_team"
    const val TEAM_DETAILS = "team_details/{teamId}"
    const val MY_TEAM = "my_team"
    const val TEAM_SETTINGS = "team_settings"
    const val PAYMENT_ORDER = "payment_order"
    const val TRANSACTION_DETAILS = "transaction_details/{orderId}"
    const val DYNAMIC_PAGE = "dsu_page/{pageId}"

    fun tournamentDetails(id: String) = "tournament_details/$id"
    fun teamDetails(id: String) = "team_details/$id"
    fun transactionDetails(id: String) = "transaction_details/$id"
    fun dynamicPage(pageId: String) = "dsu_page/$pageId"
}

@Composable
fun HyperApp(viewModel: HyperViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val perf = LocalPerformanceProfile.current
    var splashMinTimeDone by remember { mutableStateOf(false) }

    LaunchedEffect(perf.splashMinDurationMs) {
        delay(perf.splashMinDurationMs)
        splashMinTimeDone = true
    }

    HyperTouchRippleOverlay(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (state.isInitialized) {
            val dsuContext = remember(
                state.isAuthenticated,
                state.currentTeamId,
                state.isCurrentTeamLeader,
                state.walletRestriction.isRestricted
            ) {
                DsuEvalContext(
                    isAuthenticated = state.isAuthenticated,
                    accountStatus = if (state.walletRestriction.isRestricted) "restricted" else "active",
                    hasTeam = state.currentTeamId != null,
                    isTeamLeader = state.isCurrentTeamLeader
                )
            }
            val dsuHandle = remember(state.dsuRuntimeState, dsuContext) {
                DsuRuntimeHandle(state = state.dsuRuntimeState, context = dsuContext)
            }
            CompositionLocalProvider(LocalDsuRuntime provides dsuHandle) {
                HyperAppShell(viewModel = viewModel, state = state)
            }
        }

        AnimatedVisibility(
            visible = !splashMinTimeDone || !state.isInitialized,
            enter = fadeIn(animationSpec = tween(durationMillis = if (perf.enableComplexAnimations) 120 else 60)),
            exit = if (perf.enableComplexAnimations) {
                fadeOut(animationSpec = tween(durationMillis = 240, easing = HyperMotion.EaseOutExpo)) +
                    scaleOut(
                        targetScale = 1.04f,
                        animationSpec = tween(durationMillis = 240, easing = HyperMotion.EaseOutExpo)
                    )
            } else {
                fadeOut(animationSpec = tween(durationMillis = perf.navTransitionDurationMs))
            }
        ) {
            HyperSplashOverlay()
        }
    }
}

@Composable
private fun HyperAppShell(
    viewModel: HyperViewModel,
    state: com.example.ui.viewmodel.HyperUiState
) {
    val perf = LocalPerformanceProfile.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val startDestination = remember {
        when {
            !state.isAuthenticated -> HyperRoutes.AUTH
            state.registrationStep in 1..2 -> HyperRoutes.ONBOARDING
            else -> HyperRoutes.HOME
        }
    }

    val bottomTabsRoutes = remember {
        setOf(
            HyperRoutes.HOME,
            HyperRoutes.MATCHES,
            HyperRoutes.WALLET,
            HyperRoutes.LEADERBOARD
        )
    }
    val tabOrder = remember {
        mapOf(
            HyperRoutes.HOME to 0,
            HyperRoutes.MATCHES to 1,
            HyperRoutes.WALLET to 2,
            HyperRoutes.LEADERBOARD to 3
        )
    }

    // Preserve last visible tab route so bottom bar doesn't snap icon state during exit slide.
    var lastTabRoute by remember { mutableStateOf(HyperRoutes.HOME) }
    LaunchedEffect(currentRoute) {
        if (currentRoute in bottomTabsRoutes && currentRoute != null) {
            lastTabRoute = currentRoute
        }
    }

    // Hide bottom bar on Profile, secondary pages, and while Search replaces Home
    val showBottomBar = currentRoute in bottomTabsRoutes &&
        !(currentRoute == HyperRoutes.HOME && state.isSearchActive)

    // Auth route guard: unauthenticated users stay on AUTH (except legal docs).
    // All authenticated accounts — regardless of any backend administrative role — use the User Panel only.
    LaunchedEffect(
        state.isInitialized,
        state.isAuthenticated,
        currentRoute
    ) {
        if (!state.isInitialized || currentRoute == null) return@LaunchedEffect
        if (!state.isAuthenticated &&
            currentRoute != HyperRoutes.AUTH &&
            currentRoute != HyperRoutes.TERMS &&
            currentRoute != HyperRoutes.PRIVACY
        ) {
            navController.navigate(HyperRoutes.AUTH) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showNotificationRationale by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.markNotificationPermissionPrompted()
    }

    LaunchedEffect(state.isAuthenticated, state.registrationStep) {
        if (!state.isAuthenticated || state.registrationStep in 1..2) return@LaunchedEffect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        val alreadyGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!alreadyGranted && viewModel.shouldPromptNotificationPermission()) {
            showNotificationRationale = true
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onAppForegrounded()
                Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onAppBackgrounded()
        }
    }

    // Refresh relevant live data automatically whenever user navigates to a screen
    LaunchedEffect(currentRoute, state.isAuthenticated) {
        if (!state.isAuthenticated || currentRoute == null) return@LaunchedEffect
        when (currentRoute) {
            HyperRoutes.HOME, HyperRoutes.MATCHES, HyperRoutes.TOURNAMENT_DETAILS -> viewModel.refreshTournaments()
            HyperRoutes.WALLET -> viewModel.refreshWallet()
            HyperRoutes.LEADERBOARD -> viewModel.refreshLeaderboard()
            HyperRoutes.PROFILE -> viewModel.refreshProfileStats()
            HyperRoutes.NOTIFICATIONS -> viewModel.refreshNotifications()
            HyperRoutes.SUPPORT, HyperRoutes.AI_SUPPORT_CHAT -> viewModel.openAiSupportChat()
            HyperRoutes.TEAMS, HyperRoutes.MY_TEAM, HyperRoutes.TEAM_DETAILS -> viewModel.refreshTeams()
        }
    }

    // Consume validated deep links safely once initialized (and authenticated for protected routes)
    LaunchedEffect(
        state.pendingDeepLink,
        state.isInitialized,
        state.isAuthenticated,
        state.registrationStep,
        currentRoute
    ) {
        val link = state.pendingDeepLink ?: return@LaunchedEffect
        if (!state.isInitialized || currentRoute == null) return@LaunchedEffect

        if (link.requiresAuth && (!state.isAuthenticated || state.registrationStep in 1..2)) {
            return@LaunchedEffect
        }

        when (link) {
            is AppDeepLink.TournamentDetails -> {
                navController.navigate(HyperRoutes.tournamentDetails(link.tournamentId)) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.TeamInvite -> {
                viewModel.setOpenTeamInvitesFromLink(true)
                navController.navigate(HyperRoutes.TEAMS) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.TeamJoinRequest -> {
                navController.navigate(HyperRoutes.teamDetails(link.teamId)) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.TeamDetails -> {
                navController.navigate(HyperRoutes.teamDetails(link.teamId)) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.Profile -> {
                navController.navigate(HyperRoutes.PROFILE) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.Support -> {
                navController.navigate(HyperRoutes.AI_SUPPORT_CHAT) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.Notifications -> {
                navController.navigate(HyperRoutes.NOTIFICATIONS) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.Terms -> {
                navController.navigate(HyperRoutes.TERMS) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.Privacy -> {
                navController.navigate(HyperRoutes.PRIVACY) {
                    launchSingleTop = true
                }
            }
            is AppDeepLink.AuthCallback,
            is AppDeepLink.EmailVerificationCallback,
            is AppDeepLink.PasswordResetCallback,
            is AppDeepLink.Invalid -> Unit
        }
        viewModel.consumePendingDeepLink()
    }

    val dsu = LocalDsuRuntime.current
    val globalMaint = dsu.globalMaintenance
    val maintBannerEl = dsu.element("global.maintenance_banner")
    val showMaintBanner = globalMaint != null || (maintBannerEl.isVisible && !maintBannerEl.messageText.isNullOrBlank())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (showMaintBanner) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        text = globalMaint?.title ?: maintBannerEl.title ?: "Maintenance Notice",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    val msg = globalMaint?.message?.takeIf { it.isNotBlank() }
                        ?: maintBannerEl.messageText.orEmpty()
                    if (msg.isNotBlank()) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = {
                    if (!perf.enableComplexAnimations) {
                        fadeIn(tween(perf.navTransitionDurationMs))
                    } else {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        val fromTab = tabOrder[from]
                        val toTab = tabOrder[to]
                        when {
                            fromTab != null && toTab != null -> {
                                val dir = if (toTab >= fromTab) 1 else -1
                                slideInHorizontally(
                                    animationSpec = tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo)
                                ) { (it * 0.14f).toInt() * dir } +
                                    fadeIn(tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo))
                            }
                            from == HyperRoutes.AUTH || from == HyperRoutes.ONBOARDING ||
                                to == HyperRoutes.AUTH || to == HyperRoutes.ONBOARDING -> {
                                fadeIn(tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo)) +
                                    scaleIn(
                                        initialScale = 0.96f,
                                        animationSpec = tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo)
                                    )
                            }
                            else -> {
                                slideInHorizontally(
                                    animationSpec = tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo)
                                ) { (it * 0.24f).toInt() } +
                                    fadeIn(tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo))
                            }
                        }
                    }
                },
                exitTransition = {
                    if (!perf.enableComplexAnimations) {
                        fadeOut(tween(perf.navTransitionDurationMs))
                    } else {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        val fromTab = tabOrder[from]
                        val toTab = tabOrder[to]
                        when {
                            fromTab != null && toTab != null -> {
                                val dir = if (toTab >= fromTab) -1 else 1
                                slideOutHorizontally(
                                    animationSpec = tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo)
                                ) { (it * 0.10f).toInt() * dir } +
                                    fadeOut(tween(HyperMotion.TAB_DURATION_MS - 40))
                            }
                            from == HyperRoutes.AUTH || from == HyperRoutes.ONBOARDING ||
                                to == HyperRoutes.AUTH || to == HyperRoutes.ONBOARDING -> {
                                fadeOut(tween(HyperMotion.PAGE_EXIT_MS)) +
                                    scaleOut(targetScale = 0.97f, animationSpec = tween(HyperMotion.PAGE_EXIT_MS))
                            }
                            else -> {
                                slideOutHorizontally(
                                    animationSpec = tween(HyperMotion.PAGE_EXIT_MS, easing = HyperMotion.EaseOutExpo)
                                ) { -(it * 0.08f).toInt() } +
                                    fadeOut(tween(HyperMotion.PAGE_EXIT_MS))
                            }
                        }
                    }
                },
                popEnterTransition = {
                    if (!perf.enableComplexAnimations) {
                        fadeIn(tween(perf.navTransitionDurationMs))
                    } else {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        val fromTab = tabOrder[from]
                        val toTab = tabOrder[to]
                        if (fromTab != null && toTab != null) {
                            val dir = if (toTab >= fromTab) 1 else -1
                            slideInHorizontally(
                                animationSpec = tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo)
                            ) { (it * 0.14f).toInt() * dir } +
                                fadeIn(tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo))
                        } else {
                            slideInHorizontally(
                                animationSpec = tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo)
                            ) { -(it * 0.10f).toInt() } +
                                fadeIn(tween(HyperMotion.PAGE_ENTER_MS, easing = HyperMotion.EaseOutExpo))
                        }
                    }
                },
                popExitTransition = {
                    if (!perf.enableComplexAnimations) {
                        fadeOut(tween(perf.navTransitionDurationMs))
                    } else {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        val fromTab = tabOrder[from]
                        val toTab = tabOrder[to]
                        if (fromTab != null && toTab != null) {
                            val dir = if (toTab >= fromTab) -1 else 1
                            slideOutHorizontally(
                                animationSpec = tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo)
                            ) { (it * 0.10f).toInt() * dir } +
                                fadeOut(tween(HyperMotion.TAB_DURATION_MS - 40))
                        } else {
                            slideOutHorizontally(
                                animationSpec = tween(HyperMotion.PAGE_EXIT_MS, easing = HyperMotion.EaseOutExpo)
                            ) { (it * 0.24f).toInt() } +
                                fadeOut(tween(HyperMotion.PAGE_EXIT_MS))
                        }
                    }
                }
            ) {
                composable(HyperRoutes.AUTH) {
                    AuthScreen(
                        state = state,
                        onOpenEmail = viewModel::openEmailAuth,
                        onBackToWelcome = viewModel::backToAuthWelcome,
                        onBackToEmail = viewModel::backToEmailEntry,
                        onEmailChanged = viewModel::updateAuthEmail,
                        onSendOtp = viewModel::sendEmailOtp,
                        onOtpChanged = viewModel::updateOtpInput,
                        onVerifyOtp = {
                            viewModel.verifyEmailOtp { needsOnboarding ->
                                val dest = if (needsOnboarding) HyperRoutes.ONBOARDING else HyperRoutes.HOME
                                navController.navigate(dest) {
                                    popUpTo(HyperRoutes.AUTH) { inclusive = true }
                                }
                            }
                        },
                        onResendOtp = viewModel::resendEmailOtp,
                        onGoogleSignInClick = {
                            val activity = context.findActivity()
                            if (activity == null) {
                                viewModel.handleGoogleActivityMissing()
                                return@AuthScreen
                            }
                            viewModel.signInWithGoogle(activity) { needsOnboarding ->
                                val dest = if (needsOnboarding) HyperRoutes.ONBOARDING else HyperRoutes.HOME
                                navController.navigate(dest) {
                                    popUpTo(HyperRoutes.AUTH) { inclusive = true }
                                }
                            }
                        },
                        onOpenTerms = { navController.navigate(HyperRoutes.TERMS) },
                        onOpenPrivacy = { navController.navigate(HyperRoutes.PRIVACY) }
                    )
                }

                composable(HyperRoutes.ONBOARDING) {
                    OnboardingScreen(
                        state = state,
                        onPersonalCompleted = viewModel::completePersonalStep,
                        onGameCompleted = { ign, uid ->
                            viewModel.completeGameStep(ign, uid) {
                                navController.navigate(HyperRoutes.HOME) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        },
                        onBackToPersonal = viewModel::backToPersonalStep,
                        onCancelToAuth = {
                            viewModel.logout {
                                navController.navigate(HyperRoutes.AUTH) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        }
                    )
                }

                // Home — Header seamlessly transforms into full Search bar when isSearchActive == true
                composable(HyperRoutes.HOME) {
                    AnimatedContent(
                        targetState = state.isSearchActive,
                        transitionSpec = {
                            if (!perf.enableComplexAnimations) {
                                fadeIn(tween(perf.navTransitionDurationMs)) togetherWith
                                    fadeOut(tween(perf.navTransitionDurationMs))
                            } else if (targetState) {
                                (fadeIn(tween(200, easing = HyperMotion.EaseOutExpo)) +
                                    slideInVertically(tween(220, easing = HyperMotion.EaseOutExpo)) { -it / 24 }) togetherWith
                                    fadeOut(tween(140))
                            } else {
                                fadeIn(tween(190, easing = HyperMotion.EaseOutExpo)) togetherWith
                                    (fadeOut(tween(150)) +
                                        slideOutVertically(tween(160)) { -it / 24 })
                            }
                        },
                        label = "home_search_transform"
                    ) { searchActive ->
                        if (searchActive) {
                            SearchScreen(
                                state = state,
                                onBackToHome = { viewModel.setSearchActive(false) },
                                onQueryChange = viewModel::updateSearchQuery,
                                onSelectGameMode = viewModel::updateFilterGameMode,
                                onSelectMatchType = viewModel::updateFilterMatchType,
                                onSelectSpecialFormat = viewModel::updateFilterSpecialFormat,
                                onSelectMatchRule = viewModel::updateFilterMatchRule,
                                onSelectStatus = viewModel::updateFilterStatus,
                                onClearFilters = viewModel::clearFilters,
                                onViewTournament = { id ->
                                    navController.navigate(HyperRoutes.tournamentDetails(id))
                                },
                                onJoinTournament = viewModel::registerForTournament
                            )
                        } else {
                            HomeScreen(
                                state = state,
                                onOpenSearch = { viewModel.setSearchActive(true) },
                                onOpenNotifications = { navController.navigate(HyperRoutes.NOTIFICATIONS) },
                                onOpenProfile = { navController.navigate(HyperRoutes.PROFILE) },
                                onSelectHomeFilter = viewModel::setHomeFilterId,
                                onAdRedirect = { route ->
                                    runCatching { navController.navigate(route) }
                                },
                                onViewTournament = { id ->
                                    navController.navigate(HyperRoutes.tournamentDetails(id))
                                },
                                onJoinTournament = viewModel::registerForTournament,
                                onRetry = { viewModel.refreshAllData() }
                            )
                        }
                    }
                }

                composable(HyperRoutes.MATCHES) {
                    MatchesScreen(
                        state = state,
                        onOpenProfile = { navController.navigate(HyperRoutes.PROFILE) },
                        onOpenNotifications = { navController.navigate(HyperRoutes.NOTIFICATIONS) },
                        onSelectFilter = viewModel::setMatchesFilter,
                        onViewTournament = { id ->
                            navController.navigate(HyperRoutes.tournamentDetails(id))
                        },
                        onExploreTournaments = {
                            viewModel.setSearchActive(false)
                            navController.navigate(HyperRoutes.HOME) {
                                popUpTo(HyperRoutes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }

                composable(HyperRoutes.WALLET) {
                    WalletScreen(
                        state = state,
                        onOpenProfile = { navController.navigate(HyperRoutes.PROFILE) },
                        onOpenNotifications = { navController.navigate(HyperRoutes.NOTIFICATIONS) },
                        onCreatePaymentOrder = viewModel::createPaymentOrder,
                        onPaymentOrderReady = { order ->
                            viewModel.openPaymentOrder(order)
                            navController.navigate(HyperRoutes.PAYMENT_ORDER) {
                                launchSingleTop = true
                            }
                        },
                        onOpenOrderDetails = { orderId ->
                            navController.navigate(HyperRoutes.transactionDetails(orderId))
                        },
                        onRequestWithdrawal = viewModel::requestWithdrawal,
                        onSelectTransactionFilter = viewModel::setTransactionFilter
                    )
                }

                composable(HyperRoutes.PAYMENT_ORDER) {
                    PaymentOrderScreen(
                        order = state.activePaymentOrder,
                        isBusy = state.isPaymentBusy,
                        onBack = { navController.popBackStack() },
                        onOpenHelp = {
                            viewModel.setPendingSupportOrderId(state.activePaymentOrder?.id)
                            navController.navigate(HyperRoutes.AI_SUPPORT_CHAT) {
                                launchSingleTop = true
                            }
                        },
                        onOrderExpired = viewModel::markOrderExpiredLocally,
                        onRecordUpiSelection = viewModel::recordUpiSelection,
                        onRefreshOrder = viewModel::fetchOrderDetails,
                        onProcessGalleryEvidence = viewModel::processGalleryEvidenceForOrder,
                        onSubmitGalleryEvidence = { order, draft, utr, note ->
                            viewModel.submitPaymentEvidence(
                                order = order,
                                route = PaymentEvidenceRoute.AI_ASSISTED_GALLERY,
                                evidenceItem = draft.primaryFile,
                                textPayload = draft.textPayload,
                                userUtr = utr,
                                userMessage = note,
                                preliminaryAnalysis = draft.preliminaryAnalysis
                            ).onSuccess {
                                navController.navigate(HyperRoutes.transactionDetails(order.id)) {
                                    launchSingleTop = true
                                }
                            }
                        }
                    )
                }

                composable(
                    route = HyperRoutes.TRANSACTION_DETAILS,
                    arguments = listOf(navArgument("orderId") { type = NavType.StringType })
                ) { entry ->
                    val orderId = entry.arguments?.getString("orderId").orEmpty()
                    val order = state.activePaymentOrder?.takeIf { it.id == orderId }
                        ?: state.paymentOrders.find { it.id == orderId }
                    TransactionDetailsScreen(
                        order = order,
                        isBusy = state.isPaymentBusy,
                        onBack = { navController.popBackStack() },
                        onRefreshOrder = viewModel::fetchOrderDetails,
                        onOpenActivePaymentOrder = { active ->
                            viewModel.openPaymentOrder(active)
                            navController.navigate(HyperRoutes.PAYMENT_ORDER) {
                                launchSingleTop = true
                            }
                        },
                        onOpenSupportAssistant = { targetOrderId ->
                            viewModel.setPendingSupportOrderId(targetOrderId)
                            navController.navigate(HyperRoutes.AI_SUPPORT_CHAT) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(HyperRoutes.LEADERBOARD) {
                    val entries = viewModel.getLeaderboardEntries(LeaderboardCategory.OVERALL)
                    LeaderboardScreen(
                        state = state,
                        entries = entries,
                        onOpenProfile = { navController.navigate(HyperRoutes.PROFILE) },
                        onOpenNotifications = { navController.navigate(HyperRoutes.NOTIFICATIONS) },
                        onSelectCategory = viewModel::setLeaderboardCategory
                    )
                }

                composable(
                    route = HyperRoutes.TOURNAMENT_DETAILS,
                    arguments = listOf(navArgument("tournamentId") { type = NavType.StringType })
                ) { entry ->
                    val id = entry.arguments?.getString("tournamentId").orEmpty()
                    val tournament = state.tournaments.find { it.id == id }
                    val registration = state.registrations.find { it.tournamentId == id }
                    TournamentDetailsScreen(
                        tournament = tournament,
                        registration = registration,
                        profile = state.profile,
                        walletBalance = state.wallet.totalBalance,
                        liveSyncRevision = state.liveSyncRevision,
                        isRealtimeConnected = state.isRealtimeConnected,
                        onBack = { navController.popBackStack() },
                        onRefresh = { viewModel.refreshTournaments() },
                        onFetchSlots = viewModel::fetchTournamentSlots,
                        onRegister = viewModel::registerForTournament
                    )
                }

                composable(HyperRoutes.PROFILE) {
                    ProfileScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onOpenPlayerDetails = { navController.navigate(HyperRoutes.PLAYER_DETAILS) },
                        onOpenTeam = {
                            if (state.currentTeam != null) {
                                navController.navigate(HyperRoutes.MY_TEAM)
                            } else {
                                navController.navigate(HyperRoutes.TEAMS)
                            }
                        },
                        onOpenSettings = { navController.navigate(HyperRoutes.SETTINGS) },
                        onOpenWallet = { navController.navigate(HyperRoutes.WALLET) },
                        onOpenSupport = { navController.navigate(HyperRoutes.AI_SUPPORT_CHAT) },
                        onOpenTerms = { navController.navigate(HyperRoutes.TERMS) },
                        onOpenPrivacy = { navController.navigate(HyperRoutes.PRIVACY) },
                        onLogoutConfirmed = {
                            viewModel.logout {
                                navController.navigate(HyperRoutes.AUTH) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        }
                    )
                }

                composable(HyperRoutes.TEAMS) {
                    TeamsScreen(
                        state = state,
                        validateTeamCode = viewModel::validateTeamCode,
                        findTeamByCode = viewModel::findTeamByCode,
                        hasPendingRequest = viewModel::hasPendingJoinRequestFor,
                        onOpenCreateTeam = { navController.navigate(HyperRoutes.CREATE_TEAM) },
                        onOpenTeamDetails = { id ->
                            navController.navigate(HyperRoutes.teamDetails(id))
                        },
                        onJoinOrRequestTeam = viewModel::joinOrRequestTeam,
                        onRespondInvitation = viewModel::respondToTeamInvitation,
                        onOpenMyTeamDashboard = {
                            navController.navigate(HyperRoutes.MY_TEAM) {
                                popUpTo(HyperRoutes.TEAMS) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                        openInvitationsInitially = state.openTeamInvitesFromLink,
                        onInvitationsSheetConsumed = { viewModel.setOpenTeamInvitesFromLink(false) }
                    )
                }

                composable(HyperRoutes.CREATE_TEAM) {
                    CreateTeamScreen(
                        state = state,
                        validateTeamName = { name -> viewModel.validateTeamName(name) },
                        onCreateTeam = viewModel::createTeam,
                        findTeamById = viewModel::findTeamById,
                        onInviteMember = viewModel::inviteTeamMember,
                        onGoToDashboard = {
                            navController.navigate(HyperRoutes.MY_TEAM) {
                                popUpTo(HyperRoutes.TEAMS) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = HyperRoutes.TEAM_DETAILS,
                    arguments = listOf(navArgument("teamId") { type = NavType.StringType })
                ) { entry ->
                    val id = entry.arguments?.getString("teamId").orEmpty()
                    val team = state.teams.find { it.id == id } ?: viewModel.findTeamById(id)
                    TeamDetailsScreen(
                        team = team,
                        state = state,
                        hasPendingRequest = viewModel.hasPendingJoinRequestFor(id),
                        onJoinOrRequestTeam = viewModel::joinOrRequestTeam,
                        onAcceptInvitation = { invId -> viewModel.respondToTeamInvitation(invId, true) },
                        onOpenMyTeam = {
                            navController.navigate(HyperRoutes.MY_TEAM) {
                                popUpTo(HyperRoutes.TEAMS) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(HyperRoutes.MY_TEAM) {
                    MyTeamDashboardScreen(
                        state = state,
                        onInviteMember = viewModel::inviteTeamMember,
                        onRespondToRequest = viewModel::respondToTeamJoinRequest,
                        onRemoveMember = viewModel::removeTeamMember,
                        onTransferLeadership = viewModel::transferTeamLeadership,
                        onLeaveTeam = viewModel::leaveCurrentTeam,
                        onOpenSettings = { navController.navigate(HyperRoutes.TEAM_SETTINGS) },
                        onBrowseTeams = {
                            navController.navigate(HyperRoutes.TEAMS) {
                                popUpTo(HyperRoutes.MY_TEAM) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(HyperRoutes.TEAM_SETTINGS) {
                    TeamSettingsScreen(
                        state = state,
                        validateTeamName = viewModel::validateTeamName,
                        onUpdateTeamInfo = viewModel::updateCurrentTeamInfo,
                        onInviteMember = viewModel::inviteTeamMember,
                        onRespondToInvitation = viewModel::respondToTeamInvitation,
                        onRespondToRequest = viewModel::respondToTeamJoinRequest,
                        onTransferLeadership = viewModel::transferTeamLeadership,
                        onLeaveTeam = viewModel::leaveCurrentTeam,
                        onDisbandTeam = viewModel::disbandCurrentTeam,
                        onLeftOrDisbanded = {
                            navController.navigate(HyperRoutes.TEAMS) {
                                popUpTo(HyperRoutes.MY_TEAM) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(HyperRoutes.PLAYER_DETAILS) {
                    PlayerDetailsScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onSaveDetails = viewModel::updateProfileDetails
                    )
                }

                composable(HyperRoutes.NOTIFICATIONS) {
                    NotificationsScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onMarkRead = viewModel::markNotificationRead,
                        onMarkAllRead = viewModel::markAllNotificationsRead
                    )
                }

                composable(HyperRoutes.SETTINGS) {
                    SettingsScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onSelectAppearance = viewModel::setAppearanceMode,
                        onUpdateNotificationPrefs = viewModel::updateNotificationPrefs,
                        onUpdateSecurityPrefs = viewModel::updateSecurityPrefs,
                        onOpenPlayerDetails = { navController.navigate(HyperRoutes.PLAYER_DETAILS) },
                        onOpenSupport = { navController.navigate(HyperRoutes.AI_SUPPORT_CHAT) },
                        onOpenTerms = { navController.navigate(HyperRoutes.TERMS) },
                        onOpenPrivacy = { navController.navigate(HyperRoutes.PRIVACY) },
                        onLogoutConfirmed = {
                            viewModel.logout {
                                navController.navigate(HyperRoutes.AUTH) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        },
                        onRequestAccountDeletion = { reason, onDeleted ->
                            viewModel.requestAccountDeletion(reason = reason, onDeleted = onDeleted)
                        }
                    )
                }

                composable(HyperRoutes.SUPPORT) {
                    AiSupportChatScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onSendMessage = viewModel::sendAiSupportMessage,
                        onSubmitTicket = viewModel::submitSupportTicket,
                        onSubmitBugReport = viewModel::submitBugReport,
                        onSubmitExpiredEvidence = { order, file, utr, msg ->
                            viewModel.submitPaymentEvidence(
                                order = order,
                                route = PaymentEvidenceRoute.AI_ASSISTED_GALLERY,
                                evidenceItem = file,
                                textPayload = null,
                                userUtr = utr,
                                userMessage = msg
                            )
                        },
                        onMarkFormSubmitted = viewModel::markSupportFormSubmitted,
                        onNavigateRoute = { route ->
                            navigateIfAllowedSupportRoute(navController, route, state.dsuConfig.allowedRoutes)
                        },
                        onSubmitFeedback = viewModel::submitAiFeedback,
                        onClearChat = viewModel::clearAiSupportChat,
                        onJoinMatch = viewModel::joinTournamentFromDsu,
                        onUpdatePassword = viewModel::updatePasswordViaDsu,
                        onDraftChanged = viewModel::updateAiChatDraft,
                        onSaveScrollPosition = viewModel::saveAiChatScrollPosition
                    )
                }

                composable(HyperRoutes.AI_SUPPORT_CHAT) {
                    AiSupportChatScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onSendMessage = viewModel::sendAiSupportMessage,
                        onSubmitTicket = viewModel::submitSupportTicket,
                        onSubmitBugReport = viewModel::submitBugReport,
                        onSubmitExpiredEvidence = { order, file, utr, msg ->
                            viewModel.submitPaymentEvidence(
                                order = order,
                                route = PaymentEvidenceRoute.AI_ASSISTED_GALLERY,
                                evidenceItem = file,
                                textPayload = null,
                                userUtr = utr,
                                userMessage = msg
                            )
                        },
                        onMarkFormSubmitted = viewModel::markSupportFormSubmitted,
                        onNavigateRoute = { route ->
                            navigateIfAllowedSupportRoute(navController, route, state.dsuConfig.allowedRoutes)
                        },
                        onSubmitFeedback = viewModel::submitAiFeedback,
                        onClearChat = viewModel::clearAiSupportChat,
                        onJoinMatch = viewModel::joinTournamentFromDsu,
                        onUpdatePassword = viewModel::updatePasswordViaDsu,
                        onDraftChanged = viewModel::updateAiChatDraft,
                        onSaveScrollPosition = viewModel::saveAiChatScrollPosition
                    )
                }

                composable(HyperRoutes.TERMS) {
                    TermsScreen(
                        legalStateFlow = viewModel.legalPageStates,
                        onRefresh = { viewModel.refreshLegalPage("TERMS_OF_SERVICE") },
                        onBack = { navController.popBackStack() },
                        onOpenSupport = {
                            navController.navigate(HyperRoutes.SUPPORT) { launchSingleTop = true }
                        }
                    )
                }

                composable(HyperRoutes.PRIVACY) {
                    PrivacyPolicyScreen(
                        legalStateFlow = viewModel.legalPageStates,
                        onRefresh = { viewModel.refreshLegalPage("PRIVACY_POLICY") },
                        onBack = { navController.popBackStack() },
                        onOpenSupport = {
                            navController.navigate(HyperRoutes.SUPPORT) { launchSingleTop = true }
                        }
                    )
                }

                composable(
                    route = HyperRoutes.DYNAMIC_PAGE,
                    arguments = listOf(navArgument("pageId") { type = NavType.StringType })
                ) { entry ->
                    val pageId = entry.arguments?.getString("pageId").orEmpty()
                    DynamicPageScreen(
                        pageId = pageId,
                        isAuthenticated = state.isAuthenticated,
                        onBack = { navController.popBackStack() },
                        onNavigateRoute = { rawRoute ->
                            navigateIfAllowedSupportRoute(navController, rawRoute, state.dsuConfig.allowedRoutes)
                        },
                        onJoinMatch = viewModel::joinTournamentFromDsu,
                        onUpdatePassword = viewModel::updatePasswordViaDsu,
                        onToast = { msg ->
                            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showBottomBar && currentRoute != null,
            enter = if (perf.enableComplexAnimations) {
                slideInVertically(
                    animationSpec = tween(HyperMotion.TAB_DURATION_MS, easing = HyperMotion.EaseOutExpo)
                ) { it } + fadeIn(tween(180))
            } else {
                fadeIn(tween(perf.navTransitionDurationMs))
            },
            exit = if (perf.enableComplexAnimations) {
                slideOutVertically(
                    animationSpec = tween(170, easing = HyperMotion.EaseInOutStandard)
                ) { it } + fadeOut(tween(130))
            } else {
                fadeOut(tween(perf.navTransitionDurationMs))
            }
        ) {
            HyperBottomBar(
                currentRoute = currentRoute ?: lastTabRoute,
                onTabSelected = { tab: BottomNavTab ->
                    if (tab.route != currentRoute) {
                        if (tab == BottomNavTab.HOME) viewModel.setSearchActive(false)
                        navController.navigate(tab.route) {
                            popUpTo(HyperRoutes.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            )
        }
    }

    if (showNotificationRationale && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        HyperConfirmDialog(
            title = "Stay Updated on Matches",
            message = "Allow notifications for match countdowns, room credentials, wallet updates, and official Hyper eSports announcements.",
            confirmText = "Allow",
            dismissText = "Not Now",
            onConfirm = {
                showNotificationRationale = false
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onDismiss = {
                showNotificationRationale = false
                viewModel.markNotificationPermissionPrompted()
            }
        )
    }

    // Global Android Sharesheet Receipt Receiver Sheet (Route A & Route B2)
    val shareDraft = state.incomingShareDraft
    if (state.isAuthenticated && shareDraft != null) {
        val eligibleOrders = remember(state.paymentOrders) {
            state.paymentOrders.filter { it.status.canSubmitShareEvidence && !it.isExpiredLocally() }
        }
        PaymentEvidenceReceiverSheet(
            draft = shareDraft,
            eligibleOrders = eligibleOrders,
            preselectedOrderId = state.preselectedShareOrderId,
            onDismiss = viewModel::dismissIncomingShare,
            onOpenFridaySupport = { targetOrderId ->
                viewModel.dismissIncomingShare()
                viewModel.setPendingSupportOrderId(targetOrderId)
                navController.navigate(HyperRoutes.AI_SUPPORT_CHAT) {
                    launchSingleTop = true
                }
            },
            onSubmit = { order, utr, note ->
                viewModel.submitPaymentEvidence(
                    order = order,
                    route = PaymentEvidenceRoute.SHARE_RECEIPT,
                    evidenceItem = shareDraft.primaryFile,
                    textPayload = shareDraft.textPayload,
                    userUtr = utr,
                    userMessage = note,
                    preliminaryAnalysis = shareDraft.preliminaryAnalysis
                ).onSuccess {
                    navController.navigate(HyperRoutes.transactionDetails(order.id)) {
                        launchSingleTop = true
                    }
                }
            }
        )
    }

    // Strictly non-dismissible overlay during receipt preprocessing, OCR extraction, and backend submission
    val processingState = state.evidenceProcessingState
    if (processingState is EvidenceProcessingState.Processing) {
        PaymentProcessingOverlay(
            stageLabel = processingState.stageLabel,
            orderCode = processingState.orderCode,
            attemptCode = processingState.attemptCode
        )
    }
}

private fun navigateIfAllowedSupportRoute(
    navController: androidx.navigation.NavController,
    rawRoute: String,
    allowedStaticRoutes: Set<String>
) {
    val route = rawRoute.trim()
    if (!DsuValidator.isRouteAllowed(route, allowedStaticRoutes)) return
    navController.navigate(route) {
        launchSingleTop = true
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
