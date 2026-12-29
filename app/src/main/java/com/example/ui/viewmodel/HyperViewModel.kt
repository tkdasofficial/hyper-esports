package com.example.ui.viewmodel

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.navigation.AppDeepLink
import com.example.navigation.DeepLinkDeduplicator
import com.example.navigation.DeepLinkParser
import com.example.data.auth.AuthConstants
import com.example.data.auth.AuthError
import com.example.data.auth.AuthRepository
import com.example.data.auth.AuthResult
import com.example.data.auth.AuthSession
import com.example.data.auth.AuthenticatedUserBundle
import com.example.data.auth.EncryptedSessionStore
import com.example.data.auth.NativeGoogleSignInHelper
import com.example.data.auth.SupabaseAuthRepository
import com.example.data.ai.AiChatMessage
import com.example.data.ai.AiChatRepository
import com.example.data.ai.AiChatRole
import com.example.data.ai.AiChatSession
import com.example.data.ai.AiResponseSource
import com.example.data.ai.AiSupportContext
import com.example.data.ai.AiTypingPhase
import com.example.data.ai.SupabaseAiChatRepository
import com.example.data.ai.SupportBootstrap
import com.example.data.ai.SupportFormType
import com.example.data.dsu.DsuClientConfig
import com.example.data.dsu.DsuRepository
import com.example.data.dsu.DsuRuntimeManager
import com.example.data.dsu.DsuRuntimeState
import com.example.data.payment.EvidenceSubmissionResult
import com.example.data.payment.EvidenceValidationResult
import com.example.data.payment.IncomingEvidenceItem
import com.example.data.payment.IncomingShareDraft
import com.example.data.payment.PaymentEntryConfig
import com.example.data.payment.PaymentEvidenceRoute
import com.example.data.payment.EvidenceProcessingState
import com.example.data.payment.PaymentEvidenceStorage
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.hspvrs.AuthorizedPaymentApp
import com.example.data.payment.hspvrs.HspvrsPipelineResult
import com.example.data.payment.hspvrs.PaymentSourceDetector
import com.example.data.payment.hspvrs.PaymentVerificationCoordinator
import com.example.data.payment.hspvrs.ReconciliationRecord
import com.example.data.payment.hspvrs.WalletRestrictionSummary
import com.example.data.payment.SupabasePaymentRepository
import com.example.data.payment.UpiUriBuilder
import com.example.data.local.PreferencesStore
import com.example.util.PerformanceProfile
import com.example.data.model.AppNotification
import com.example.data.model.AppearanceMode
import com.example.data.model.FaqItem
import com.example.data.model.GameMode
import com.example.data.model.HomeQuickFilter
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.model.MatchRule
import com.example.data.model.MatchType
import com.example.data.model.MatchesFilter
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationGroup
import com.example.data.model.NotificationPreferences
import com.example.data.model.PlayerProfile
import com.example.data.model.RegistrationResult
import com.example.data.model.SecurityPreferences
import com.example.data.model.SpecialFormat
import com.example.data.model.SupportTicket
import com.example.data.model.Tournament
import com.example.data.model.TournamentFilter
import com.example.data.model.TournamentMatch
import com.example.data.model.TournamentParticipantSlot
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.data.model.Transaction
import com.example.data.model.TransactionType
import com.example.data.model.User
import com.example.data.model.Wallet
import com.example.data.model.InvitationStatus
import com.example.data.model.JoinRequestStatus
import com.example.data.model.ManagedTeam
import com.example.data.model.TeamInvitation
import com.example.data.model.TeamJoinRequest
import com.example.data.model.TeamOperationResult
import com.example.data.model.TeamUserDirectoryEntry
import com.example.data.model.TeamVisibility
import com.example.data.repository.LeaderboardRepository
import com.example.data.repository.MatchRepository
import com.example.data.repository.NotificationRepository
import com.example.data.repository.SupportRepository
import com.example.data.repository.TeamRepository
import com.example.data.repository.TournamentRepository
import com.example.data.repository.WalletRepository
import com.example.data.supabase.SupabaseLeaderboardRepository
import com.example.data.supabase.SupabaseMatchRepository
import com.example.data.supabase.SupabaseNotificationRepository
import com.example.data.supabase.SupabasePreferencesSync
import com.example.data.supabase.SupabaseRealtimeClient
import com.example.data.supabase.SupabaseRestClient
import com.example.data.supabase.SupabaseSupportRepository
import com.example.data.supabase.SupabaseTeamRepository
import com.example.data.supabase.SupabaseTournamentRepository
import com.example.data.supabase.SupabaseWalletRepository
import com.example.data.model.MAX_TEAM_LOGO_BYTES
import com.example.data.supabase.SupabaseResult
import com.example.reminders.HyperAutoRemindersEngine
import org.heaven.messaging.HNCM
import org.heaven.messaging.HNCMLogger
import org.heaven.messaging.HNCMNotificationPreferences
import org.heaven.messaging.HNCMSyncTrigger
import java.io.ByteArrayOutputStream
import coil.Coil
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AuthStage {
    WELCOME, EMAIL_ENTRY, OTP_ENTRY
}

data class HyperUiState(
    val isInitialized: Boolean = false,
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    val isAuthenticated: Boolean = false,
    val registrationStep: Int = 0, // 0 = auth, 1 = personal, 2 = game, 3 = done
    val user: User? = null,
    val profile: PlayerProfile = PlayerProfile.empty(),
    val authStage: AuthStage = AuthStage.WELCOME,
    val authWelcomeError: String? = null,
    val authEmailInput: String = "",
    val authEmailError: String? = null,
    val otpInput: String = "",
    val otpError: String? = null,
    val otpAttemptsRemaining: Int = AuthConstants.OTP_MAX_ATTEMPTS,
    val otpResendSeconds: Int = 0,
    val isAuthLoading: Boolean = false,
    val onboardingError: String? = null,
    val prefillGoogleName: String? = null,
    val tournaments: List<Tournament> = emptyList(),
    val filter: TournamentFilter = TournamentFilter(),
    val selectedHomeFilterId: String = "ALL",
    val isSearchActive: Boolean = false,
    val registrations: List<TournamentRegistration> = emptyList(),
    val selectedMatchesFilter: MatchesFilter = MatchesFilter.UPCOMING,
    val wallet: Wallet = Wallet(depositBalance = 0, winningBalance = 0),
    val transactions: List<Transaction> = emptyList(),
    val selectedTransactionFilter: TransactionType? = null,
    val leaderboardCategory: LeaderboardCategory = LeaderboardCategory.OVERALL,
    val leaderboardEntries: Map<LeaderboardCategory, List<LeaderboardEntry>> = emptyMap(),
    val notifications: List<AppNotification> = emptyList(),
    val faqs: List<FaqItem> = emptyList(),
    val tickets: List<SupportTicket> = emptyList(),
    val notificationPrefs: NotificationPreferences = NotificationPreferences(),
    val securityPrefs: SecurityPreferences = SecurityPreferences(),
    val statusBannerMessage: String? = null,
    val isDataLoading: Boolean = false,
    val isCoreLoaded: Boolean = false,
    val isTournamentsLoading: Boolean = false,
    val isWalletLoading: Boolean = false,
    val isLeaderboardLoading: Boolean = false,
    val isNotificationsLoading: Boolean = false,
    val isTeamsLoading: Boolean = false,
    val dataError: String? = null,
    val isRealtimeConnected: Boolean = false,
    val liveSyncRevision: Long = 0L,
    val lastSyncedAtLabel: String? = null,
    val teams: List<ManagedTeam> = emptyList(),
    val currentTeamId: String? = null,
    val teamInvitations: List<TeamInvitation> = emptyList(),
    val teamJoinRequests: List<TeamJoinRequest> = emptyList(),
    val teamUserDirectory: List<TeamUserDirectoryEntry> = emptyList(),
    val aiChatSession: AiChatSession? = null,
    val aiChatMessages: List<AiChatMessage> = emptyList(),
    val aiTypingPhase: AiTypingPhase = AiTypingPhase.IDLE,
    val aiQuickSuggestions: List<String> = emptyList(),
    val aiChatUsingLocalCache: Boolean = false,
    val isAiChatLoading: Boolean = false,
    val pendingDeepLink: AppDeepLink? = null,
    val openTeamInvitesFromLink: Boolean = false,
    val paymentEntryConfig: PaymentEntryConfig = PaymentEntryConfig(),
    val paymentOrders: List<PaymentOrder> = emptyList(),
    val activePaymentOrder: PaymentOrder? = null,
    val isPaymentBusy: Boolean = false,
    val isWithdrawalBusy: Boolean = false,
    val evidenceProcessingState: EvidenceProcessingState = EvidenceProcessingState.Idle,
    val authorizedPaymentApps: List<AuthorizedPaymentApp> = PaymentSourceDetector.DEFAULT_FALLBACK_REGISTRY,
    val paymentReconciliations: List<ReconciliationRecord> = emptyList(),
    val walletRestriction: WalletRestrictionSummary = WalletRestrictionSummary(),
    val incomingShareDraft: IncomingShareDraft? = null,
    val preselectedShareOrderId: String? = null,
    val supportBootstrap: SupportBootstrap = SupportBootstrap(),
    val pendingSupportOrderId: String? = null,
    val dsuConfig: DsuClientConfig = DsuClientConfig(),
    val dsuRuntimeState: DsuRuntimeState = DsuRuntimeState(),
    val aiChatDraft: String = "",
    val aiChatScrollIndex: Int = 0,
    val aiChatScrollOffset: Int = 0,
    val aiChatSessionLoaded: Boolean = false
) {
    val currentTeam: ManagedTeam?
        get() = currentTeamId?.let { id -> teams.find { it.id == id } }

    val publicTeams: List<ManagedTeam>
        get() = teams.filter { it.visibility == TeamVisibility.PUBLIC }

    val receivedPendingInvitations: List<TeamInvitation>
        get() = teamInvitations.filter {
            it.inviteeUsername.equals(profile.username, ignoreCase = true) &&
                it.status == InvitationStatus.PENDING
        }

    val currentTeamPendingRequests: List<TeamJoinRequest>
        get() = currentTeamId?.let { id ->
            teamJoinRequests.filter { it.teamId == id && it.status == JoinRequestStatus.PENDING }
        }.orEmpty()

    val currentTeamSentInvitations: List<TeamInvitation>
        get() = currentTeamId?.let { id ->
            teamInvitations.filter {
                it.teamId == id &&
                    it.status == InvitationStatus.PENDING &&
                    !it.inviteeUsername.equals(profile.username, ignoreCase = true)
            }
        }.orEmpty()

    val isCurrentTeamLeader: Boolean
        get() = currentTeam?.isLeader(profile.username) == true

    val filteredTournaments: List<Tournament>
        get() = tournaments.filter { t ->
            val q = filter.query.trim().lowercase()
            val matchQ = q.isEmpty() ||
                t.title.lowercase().contains(q) ||
                t.mapName.lowercase().contains(q) ||
                t.gameMode.code.lowercase().contains(q) ||
                t.matchType.label.lowercase().contains(q)
            val matchMode = filter.gameMode == null || t.gameMode == filter.gameMode
            val matchType = filter.matchType == null || t.matchType == filter.matchType
            val matchFormat = filter.specialFormat == SpecialFormat.STANDARD ||
                t.specialFormat == filter.specialFormat
            val matchRule = filter.matchRule == null || t.matchRule == filter.matchRule
            val matchStatus = filter.status == null || t.status == filter.status
            matchQ && matchMode && matchType && matchFormat && matchRule && matchStatus
        }

    val unreadNotificationsCount: Int
        get() = notifications.count { !it.isRead }
}

private data class CoreStreamSnapshot(
    val tournaments: List<Tournament>,
    val registrations: List<TournamentRegistration>,
    val wallet: Wallet,
    val transactions: List<Transaction>,
    val notifications: List<AppNotification>
)

class HyperViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsStore = PreferencesStore(application.applicationContext)
    private val sessionStore = EncryptedSessionStore(application.applicationContext)
    private val authRepo: AuthRepository = SupabaseAuthRepository.create(sessionStore, prefsStore)
    private val restClient = SupabaseRestClient(tokenProvider = { authRepo.getValidSessionToken() })
    private val currentUserIdProvider: () -> String? = {
        _uiState.value.user?.id ?: authRepo.currentSession()?.userId
    }
    private val tournamentRepo: TournamentRepository = SupabaseTournamentRepository(restClient)
    private val matchRepo: MatchRepository = SupabaseMatchRepository(restClient)
    private val walletRepo: WalletRepository = SupabaseWalletRepository(restClient, currentUserIdProvider)
    private val leaderboardRepoImpl = SupabaseLeaderboardRepository(restClient)
    private val leaderboardRepo: LeaderboardRepository = leaderboardRepoImpl
    private val notificationRepo: NotificationRepository = SupabaseNotificationRepository(restClient, currentUserIdProvider, prefsStore)
    private val supportRepo: SupportRepository = SupabaseSupportRepository(restClient, currentUserIdProvider)
    private val aiChatRepo: AiChatRepository = SupabaseAiChatRepository(restClient, currentUserIdProvider)
    private val dsuRepo = DsuRepository(application.applicationContext, restClient, { authRepo.getValidSessionToken() })
    val dsuRuntimeManager = DsuRuntimeManager(
        context = application.applicationContext,
        restClient = restClient,
        appVersionCode = runCatching {
            val info = application.packageManager.getPackageInfo(application.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
        }.getOrDefault(100),
        appVersionName = runCatching {
            application.packageManager.getPackageInfo(application.packageName, 0).versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
    )
    private val legalRepo = com.example.data.supabase.SupabaseLegalRepository(restClient)
    private val paymentRepo = SupabasePaymentRepository(application.applicationContext, restClient, currentUserIdProvider)
    private val performanceProfile: PerformanceProfile =
        (application as? com.example.HyperApplication)?.performanceProfile
            ?: PerformanceProfile.detect(application.applicationContext)
    private val teamRepo: TeamRepository = SupabaseTeamRepository(restClient, notificationRepo)
    private val prefsSync = SupabasePreferencesSync(restClient, currentUserIdProvider)
    private val realtimeClient = SupabaseRealtimeClient(tokenProvider = { authRepo.getValidSessionToken() })
    private val remindersEngine = HyperAutoRemindersEngine(application.applicationContext)

    private val _uiState = MutableStateFlow(HyperUiState())
    val uiState: StateFlow<HyperUiState> = _uiState.asStateFlow()

    private val _legalPageStates = MutableStateFlow<Map<String, com.example.ui.screens.LegalUiState>>(emptyMap())
    val legalPageStates: StateFlow<Map<String, com.example.ui.screens.LegalUiState>> = _legalPageStates.asStateFlow()

    private var otpTimerJob: Job? = null
    private var aiReplyJob: Job? = null
    private var otpExpiresAtEpochSec: Long = 0L
    private var otpUsed: Boolean = false
    private var foregroundPollJob: Job? = null
    private var realtimeDebounceJob: Job? = null
    private val pendingChangedTables = LinkedHashSet<String>()
    private var isAppInForeground: Boolean = false
    private var lastFullRefreshAtMs: Long = 0L
    private val routeRefreshTimestamps = mutableMapOf<String, Long>()
    private val prefetchedLogoUrls = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            val cachedDsu = dsuRepo.loadCachedConfig()
            val cachedBundle = dsuRuntimeManager.hydrateFromCache()
            _uiState.update { it.copy(dsuConfig = cachedDsu, dsuRuntimeState = cachedBundle) }
            // Keep periodic DSU recovery running in background to catch missed Realtime events
            viewModelScope.launch {
                dsuRuntimeManager.state.collect { rt ->
                    _uiState.update { it.copy(dsuRuntimeState = rt) }
                }
            }
            viewModelScope.launch {
                dsuRuntimeManager.refreshBundle(force = true)
                dsuRuntimeManager.runPeriodicSyncLoop()
            }
            // Phase 1: Instant local shell hydration (~5ms) so header & bottom nav render immediately
            // right after the 1-second splash screen without waiting on network auth.
            val initial = prefsStore.sessionFlow.first()
            val hasCachedAuth = initial.isAuthenticated && initial.userId.isNotBlank()
            if (hasCachedAuth) {
                val cachedProfile = PlayerProfile.empty().copy(
                    legalName = initial.savedLegalName,
                    username = initial.savedUsername,
                    dateOfBirth = initial.savedDob,
                    ign = initial.savedIgn,
                    gameUid = initial.savedUid,
                    isVerified = initial.savedIsVerified,
                    memberSince = initial.savedMemberSince.ifBlank { "New" }
                )
                _uiState.update {
                    it.copy(
                        isInitialized = true,
                        appearanceMode = initial.appearanceMode,
                        isAuthenticated = true,
                        registrationStep = initial.registrationStep.coerceIn(1, 3),
                        user = User(initial.userId, initial.authEmail, initial.authProvider),
                        profile = cachedProfile,
                        notificationPrefs = initial.notificationPrefs,
                        securityPrefs = initial.securityPrefs,
                        isDataLoading = true,
                        isTournamentsLoading = true,
                        isWalletLoading = true,
                        isLeaderboardLoading = true,
                        isNotificationsLoading = true,
                        isTeamsLoading = true
                    )
                }
            }

            // Phase 2: Network session validation + parallel data load running concurrently during splash.
            when (val restored = authRepo.restoreSession()) {
                is AuthResult.Success -> {
                    val bundle = restored.data
                    if (bundle != null) {
                        val syncedProfile = bundle.profile.toPlayerProfile()
                        _uiState.update {
                            it.copy(
                                isInitialized = true,
                                appearanceMode = initial.appearanceMode,
                                isAuthenticated = true,
                                registrationStep = bundle.profile.registrationStep,
                                user = User(
                                    id = bundle.session.userId,
                                    email = bundle.session.email,
                                    authProvider = bundle.session.authProvider
                                ),
                                profile = syncedProfile,
                                notificationPrefs = initial.notificationPrefs,
                                securityPrefs = initial.securityPrefs
                            )
                        }
                        refreshAllData()
                        viewModelScope.launch {
                            val latestDsu = dsuRepo.fetchLatestConfig()
                            _uiState.update { it.copy(dsuConfig = latestDsu) }
                            dsuRuntimeManager.refreshBundle(force = true)
                        }
                        if (HNCM.isInitialized()) {
                            HNCM.onAuthSessionReady(HNCMSyncTrigger.AUTH_RESTORED)
                        }
                        if (isAppInForeground) startLiveSync()
                    } else {
                        _uiState.update {
                            it.copy(
                                isInitialized = true,
                                isCoreLoaded = true,
                                isDataLoading = false,
                                isTournamentsLoading = false,
                                isWalletLoading = false,
                                isLeaderboardLoading = false,
                                isNotificationsLoading = false,
                                isTeamsLoading = false,
                                appearanceMode = initial.appearanceMode,
                                isAuthenticated = false,
                                registrationStep = 0,
                                user = null,
                                profile = PlayerProfile.empty(),
                                notificationPrefs = initial.notificationPrefs,
                                securityPrefs = initial.securityPrefs
                            )
                        }
                    }
                }
                is AuthResult.Failure -> {
                    val keepCachedOffline = restored.error is AuthError.NetworkError && hasCachedAuth
                    if (keepCachedOffline) {
                        _uiState.update {
                            it.copy(
                                isInitialized = true,
                                isCoreLoaded = true,
                                isDataLoading = false,
                                isTournamentsLoading = false,
                                isWalletLoading = false,
                                isLeaderboardLoading = false,
                                isNotificationsLoading = false,
                                isTeamsLoading = false,
                                dataError = "You appear to be offline. Showing cached profile details."
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isInitialized = true,
                                isCoreLoaded = true,
                                isDataLoading = false,
                                isTournamentsLoading = false,
                                isWalletLoading = false,
                                isLeaderboardLoading = false,
                                isNotificationsLoading = false,
                                isTeamsLoading = false,
                                appearanceMode = initial.appearanceMode,
                                isAuthenticated = false,
                                registrationStep = 0,
                                user = null,
                                profile = PlayerProfile.empty(),
                                authWelcomeError = if (restored.error is AuthError.SessionExpired) {
                                    restored.error.userMessage
                                } else null,
                                notificationPrefs = initial.notificationPrefs,
                                securityPrefs = initial.securityPrefs
                            )
                        }
                    }
                }
            }
        }

        // Observe persisted theme and settings changes
        viewModelScope.launch {
            prefsStore.sessionFlow.collect { stored ->
                _uiState.update {
                    it.copy(
                        appearanceMode = stored.appearanceMode,
                        notificationPrefs = stored.notificationPrefs,
                        securityPrefs = stored.securityPrefs
                    )
                }
            }
        }

        // Observe repository streams with typed snapshot & off-main-thread reminder sync
        viewModelScope.launch {
            var lastTourKey: Int = 0
            var lastTxKey: Int = 0
            combine(
                tournamentRepo.tournaments,
                matchRepo.registrations,
                walletRepo.wallet,
                walletRepo.transactions,
                notificationRepo.notifications
            ) { tours, regs, wallet, txs, notifs ->
                CoreStreamSnapshot(tours, regs, wallet, txs, notifs)
            }.collect { (tours, regs, wallet, txs, notifs) ->
                _uiState.update {
                    it.copy(
                        tournaments = tours,
                        registrations = regs,
                        wallet = wallet,
                        transactions = txs,
                        notifications = notifs
                    )
                }
                val current = _uiState.value
                if (current.isAuthenticated) {
                    val tourKey = 31 * (31 * tours.hashCode() + regs.hashCode()) +
                        current.notificationPrefs.matchReminders.hashCode()
                    val txKey = 31 * txs.hashCode() + current.notificationPrefs.walletAlerts.hashCode()
                    val syncTours = tourKey != lastTourKey
                    val syncTxs = txKey != lastTxKey
                    if (syncTours || syncTxs) {
                        lastTourKey = tourKey
                        lastTxKey = txKey
                        val matchRemEnabled = current.notificationPrefs.matchReminders
                        val walletAlertEnabled = current.notificationPrefs.walletAlerts
                        try {
                            withContext(Dispatchers.IO) {
                                if (syncTours) {
                                    remindersEngine.syncTournamentReminders(
                                        tournaments = tours,
                                        registrations = regs,
                                        matchRemindersEnabled = matchRemEnabled
                                    )
                                }
                                if (syncTxs) {
                                    remindersEngine.syncTransactionReminders(
                                        transactions = txs,
                                        walletAlertsEnabled = walletAlertEnabled
                                    )
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            HNCMLogger.error("reminder_sync_failed", throwable = t)
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            combine(
                supportRepo.faqs,
                supportRepo.tickets,
                leaderboardRepo.entriesByCategory
            ) { faqs, tickets, lb ->
                Triple(faqs, tickets, lb)
            }.collect { (faqs, tickets, lb) ->
                _uiState.update { it.copy(faqs = faqs, tickets = tickets, leaderboardEntries = lb) }
            }
        }

        // Observe H-SPVRS payment config, order history, active order, registry, reconciliation & restriction streams
        viewModelScope.launch {
            combine(
                paymentRepo.entryConfig,
                paymentRepo.orders,
                paymentRepo.activeOrder
            ) { cfg, orders, active ->
                Triple(cfg, orders, active)
            }.collect { (cfg, orders, active) ->
                _uiState.update {
                    it.copy(
                        paymentEntryConfig = cfg,
                        paymentOrders = orders,
                        activePaymentOrder = active
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                paymentRepo.authorizedApps,
                paymentRepo.reconciliations,
                paymentRepo.walletRestriction
            ) { apps, recons, restriction ->
                Triple(apps, recons, restriction)
            }.collect { (apps, recons, restriction) ->
                _uiState.update {
                    it.copy(
                        authorizedPaymentApps = apps,
                        paymentReconciliations = recons,
                        walletRestriction = restriction
                    )
                }
            }
        }

        // Observe team repository streams and sync profile.team dynamically
        viewModelScope.launch {
            combine(
                teamRepo.teams,
                teamRepo.currentTeamId,
                teamRepo.invitations,
                teamRepo.joinRequests,
                teamRepo.userDirectory
            ) { teams, currentId, invitations, requests, directory ->
                listOf(teams, currentId, invitations, requests, directory)
            }.collect { values ->
                @Suppress("UNCHECKED_CAST")
                val teams = values[0] as List<ManagedTeam>
                val currentId = values[1] as String?
                @Suppress("UNCHECKED_CAST")
                val invitations = values[2] as List<TeamInvitation>
                @Suppress("UNCHECKED_CAST")
                val requests = values[3] as List<TeamJoinRequest>
                @Suppress("UNCHECKED_CAST")
                val directory = values[4] as List<TeamUserDirectoryEntry>
                val activeTeam = currentId?.let { id -> teams.find { it.id == id } }
                _uiState.update { state ->
                    state.copy(
                        teams = teams,
                        currentTeamId = currentId,
                        teamInvitations = invitations,
                        teamJoinRequests = requests,
                        teamUserDirectory = directory,
                        profile = state.profile.copy(team = activeTeam?.toLegacyTeam())
                    )
                }
            }
        }

        // Observe live Supabase Realtime WebSocket state & table change events
        viewModelScope.launch {
            realtimeClient.isConnected.collect { connected ->
                _uiState.update { it.copy(isRealtimeConnected = connected) }
            }
        }
        viewModelScope.launch {
            realtimeClient.changedTables.collect { table ->
                synchronized(pendingChangedTables) {
                    pendingChangedTables.add(table)
                }
                scheduleDebouncedRealtimeRefresh()
            }
        }
    }

    private fun currentTimeLabel(): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    private fun bumpSyncedRevision() {
        _uiState.update {
            it.copy(
                liveSyncRevision = it.liveSyncRevision + 1L,
                lastSyncedAtLabel = currentTimeLabel()
            )
        }
    }

    private fun scheduleDebouncedRealtimeRefresh() {
        realtimeDebounceJob?.cancel()
        realtimeDebounceJob = viewModelScope.launch {
            delay(400L)
            val tables = synchronized(pendingChangedTables) {
                val copy = pendingChangedTables.toSet()
                pendingChangedTables.clear()
                copy
            }
            if (tables.isEmpty() || !_uiState.value.isAuthenticated) return@launch

            var shouldBumpRevision = false
            if ("tournaments" in tables || "games" in tables) {
                tournamentRepo.refresh()
                matchRepo.refresh()
                shouldBumpRevision = true
            }
            if (tables.any { it in setOf("tournament_registrations", "match_participants", "tournament_activity_logs") }) {
                tournamentRepo.refresh()
                matchRepo.refresh()
                leaderboardRepo.refresh(_uiState.value.leaderboardCategory)
                refreshMyStats()
                shouldBumpRevision = true
            }
            if (tables.any { it in setOf("wallets", "transactions", "payment_orders", "payment_reconciliations", "payment_recovery_records") }) {
                walletRepo.refresh()
                paymentRepo.refreshOrders()
                paymentRepo.refreshReconciliations()
                paymentRepo.refreshWalletRestrictions()
                shouldBumpRevision = true
            }
            if ("notifications" in tables) {
                notificationRepo.refresh()
                if (HNCM.isInitialized()) {
                    HNCM.triggerSyncAsync(HNCMSyncTrigger.REALTIME_SIGNAL)
                }
                shouldBumpRevision = true
            }
            if (tables.any { it in setOf("teams", "team_members", "team_invitations", "team_join_requests") }) {
                teamRepo.refresh()
                teamRepo.refreshUserDirectory()
                shouldBumpRevision = true
            }
            if (tables.any { it in setOf("support_tickets", "faqs") }) {
                supportRepo.refresh()
                shouldBumpRevision = true
            }
            if (tables.any { it in setOf("support_channels", "support_kb_rules", "ai_knowledge_articles") }) {
                val boot = aiChatRepo.fetchBootstrap()
                _uiState.update { it.copy(supportBootstrap = boot) }
                shouldBumpRevision = true
            }
            val hasFilterChange = tables.any { it == "ui_filter_groups" || it == "ui_filter_options" }
            if (hasFilterChange) {
                dsuRuntimeManager.refreshFilterCatalog()
                shouldBumpRevision = true
            }
            if (tables.any {
                    it in setOf(
                        "dynamic_ui_configurations", "dynamic_feature_flags", "dynamic_workflows", "legal_pages",
                        "dsu_config_bundles", "dsu_emergency_controls", "dsu_security_policies",
                        "dsu_feature_definitions", "ui_element_configurations", "ui_timer_configurations",
                        "dsu_navigation_items"
                    )
                }
            ) {
                val previousLegalMeta = _uiState.value.dsuConfig.legalPages
                val latestDsu = dsuRepo.fetchLatestConfig()
                _uiState.update { it.copy(dsuConfig = latestDsu) }
                dsuRuntimeManager.refreshBundle(force = true)
                if ("legal_pages" in tables || latestDsu.legalPages != previousLegalMeta) {
                    refreshLegalPage("TERMS_OF_SERVICE")
                    refreshLegalPage("PRIVACY_POLICY")
                }
                shouldBumpRevision = true
            }
            if (shouldBumpRevision) bumpSyncedRevision()
        }
    }

    fun refreshLegalPage(pageType: String) {
        val normalized = pageType.trim().uppercase(Locale.US)
        if (normalized != "TERMS_OF_SERVICE" && normalized != "PRIVACY_POLICY") return

        viewModelScope.launch {
            val currentMap = _legalPageStates.value
            val currentState = currentMap[normalized]
            val cachedPage = dsuRepo.loadCachedLegalPage(normalized)
            val fallbackPage = (currentState as? com.example.ui.screens.LegalUiState.Published)?.page ?: cachedPage

            if (currentState !is com.example.ui.screens.LegalUiState.Published) {
                val seed = if (cachedPage != null) {
                    com.example.ui.screens.LegalUiState.Published(page = cachedPage, isOfflineFallback = false)
                } else {
                    com.example.ui.screens.LegalUiState.Loading
                }
                _legalPageStates.update { it + (normalized to seed) }
            }

            when (val res = legalRepo.fetchPublishedPage(normalized)) {
                is SupabaseResult.Success -> {
                    val page = res.data
                    if (page == null) {
                        // Authoritative backend confirmation: unpublished or empty -> clear active cache
                        dsuRepo.clearActiveCachedLegalPage(normalized)
                        _legalPageStates.update { it + (normalized to com.example.ui.screens.LegalUiState.Empty) }
                    } else {
                        dsuRepo.saveCachedLegalPage(page)
                        _legalPageStates.update {
                            it + (normalized to com.example.ui.screens.LegalUiState.Published(
                                page = page.copy(isFromCache = false),
                                isOfflineFallback = false,
                                syncError = null
                            ))
                        }
                    }
                }
                is SupabaseResult.Failure -> {
                    // Never overwrite valid cached content on failed fetch
                    val nextState = if (fallbackPage != null) {
                        com.example.ui.screens.LegalUiState.Published(
                            page = fallbackPage.copy(isFromCache = true),
                            isOfflineFallback = true,
                            syncError = res.message
                        )
                    } else {
                        com.example.ui.screens.LegalUiState.Error(res.message)
                    }
                    _legalPageStates.update { it + (normalized to nextState) }
                }
            }
        }
    }

    private suspend fun refreshMyStats() {
        val stats = leaderboardRepoImpl.fetchMyStats()
        _uiState.update { state ->
            state.copy(
                profile = state.profile.copy(
                    matchesPlayed = stats.matchesPlayed,
                    tournamentsWon = stats.tournamentsWon,
                    totalEarnings = stats.totalEarnings,
                    currentRank = stats.currentRank,
                    totalPoints = stats.totalPoints,
                    avatarUrl = stats.avatarUrl ?: state.profile.avatarUrl
                )
            )
        }
    }

    fun onAppForegrounded() {
        isAppInForeground = true
        if (!_uiState.value.isAuthenticated) return
        refreshAllData(silent = true)
        startLiveSync()
        if (HNCM.isInitialized()) {
            HNCM.startForegroundSession()
        }
    }

    fun onAppBackgrounded() {
        isAppInForeground = false
        stopLiveSync()
        if (HNCM.isInitialized()) {
            HNCM.stopForegroundSession()
        }
    }

    private fun startLiveSync() {
        if (!_uiState.value.isAuthenticated) return
        realtimeClient.start()
        foregroundPollJob?.cancel()
        foregroundPollJob = viewModelScope.launch {
            while (isActive && isAppInForeground && _uiState.value.isAuthenticated) {
                val intervalMs = if (_uiState.value.isRealtimeConnected) {
                    performanceProfile.foregroundPollIntervalMs * performanceProfile.foregroundPollConnectedMultiplier
                } else {
                    performanceProfile.foregroundPollIntervalMs
                }
                delay(intervalMs)
                // Concurrent safety fallback sync (also catches room_id/room_password publishes)
                coroutineScope {
                    launch { tournamentRepo.refresh() }
                    launch { matchRepo.refresh() }
                    if (!_uiState.value.isRealtimeConnected) {
                        launch { walletRepo.refresh() }
                        launch { notificationRepo.refresh() }
                    }
                }
                if (!_uiState.value.isRealtimeConnected) {
                    bumpSyncedRevision()
                }
            }
        }
    }

    private fun stopLiveSync() {
        foregroundPollJob?.cancel()
        foregroundPollJob = null
        realtimeDebounceJob?.cancel()
        realtimeDebounceJob = null
        realtimeClient.stop()
    }

    fun refreshAllData(silent: Boolean = false) {
        if (!_uiState.value.isAuthenticated) return
        val now = System.currentTimeMillis()
        if (silent && now - lastFullRefreshAtMs < AUTOMATIC_REFRESH_COOLDOWN_MS) return
        lastFullRefreshAtMs = now
        viewModelScope.launch {
            if (!silent) {
                _uiState.update {
                    it.copy(
                        isDataLoading = true,
                        isTournamentsLoading = true,
                        isWalletLoading = true,
                        isLeaderboardLoading = true,
                        isNotificationsLoading = true,
                        isTeamsLoading = true,
                        dataError = null
                    )
                }
            }
            coroutineScope {
                // Core Home/Matches batch: reveal live cards the instant these two finish!
                val tournamentsJob = launch {
                    tournamentRepo.refresh()
                    prefetchGameLogos(tournamentRepo.tournaments.value)
                }
                val matchesJob = launch { matchRepo.refresh() }
                launch {
                    tournamentsJob.join()
                    matchesJob.join()
                    _uiState.update {
                        it.copy(
                            isCoreLoaded = true,
                            isTournamentsLoading = false,
                            dataError = tournamentRepo.error.value ?: matchRepo.error.value ?: it.dataError
                        )
                    }
                }

                // All secondary endpoints run concurrently in parallel (no sequential waterfall!)
                launch {
                    walletRepo.refresh()
                    paymentRepo.loadEntryConfig()
                    paymentRepo.refreshOrders()
                    _uiState.update { it.copy(isWalletLoading = false) }
                }
                launch {
                    leaderboardRepo.refresh(_uiState.value.leaderboardCategory)
                    _uiState.update { it.copy(isLeaderboardLoading = false) }
                }
                launch {
                    notificationRepo.refresh()
                    _uiState.update { it.copy(isNotificationsLoading = false) }
                }
                launch { supportRepo.refresh() }
                launch {
                    teamRepo.refresh()
                    _uiState.update { it.copy(isTeamsLoading = false) }
                }
                launch { teamRepo.refreshUserDirectory() }
                launch { refreshMyStats() }
                launch {
                    prefsSync.fetch()?.let { remotePrefs ->
                        prefsStore.setAppearanceMode(remotePrefs.appearanceMode)
                        prefsStore.updateNotificationPrefs(remotePrefs.notificationPrefs)
                        prefsStore.updateSecurityPrefs(remotePrefs.securityPrefs)
                        _uiState.update { state ->
                            state.copy(
                                appearanceMode = remotePrefs.appearanceMode,
                                notificationPrefs = remotePrefs.notificationPrefs,
                                securityPrefs = remotePrefs.securityPrefs
                            )
                        }
                    }
                }
            }

            val combinedError = listOfNotNull(
                tournamentRepo.error.value,
                matchRepo.error.value,
                walletRepo.error.value,
                teamRepo.error.value
            ).firstOrNull()
            _uiState.update { state ->
                state.copy(
                    isDataLoading = false,
                    isCoreLoaded = true,
                    isTournamentsLoading = false,
                    isWalletLoading = false,
                    isLeaderboardLoading = false,
                    isNotificationsLoading = false,
                    isTeamsLoading = false,
                    dataError = combinedError,
                    liveSyncRevision = state.liveSyncRevision + 1L,
                    lastSyncedAtLabel = currentTimeLabel()
                )
            }
        }
    }

    private fun shouldSkipAutoRefresh(key: String): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastFullRefreshAtMs < AUTOMATIC_REFRESH_COOLDOWN_MS) return true
        val last = routeRefreshTimestamps[key] ?: 0L
        if (now - last < AUTOMATIC_REFRESH_COOLDOWN_MS) return true
        routeRefreshTimestamps[key] = now
        return false
    }

    private fun prefetchGameLogos(tournaments: List<Tournament>) {
        val appCtx = getApplication<Application>()
        val loader = runCatching { Coil.imageLoader(appCtx) }.getOrNull() ?: return
        val decodePx = performanceProfile.imageDecodeSizePx
        val urls = tournaments
            .asSequence()
            .mapNotNull { it.gameLogoUrl?.takeIf { u -> u.isNotBlank() } }
            .distinct()
            .take(performanceProfile.imagePrefetchLimit)
        for (url in urls) {
            if (prefetchedLogoUrls.add(url)) {
                loader.enqueue(
                    ImageRequest.Builder(appCtx)
                        .data(url)
                        .size(decodePx)
                        .precision(coil.size.Precision.INEXACT)
                        .allowHardware(true)
                        .crossfade(false)
                        .build()
                )
            }
        }
    }

    fun refreshTournaments(force: Boolean = false) {
        if (!force && shouldSkipAutoRefresh("tournaments")) return
        viewModelScope.launch {
            _uiState.update { it.copy(isTournamentsLoading = true) }
            coroutineScope {
                launch {
                    tournamentRepo.refresh()
                    prefetchGameLogos(tournamentRepo.tournaments.value)
                }
                launch { matchRepo.refresh() }
            }
            _uiState.update {
                it.copy(
                    isCoreLoaded = true,
                    isTournamentsLoading = false,
                    dataError = tournamentRepo.error.value ?: matchRepo.error.value
                )
            }
            bumpSyncedRevision()
        }
    }

    fun refreshWallet(force: Boolean = false) {
        if (!force && shouldSkipAutoRefresh("wallet")) return
        viewModelScope.launch {
            _uiState.update { it.copy(isWalletLoading = true) }
            coroutineScope {
                launch { walletRepo.refresh() }
                launch { paymentRepo.loadEntryConfig() }
                launch { paymentRepo.loadAuthorizedPaymentApps() }
                launch { paymentRepo.refreshOrders() }
                launch { paymentRepo.refreshReconciliations() }
                launch { paymentRepo.refreshWalletRestrictions() }
            }
            _uiState.update { it.copy(isWalletLoading = false) }
            bumpSyncedRevision()
        }
    }

    fun refreshLeaderboard(force: Boolean = false) {
        if (!force && shouldSkipAutoRefresh("leaderboard")) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLeaderboardLoading = true) }
            coroutineScope {
                launch { leaderboardRepo.refresh(_uiState.value.leaderboardCategory) }
                launch { refreshMyStats() }
            }
            _uiState.update { it.copy(isLeaderboardLoading = false) }
            bumpSyncedRevision()
        }
    }

    fun refreshProfileStats() = viewModelScope.launch { refreshMyStats() }

    fun refreshNotifications(force: Boolean = false) {
        if (!force && shouldSkipAutoRefresh("notifications")) return
        viewModelScope.launch {
            _uiState.update { it.copy(isNotificationsLoading = true) }
            notificationRepo.refresh()
            _uiState.update { it.copy(isNotificationsLoading = false) }
            if (HNCM.isInitialized()) {
                HNCM.triggerSyncAsync(HNCMSyncTrigger.INBOX_REFRESH)
            }
        }
    }

    fun refreshSupport(force: Boolean = false) {
        if (!force && shouldSkipAutoRefresh("support")) return
        viewModelScope.launch { supportRepo.refresh() }
    }

    fun refreshTeams(force: Boolean = false) {
        if (!force && shouldSkipAutoRefresh("teams")) return
        viewModelScope.launch {
            _uiState.update { it.copy(isTeamsLoading = true) }
            coroutineScope {
                launch { teamRepo.refresh() }
                launch { teamRepo.refreshUserDirectory() }
            }
            _uiState.update { it.copy(isTeamsLoading = false) }
        }
    }

    fun refreshDirectory(query: String = "") = viewModelScope.launch { teamRepo.refreshUserDirectory(query) }

    suspend fun fetchTournamentSlots(tournament: Tournament): List<TournamentParticipantSlot> =
        tournamentRepo.fetchSlots(tournament)

    suspend fun fetchTournamentMatches(tournamentId: String): List<TournamentMatch> =
        tournamentRepo.fetchMatches(tournamentId)

    fun setAppearanceMode(mode: AppearanceMode) {
        _uiState.update { it.copy(appearanceMode = mode) }
        viewModelScope.launch {
            prefsStore.setAppearanceMode(mode)
            val s = _uiState.value
            prefsSync.sync(mode, s.notificationPrefs, s.securityPrefs)
        }
    }

    // --- Real Supabase Authentication ---
    fun openEmailAuth() {
        _uiState.update {
            it.copy(
                authStage = AuthStage.EMAIL_ENTRY,
                authWelcomeError = null,
                authEmailError = null,
                otpError = null,
                statusBannerMessage = null
            )
        }
    }

    fun backToAuthWelcome() {
        otpTimerJob?.cancel()
        otpUsed = false
        otpExpiresAtEpochSec = 0L
        _uiState.update {
            it.copy(
                authStage = AuthStage.WELCOME,
                authWelcomeError = null,
                authEmailError = null,
                otpInput = "",
                otpError = null,
                otpResendSeconds = 0,
                statusBannerMessage = null,
                isAuthLoading = false
            )
        }
    }

    fun backToEmailEntry() {
        otpTimerJob?.cancel()
        otpUsed = false
        otpExpiresAtEpochSec = 0L
        _uiState.update {
            it.copy(
                authStage = AuthStage.EMAIL_ENTRY,
                otpInput = "",
                otpError = null,
                otpResendSeconds = 0,
                statusBannerMessage = null,
                isAuthLoading = false
            )
        }
    }

    fun updateAuthEmail(email: String) {
        _uiState.update { it.copy(authEmailInput = email, authEmailError = null, authWelcomeError = null) }
    }

    fun sendEmailOtp(error: String?) {
        if (error != null) {
            _uiState.update { it.copy(authEmailError = error) }
            return
        }
        val email = _uiState.value.authEmailInput.trim().lowercase()
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authEmailError = null, statusBannerMessage = null) }
            when (val res = authRepo.sendEmailOtp(email)) {
                is AuthResult.Success -> {
                    otpUsed = false
                    otpExpiresAtEpochSec = (System.currentTimeMillis() / 1000L) + AuthConstants.OTP_EXPIRY_SECONDS
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            authStage = AuthStage.OTP_ENTRY,
                            otpInput = "",
                            otpError = null,
                            otpAttemptsRemaining = AuthConstants.OTP_MAX_ATTEMPTS,
                            statusBannerMessage = "8-digit verification code sent to $email."
                        )
                    }
                    startOtpCountdown()
                }
                is AuthResult.Failure -> {
                    _uiState.update {
                        it.copy(isAuthLoading = false, authEmailError = res.error.userMessage)
                    }
                }
            }
        }
    }

    fun resendEmailOtp() {
        if (_uiState.value.otpResendSeconds > 0 || _uiState.value.isAuthLoading) return
        val email = _uiState.value.authEmailInput.trim().lowercase()
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, otpError = null) }
            when (val res = authRepo.sendEmailOtp(email)) {
                is AuthResult.Success -> {
                    otpUsed = false
                    otpExpiresAtEpochSec = (System.currentTimeMillis() / 1000L) + AuthConstants.OTP_EXPIRY_SECONDS
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            otpInput = "",
                            otpAttemptsRemaining = AuthConstants.OTP_MAX_ATTEMPTS,
                            statusBannerMessage = "A new 8-digit code has been sent to $email."
                        )
                    }
                    startOtpCountdown()
                }
                is AuthResult.Failure -> {
                    _uiState.update {
                        it.copy(isAuthLoading = false, otpError = res.error.userMessage)
                    }
                }
            }
        }
    }

    private fun startOtpCountdown() {
        otpTimerJob?.cancel()
        otpTimerJob = viewModelScope.launch {
            for (sec in AuthConstants.OTP_RESEND_COOLDOWN_SECONDS downTo 0) {
                _uiState.update { it.copy(otpResendSeconds = sec) }
                if (sec > 0) delay(1000)
            }
        }
    }

    fun updateOtpInput(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(AuthConstants.OTP_LENGTH)
        _uiState.update { it.copy(otpInput = digitsOnly, otpError = null) }
    }

    fun verifyEmailOtp(onAuthenticated: (needsOnboarding: Boolean) -> Unit) {
        val state = _uiState.value
        if (state.isAuthLoading) return
        if (otpUsed) {
            _uiState.update { it.copy(otpError = "This code has already been used. Request a new OTP.") }
            return
        }
        val nowSec = System.currentTimeMillis() / 1000L
        if (otpExpiresAtEpochSec > 0L && nowSec > otpExpiresAtEpochSec) {
            _uiState.update {
                it.copy(otpError = "This verification code has expired. Tap Resend OTP for a new code.")
            }
            return
        }
        if (state.otpAttemptsRemaining <= 0) {
            _uiState.update { it.copy(otpError = "Too many failed attempts. Please resend OTP.") }
            return
        }
        if (state.otpInput.length != AuthConstants.OTP_LENGTH) {
            _uiState.update { it.copy(otpError = "Enter all 8 numeric digits.") }
            return
        }

        val email = state.authEmailInput.trim().lowercase()
        val otp = state.otpInput.trim()

        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, otpError = null) }
            when (val res = authRepo.verifyEmailOtp(email, otp)) {
                is AuthResult.Success -> {
                    otpUsed = true
                    otpTimerJob?.cancel()
                    applyAuthenticatedBundle(res.data, googleNameHint = null, onAuthenticated = onAuthenticated)
                }
                is AuthResult.Failure -> {
                    when (res.error) {
                        is AuthError.ExpiredOtp -> {
                            otpExpiresAtEpochSec = 0L
                            _uiState.update {
                                it.copy(
                                    isAuthLoading = false,
                                    otpError = res.error.userMessage
                                )
                            }
                        }
                        is AuthError.InvalidOtp -> {
                            val left = (state.otpAttemptsRemaining - 1).coerceAtLeast(0)
                            _uiState.update {
                                it.copy(
                                    isAuthLoading = false,
                                    otpAttemptsRemaining = left,
                                    otpError = if (left > 0) {
                                        "Invalid OTP. $left attempts remaining."
                                    } else {
                                        "No attempts remaining. Request a new OTP."
                                    }
                                )
                            }
                        }
                        else -> {
                            _uiState.update {
                                it.copy(
                                    isAuthLoading = false,
                                    otpError = res.error.userMessage
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun signInWithGoogle(
        activity: Activity,
        onAuthenticated: (needsOnboarding: Boolean) -> Unit
    ) {
        if (_uiState.value.isAuthLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authWelcomeError = null) }
            when (val credRes = NativeGoogleSignInHelper.requestIdToken(activity)) {
                is AuthResult.Success -> {
                    val cred = credRes.data
                    when (val authRes = authRepo.signInWithGoogle(cred.idToken, cred.rawNonce, cred.displayName)) {
                        is AuthResult.Success -> {
                            applyAuthenticatedBundle(
                                authRes.data,
                                googleNameHint = cred.displayName,
                                onAuthenticated = onAuthenticated
                            )
                        }
                        is AuthResult.Failure -> {
                            _uiState.update {
                                it.copy(isAuthLoading = false, authWelcomeError = authRes.error.userMessage)
                            }
                        }
                    }
                }
                is AuthResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            authWelcomeError = if (credRes.error is AuthError.Cancelled) null else credRes.error.userMessage
                        )
                    }
                }
            }
        }
    }

    fun handleGoogleActivityMissing() {
        _uiState.update {
            it.copy(
                isAuthLoading = false,
                authWelcomeError = "Unable to open Google account selector. Please restart the app or continue with Email."
            )
        }
    }

    private val deepLinkDeduplicator = DeepLinkDeduplicator()

    fun handleIncomingDeepLink(uri: Uri?) {
        if (uri == null) return
        val dedupKey = DeepLinkParser.canonicalDedupKey(uri)
        if (!deepLinkDeduplicator.shouldHandle(dedupKey)) return
        val parsed = DeepLinkParser.parse(uri) ?: return

        when (parsed) {
            is AppDeepLink.Invalid -> {
                _uiState.update {
                    if (it.isAuthenticated) {
                        it.copy(statusBannerMessage = parsed.reason)
                    } else {
                        it.copy(authWelcomeError = parsed.reason)
                    }
                }
            }
            is AppDeepLink.AuthCallback -> {
                _uiState.update {
                    if (parsed.hasError) {
                        it.copy(authWelcomeError = "Authentication did not complete. Please try signing in again.")
                    } else if (it.isAuthenticated) {
                        it.copy(statusBannerMessage = "You are already signed in.")
                    } else {
                        it.copy(statusBannerMessage = "Finish signing in with Email OTP or Google Sign-In.")
                    }
                }
            }
            is AppDeepLink.EmailVerificationCallback -> {
                _uiState.update {
                    if (it.isAuthenticated) {
                        it.copy(statusBannerMessage = "Your email is verified.")
                    } else {
                        it.copy(statusBannerMessage = "Enter your 8-digit verification code from email to complete sign-in.")
                    }
                }
            }
            is AppDeepLink.PasswordResetCallback -> {
                _uiState.update {
                    if (it.isAuthenticated) {
                        it.copy(statusBannerMessage = "Hyper eSports uses passwordless Email OTP and Google Sign-In.")
                    } else {
                        it.copy(statusBannerMessage = "Hyper eSports uses passwordless Email OTP or Google Sign-In — no password reset is needed.")
                    }
                }
            }
            else -> {
                _uiState.update { state ->
                    val shouldNoteSignIn = parsed.requiresAuth && !state.isAuthenticated
                    state.copy(
                        pendingDeepLink = parsed,
                        statusBannerMessage = if (shouldNoteSignIn) {
                            "Sign in to open the requested link."
                        } else {
                            state.statusBannerMessage
                        }
                    )
                }
            }
        }
    }

    fun consumePendingDeepLink() {
        _uiState.update { it.copy(pendingDeepLink = null) }
    }

    fun setOpenTeamInvitesFromLink(open: Boolean) {
        _uiState.update { it.copy(openTeamInvitesFromLink = open) }
    }

    private suspend fun applyAuthenticatedBundle(
        bundle: AuthenticatedUserBundle,
        googleNameHint: String?,
        onAuthenticated: (needsOnboarding: Boolean) -> Unit
    ) {
        val remoteProfile = bundle.profile.toPlayerProfile()
        val needsOnboarding = bundle.profile.registrationStep in 1..2
        _uiState.update {
            it.copy(
                isAuthLoading = false,
                isAuthenticated = true,
                registrationStep = bundle.profile.registrationStep,
                authWelcomeError = null,
                authEmailError = null,
                otpError = null,
                otpInput = "",
                statusBannerMessage = null,
                onboardingError = null,
                prefillGoogleName = googleNameHint?.takeIf { n -> n.isNotBlank() && remoteProfile.legalName.isBlank() },
                user = User(
                    id = bundle.session.userId,
                    email = bundle.session.email,
                    authProvider = bundle.session.authProvider
                ),
                profile = remoteProfile.copy(team = it.currentTeam?.toLegacyTeam())
            )
        }
        refreshAllData()
        if (HNCM.isInitialized()) {
            HNCM.onAuthSessionReady(HNCMSyncTrigger.FIRST_LAUNCH)
        }
        if (isAppInForeground) startLiveSync()
        onAuthenticated(needsOnboarding)
    }

    // --- Onboarding (persisted to Supabase `public.profiles`) ---
    fun completePersonalStep(legalName: String, username: String, dob: String) {
        if (_uiState.value.isAuthLoading) return
        val cleanName = legalName.trim()
        val cleanUsername = username.trim()
        val cleanDob = dob.trim()
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, onboardingError = null) }
            when (val avail = authRepo.isUsernameAvailable(cleanUsername)) {
                is AuthResult.Failure -> {
                    handleProfileAuthFailure(avail.error, isOnboarding = true)
                    return@launch
                }
                is AuthResult.Success -> {
                    if (!avail.data) {
                        _uiState.update {
                            it.copy(isAuthLoading = false, onboardingError = "Username is already taken.")
                        }
                        return@launch
                    }
                }
            }

            when (val res = authRepo.savePersonalStep(cleanName, cleanUsername, cleanDob)) {
                is AuthResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            onboardingError = null,
                            registrationStep = res.data.registrationStep,
                            profile = res.data.toPlayerProfile(it.profile)
                        )
                    }
                }
                is AuthResult.Failure -> handleProfileAuthFailure(res.error, isOnboarding = true)
            }
        }
    }

    fun completeGameStep(ign: String, uid: String, onDone: () -> Unit) {
        if (_uiState.value.isAuthLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, onboardingError = null) }
            when (val res = authRepo.saveGameStep(ign.trim(), uid.trim())) {
                is AuthResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            onboardingError = null,
                            registrationStep = res.data.registrationStep,
                            profile = res.data.toPlayerProfile(it.profile)
                        )
                    }
                    onDone()
                }
                is AuthResult.Failure -> handleProfileAuthFailure(res.error, isOnboarding = true)
            }
        }
    }

    fun backToPersonalStep() {
        _uiState.update { it.copy(registrationStep = 1, onboardingError = null) }
    }

    private fun handleProfileAuthFailure(error: AuthError, isOnboarding: Boolean) {
        if (error is AuthError.SessionExpired) {
            _uiState.update {
                it.copy(
                    isAuthLoading = false,
                    isAuthenticated = false,
                    registrationStep = 0,
                    user = null,
                    profile = PlayerProfile.empty(),
                    authStage = AuthStage.WELCOME,
                    authWelcomeError = error.userMessage,
                    onboardingError = null
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isAuthLoading = false,
                    onboardingError = if (isOnboarding) error.userMessage else it.onboardingError
                )
            }
        }
    }

    // --- Search & Filtering (strictly enforcing valid tournament combinations) ---
    fun setSearchActive(active: Boolean) {
        _uiState.update { it.copy(isSearchActive = active) }
    }

    fun setHomeFilterId(filterId: String) {
        _uiState.update { it.copy(selectedHomeFilterId = filterId) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(filter = it.filter.copy(query = query)) }
    }

    fun updateFilterGameMode(mode: GameMode?) {
        _uiState.update { state ->
            val currentMatchType = state.filter.matchType
            // Enforce: LW never allows Squad!
            val safeMatchType = if (mode != null && currentMatchType != null &&
                currentMatchType !in mode.supportedMatchTypes()
            ) null else currentMatchType
            // Enforce: 6v6 only valid for CS; 1v1/2v2 valid for CS and LW.
            val safeSpecial = when {
                mode == GameMode.CS -> state.filter.specialFormat
                mode == GameMode.LW && state.filter.specialFormat != SpecialFormat.SIX_VS_SIX -> state.filter.specialFormat
                else -> SpecialFormat.STANDARD
            }
            state.copy(
                filter = state.filter.copy(
                    gameMode = mode,
                    matchType = safeMatchType,
                    specialFormat = safeSpecial
                )
            )
        }
    }

    fun updateFilterMatchType(type: MatchType?) {
        _uiState.update { state ->
            val mode = state.filter.gameMode
            val safeType = if (mode != null && type != null && type !in mode.supportedMatchTypes()) {
                null
            } else type
            state.copy(filter = state.filter.copy(matchType = safeType))
        }
    }

    fun updateFilterSpecialFormat(format: SpecialFormat) {
        _uiState.update { state ->
            val mode = state.filter.gameMode
            val safe = when {
                format == SpecialFormat.STANDARD -> format
                format == SpecialFormat.SIX_VS_SIX && mode == GameMode.CS -> format
                (format == SpecialFormat.ONE_VS_ONE || format == SpecialFormat.TWO_VS_TWO) &&
                    (mode == GameMode.CS || mode == GameMode.LW) -> format
                else -> SpecialFormat.STANDARD
            }
            state.copy(filter = state.filter.copy(specialFormat = safe))
        }
    }

    fun updateFilterMatchRule(rule: MatchRule?) {
        _uiState.update { it.copy(filter = it.filter.copy(matchRule = rule)) }
    }

    fun updateFilterStatus(status: TournamentStatus?) {
        _uiState.update { it.copy(filter = it.filter.copy(status = status)) }
    }

    fun clearFilters() {
        _uiState.update { it.copy(filter = TournamentFilter(query = it.filter.query)) }
    }

    fun clearSearchAndFilters() {
        _uiState.update { it.copy(filter = TournamentFilter(), isSearchActive = false) }
    }

    // --- Tournament Details & Registration ---
    fun getTournamentById(id: String): Tournament? = tournamentRepo.getById(id)

    fun isRegisteredFor(tournamentId: String): Boolean = matchRepo.isRegistered(tournamentId)

    suspend fun registerForTournament(tournamentId: String): RegistrationResult {
        val result = matchRepo.register(tournamentId, _uiState.value.currentTeamId)
        if (result is RegistrationResult.Success) {
            tournamentRepo.refresh()
            walletRepo.refresh()
            notificationRepo.refresh()
        }
        return result
    }

    // --- Wallet (Real Pending Requests via Supabase RPC) ---
    suspend fun requestDeposit(amount: Int, paymentReference: String): Result<String> {
        val res = walletRepo.requestDeposit(amount, paymentReference)
        if (res.isSuccess) notificationRepo.refresh()
        return res
    }

    suspend fun requestWithdrawal(amount: Int, payoutNote: String): Result<String> {
        if (_uiState.value.isWithdrawalBusy) {
            return Result.failure(IllegalStateException("A withdrawal request is already being submitted."))
        }
        _uiState.update { it.copy(isWithdrawalBusy = true) }
        val res = try {
            walletRepo.requestWithdrawal(amount, payoutNote)
        } finally {
            _uiState.update { it.copy(isWithdrawalBusy = false) }
        }
        if (res.isSuccess) {
            val refOrMsg = res.getOrNull().orEmpty().ifBlank { "wd_${System.currentTimeMillis()}" }
            remindersEngine.onWithdrawalSubmitted(
                referenceOrTxId = refOrMsg,
                amount = amount,
                walletAlertsEnabled = _uiState.value.notificationPrefs.walletAlerts
            )
            notificationRepo.refresh()
        }
        return res
    }

    private val evidenceProcessingLock = java.util.concurrent.atomic.AtomicBoolean(false)

    // --- H-SPVRS Payment Orders (Single Session / No Restart) & Android Sharesheet Evidence ---
    suspend fun createPaymentOrder(amount: Int): Result<PaymentOrder> {
        _uiState.update { it.copy(isPaymentBusy = true) }
        val res = paymentRepo.createOrder(amount)
        _uiState.update { it.copy(isPaymentBusy = false) }
        res.onSuccess { order ->
            prefsStore.saveActivePaymentLink(order.id, order.activeAttemptId)
        }
        return res
    }

    fun openPaymentOrder(order: PaymentOrder) {
        paymentRepo.selectActiveOrder(order)
        viewModelScope.launch {
            prefsStore.saveActivePaymentLink(order.id, order.activeAttemptId)
        }
    }

    fun fetchOrderDetails(orderId: String) {
        if (orderId.isBlank()) return
        viewModelScope.launch {
            paymentRepo.fetchOrderDetails(orderId)
        }
    }

    fun markOrderExpiredLocally(orderId: String) {
        paymentRepo.markOrderExpiredLocally(orderId)
    }

    fun recordUpiSelection(attemptId: String, packageName: String) {
        viewModelScope.launch {
            paymentRepo.recordSelectedUpiApp(attemptId, packageName)
        }
    }

    suspend fun submitPaymentEvidence(
        order: PaymentOrder,
        route: PaymentEvidenceRoute,
        evidenceItem: IncomingEvidenceItem? = null,
        textPayload: String? = null,
        userUtr: String? = null,
        userMessage: String? = null,
        preliminaryAnalysis: HspvrsPipelineResult? = null
    ): Result<EvidenceSubmissionResult> {
        if (!evidenceProcessingLock.compareAndSet(false, true)) {
            return Result.failure(IllegalStateException("Receipt verification is already in progress."))
        }
        _uiState.update {
            it.copy(
                isPaymentBusy = true,
                evidenceProcessingState = EvidenceProcessingState.Processing(
                    stageLabel = "Submitting evidence for verification…",
                    orderCode = order.orderCode,
                    attemptCode = order.activeAttemptCode
                )
            )
        }
        val res = try {
            paymentRepo.submitEvidence(
                order = order,
                route = route,
                evidenceItem = evidenceItem,
                textPayload = textPayload,
                userUtr = userUtr,
                userMessage = userMessage,
                preliminaryAnalysis = preliminaryAnalysis
            )
        } finally {
            evidenceProcessingLock.set(false)
            _uiState.update {
                it.copy(
                    isPaymentBusy = false,
                    evidenceProcessingState = EvidenceProcessingState.Idle
                )
            }
        }
        if (res.isSuccess) {
            notificationRepo.refresh()
            if (route == PaymentEvidenceRoute.SHARE_RECEIPT ||
                (route == PaymentEvidenceRoute.AI_ASSISTED_GALLERY && _uiState.value.incomingShareDraft != null)
            ) {
                _uiState.update { it.copy(incomingShareDraft = null, preselectedShareOrderId = null) }
            }
            val finalStatus = res.getOrNull()?.status
            if (finalStatus == PaymentOrderStatus.CREDITED || finalStatus == PaymentOrderStatus.REJECTED) {
                prefsStore.saveActivePaymentLink(null, null)
            }
        }
        return res
    }

    @Volatile
    private var lastShareFingerprint: String? = null
    @Volatile
    private var lastShareAtMs: Long = 0L

    /**
     * Unified evidence processing pipeline for Gallery-selected screenshots on active orders.
     * Reuses the exact same adaptive image compressor, magic-byte validator, and two-pass
     * Google ML Kit extraction pipeline as Android Sharesheet ingestion.
     */
    suspend fun processGalleryEvidenceForOrder(
        order: PaymentOrder,
        uri: Uri
    ): Result<IncomingShareDraft> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!order.status.canSubmitGalleryEvidence || order.isExpiredLocally()) {
            return@withContext Result.failure(
                IllegalStateException("Payment Session Expired. Gallery uploads are only available for active orders or via Friday Support Assistant.")
            )
        }
        if (!evidenceProcessingLock.compareAndSet(false, true)) {
            return@withContext Result.failure(
                IllegalStateException("Receipt processing is already in progress.")
            )
        }
        try {
            _uiState.update {
                it.copy(
                    evidenceProcessingState = EvidenceProcessingState.Processing(
                        stageLabel = "Optimizing screenshot…",
                        orderCode = order.orderCode,
                        attemptCode = order.activeAttemptCode
                    )
                )
            }
            val appCtx = getApplication<Application>()
            val ingested = when (
                val res = PaymentEvidenceStorage.ingestFromUri(
                    context = appCtx,
                    uri = uri,
                    maxBytes = PaymentEvidenceStorage.MAX_PAYMENT_EVIDENCE_BYTES,
                    allowedMimes = PaymentEvidenceStorage.PAYMENT_ALLOWED_MIMES
                )
            ) {
                is EvidenceValidationResult.Valid -> res.item
                is EvidenceValidationResult.Invalid -> {
                    return@withContext Result.failure(IllegalArgumentException(res.reason))
                }
            }

            _uiState.update {
                it.copy(
                    evidenceProcessingState = EvidenceProcessingState.Processing(
                        stageLabel = "Extracting receipt details…",
                        orderCode = order.orderCode,
                        attemptCode = order.activeAttemptCode
                    )
                )
            }

            val sourceResult = com.example.data.payment.hspvrs.PaymentSourceResult(
                state = com.example.data.payment.hspvrs.SourceVerificationState.SOURCE_UNVERIFIED,
                matchedAppName = "Gallery Screenshot",
                reason = "Screenshot selected from Gallery. Submitted payments always go through manual admin verification."
            )
            val knownUsedUtrs = _uiState.value.paymentOrders
                .flatMap { it.evidence }
                .mapNotNull { it.userUtr }
                .toSet()

            val pipeline = PaymentVerificationCoordinator().analyzeEvidenceAsync(
                source = sourceResult,
                localFilePath = ingested.localPath,
                mimeType = ingested.mimeType,
                sha256Hex = ingested.sha256Hex,
                sharedTextPayload = null,
                targetOrder = order,
                knownUsedUtrs = knownUsedUtrs,
                ocrFilePath = ingested.ocrSourcePath ?: ingested.localPath
            )

            val utrHint = pipeline.extracted.bestReference
            Result.success(
                IncomingShareDraft(
                    items = listOf(ingested),
                    textPayload = null,
                    extractedUtrHint = utrHint,
                    extractedAmountHint = pipeline.extracted.amount.value,
                    extractedStatusHint = pipeline.extracted.paymentStatus.value?.name,
                    sourceResult = sourceResult,
                    preliminaryAnalysis = pipeline
                )
            )
        } finally {
            evidenceProcessingLock.set(false)
            _uiState.update { it.copy(evidenceProcessingState = EvidenceProcessingState.Idle) }
        }
    }

    fun handleIncomingShareIntent(intent: Intent?, referrerUri: Uri? = null) {
        if (intent == null) return
        val action = intent.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        val appCtx = getApplication<Application>()
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
        val uris = buildList {
            if (action == Intent.ACTION_SEND) {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (single != null) {
                    add(single)
                } else {
                    val clipUri = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    if (clipUri != null) add(clipUri)
                }
            } else {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (!list.isNullOrEmpty()) {
                    addAll(list.take(3))
                } else {
                    val clip = intent.clipData
                    if (clip != null) {
                        for (i in 0 until clip.itemCount.coerceAtMost(3)) {
                            clip.getItemAt(i)?.uri?.let { add(it) }
                        }
                    }
                }
            }
        }
        if (uris.isEmpty() && sharedText == null) return

        // Guard against duplicate share intent replay (e.g. configuration change or rapid double-send)
        val fingerprint = "${action}|${uris.joinToString(",")}|${sharedText.orEmpty().take(120)}"
        val nowMs = System.currentTimeMillis()
        if (_uiState.value.incomingShareDraft != null &&
            fingerprint == lastShareFingerprint &&
            (nowMs - lastShareAtMs) < 3_000L
        ) {
            return
        }
        if (!evidenceProcessingLock.compareAndSet(false, true)) return
        lastShareFingerprint = fingerprint
        lastShareAtMs = nowMs

        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                _uiState.update {
                    it.copy(
                        evidenceProcessingState = EvidenceProcessingState.Processing(
                            stageLabel = "Linking to active payment order…"
                        )
                    )
                }

                // Survive process death: rehydrate persisted active order/attempt link from Room cache
                var activeOrder = _uiState.value.activePaymentOrder
                    ?.takeIf { it.status.canSubmitShareEvidence }
                if (activeOrder == null) {
                    val (persistedOrderId, _) = prefsStore.getActivePaymentLink()
                    if (!persistedOrderId.isNullOrBlank()) {
                        activeOrder = paymentRepo.hydrateActiveOrderFromCache(persistedOrderId)
                            ?.takeIf { it.status.canSubmitShareEvidence }
                    }
                }

                _uiState.update {
                    it.copy(
                        evidenceProcessingState = EvidenceProcessingState.Processing(
                            stageLabel = "Processing receipt image…",
                            orderCode = activeOrder?.orderCode,
                            attemptCode = activeOrder?.activeAttemptCode
                        )
                    )
                }

                val validItems = mutableListOf<IncomingEvidenceItem>()
                var firstError: String? = null
                for (uri in uris) {
                    when (
                        val res = PaymentEvidenceStorage.ingestFromUri(
                            context = appCtx,
                            uri = uri,
                            maxBytes = PaymentEvidenceStorage.MAX_PAYMENT_EVIDENCE_BYTES,
                            allowedMimes = PaymentEvidenceStorage.PAYMENT_ALLOWED_MIMES
                        )
                    ) {
                        is EvidenceValidationResult.Valid -> validItems.add(res.item)
                        is EvidenceValidationResult.Invalid -> if (firstError == null) firstError = res.reason
                    }
                }

                val registry = _uiState.value.authorizedPaymentApps
                val expectedPkg = activeOrder?.effectiveLastUpiPackage

                val sourceResult = PaymentSourceDetector.detectSource(
                    context = appCtx,
                    referrerUri = referrerUri,
                    registry = registry,
                    expectedUpiPackage = expectedPkg
                )

                _uiState.update {
                    it.copy(
                        evidenceProcessingState = EvidenceProcessingState.Processing(
                            stageLabel = "Extracting receipt details…",
                            orderCode = activeOrder?.orderCode,
                            attemptCode = activeOrder?.activeAttemptCode
                        )
                    )
                }

                val knownUsedUtrs = _uiState.value.paymentOrders
                    .flatMap { it.evidence }
                    .mapNotNull { it.userUtr }
                    .toSet()
                val primary = validItems.firstOrNull()
                val pipeline = PaymentVerificationCoordinator().analyzeEvidenceAsync(
                    source = sourceResult,
                    localFilePath = primary?.localPath,
                    mimeType = primary?.mimeType,
                    sha256Hex = primary?.sha256Hex,
                    sharedTextPayload = sharedText,
                    targetOrder = activeOrder,
                    knownUsedUtrs = knownUsedUtrs,
                    ocrFilePath = primary?.ocrSourcePath ?: primary?.localPath
                )

                val utrHint = pipeline.extracted.bestReference ?: sharedText?.let { UpiUriBuilder.extractUtrHint(it) }
                val draft = IncomingShareDraft(
                    items = validItems,
                    textPayload = sharedText,
                    extractedUtrHint = utrHint,
                    extractedAmountHint = pipeline.extracted.amount.value,
                    extractedStatusHint = pipeline.extracted.paymentStatus.value?.name,
                    sourceResult = sourceResult,
                    preliminaryAnalysis = pipeline,
                    rejectedReason = firstError
                )
                val preselectId = activeOrder?.id
                _uiState.update {
                    it.copy(
                        incomingShareDraft = draft,
                        preselectedShareOrderId = preselectId
                    )
                }
                if (_uiState.value.isAuthenticated) {
                    paymentRepo.refreshOrders()
                    paymentRepo.loadAuthorizedPaymentApps()
                }
            } finally {
                evidenceProcessingLock.set(false)
                _uiState.update { it.copy(evidenceProcessingState = EvidenceProcessingState.Idle) }
            }
        }
    }

    fun dismissIncomingShare() {
        val current = _uiState.value.incomingShareDraft
        current?.items?.forEach { PaymentEvidenceStorage.cleanupItem(it) }
        lastShareFingerprint = null
        _uiState.update { it.copy(incomingShareDraft = null, preselectedShareOrderId = null) }
    }

    fun setPendingSupportOrderId(orderId: String?) {
        _uiState.update { it.copy(pendingSupportOrderId = orderId) }
    }

    fun setMatchesFilter(filter: MatchesFilter) {
        _uiState.update { it.copy(selectedMatchesFilter = filter) }
    }

    fun setTransactionFilter(type: TransactionType?) {
        _uiState.update { it.copy(selectedTransactionFilter = type) }
    }

    // --- Leaderboard (Single Combined Overall Top 100) ---
    fun setLeaderboardCategory(@Suppress("UNUSED_PARAMETER") category: LeaderboardCategory) {
        _uiState.update { it.copy(leaderboardCategory = LeaderboardCategory.OVERALL) }
        viewModelScope.launch { leaderboardRepo.refresh(LeaderboardCategory.OVERALL) }
    }

    fun getLeaderboardEntries(@Suppress("UNUSED_PARAMETER") category: LeaderboardCategory): List<LeaderboardEntry> =
        _uiState.value.leaderboardEntries[LeaderboardCategory.OVERALL].orEmpty()

    // --- Notifications ---
    fun markNotificationRead(id: String) {
        viewModelScope.launch {
            notificationRepo.markRead(id)
            if (HNCM.isInitialized()) {
                HNCM.markAsRead(id)
            }
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            val unreadIds = _uiState.value.notifications.filter { !it.isRead }.map { it.id }
            notificationRepo.markAllRead()
            if (HNCM.isInitialized()) {
                unreadIds.forEach { HNCM.markAsRead(it) }
            }
        }
    }

    // --- Profile & Settings ---
    fun updateProfileDetails(
        legalName: String,
        username: String,
        dob: String,
        ign: String,
        uid: String,
        onComplete: (String?) -> Unit
    ) {
        val cleanName = legalName.trim()
        val cleanUsername = username.trim()
        val cleanDob = dob.trim()
        val cleanIgn = ign.trim()
        val cleanUid = uid.trim()
        val currentUsername = _uiState.value.profile.username

        viewModelScope.launch {
            if (!cleanUsername.equals(currentUsername, ignoreCase = true)) {
                when (val avail = authRepo.isUsernameAvailable(cleanUsername)) {
                    is AuthResult.Failure -> {
                        if (avail.error is AuthError.SessionExpired) {
                            handleProfileAuthFailure(avail.error, isOnboarding = false)
                        }
                        onComplete(avail.error.userMessage)
                        return@launch
                    }
                    is AuthResult.Success -> {
                        if (!avail.data) {
                            onComplete("Username is already taken.")
                            return@launch
                        }
                    }
                }
            }

            when (val res = authRepo.updateFullProfile(cleanName, cleanUsername, cleanDob, cleanIgn, cleanUid)) {
                is AuthResult.Success -> {
                    _uiState.update { it.copy(profile = res.data.toPlayerProfile(it.profile)) }
                    onComplete(null)
                }
                is AuthResult.Failure -> {
                    if (res.error is AuthError.SessionExpired) {
                        handleProfileAuthFailure(res.error, isOnboarding = false)
                    }
                    onComplete(res.error.userMessage)
                }
            }
        }
    }

    fun updateNotificationPrefs(prefs: NotificationPreferences) {
        viewModelScope.launch {
            prefsStore.updateNotificationPrefs(prefs)
            val s = _uiState.value
            prefsSync.sync(s.appearanceMode, prefs, s.securityPrefs)
            remindersEngine.syncTournamentReminders(
                tournaments = s.tournaments,
                registrations = s.registrations,
                matchRemindersEnabled = prefs.matchReminders
            )
            if (HNCM.isInitialized()) {
                HNCM.updateNotificationPreferences(
                    HNCMNotificationPreferences(
                        cloudNotificationsEnabled = prefs.cloudAnnouncements,
                        matchReminders = prefs.matchReminders,
                        roomCredentials = prefs.roomCredentials,
                        walletAlerts = prefs.walletAlerts,
                        teamInvites = prefs.teamInvites,
                        cloudAnnouncements = prefs.cloudAnnouncements
                    )
                )
            }
        }
    }

    suspend fun shouldPromptNotificationPermission(): Boolean =
        !prefsStore.hasPromptedNotificationPermission()

    fun markNotificationPermissionPrompted() {
        viewModelScope.launch { prefsStore.markNotificationPermissionPrompted() }
    }

    fun updateSecurityPrefs(prefs: SecurityPreferences) {
        viewModelScope.launch {
            prefsStore.updateSecurityPrefs(prefs)
            val s = _uiState.value
            prefsSync.sync(s.appearanceMode, s.notificationPrefs, prefs)
        }
    }

    // --- Team Management (Supabase Transactional RPCs) ---
    fun validateTeamCode(rawCode: String): String? = teamRepo.validateTeamCode(rawCode)

    fun validateTeamName(name: String, excludeTeamId: String? = null): String? =
        teamRepo.validateTeamName(name, excludeTeamId)

    suspend fun findTeamByCode(rawCode: String): ManagedTeam? = teamRepo.findByCode(rawCode)

    fun findTeamById(id: String): ManagedTeam? = teamRepo.findById(id)

    fun hasPendingJoinRequestFor(teamId: String): Boolean {
        val user = _uiState.value.profile.username
        return _uiState.value.teamJoinRequests.any {
            it.teamId == teamId &&
                it.applicantUsername.equals(user, ignoreCase = true) &&
                it.status == JoinRequestStatus.PENDING
        }
    }

    suspend fun createTeam(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult {
        val resolvedLogo = resolveTeamLogoUrl(logoUri)
            .getOrElse { return TeamOperationResult.Failure(it.message ?: "Failed to upload team logo.") }
        return teamRepo.createTeam(
            name = name,
            description = description,
            logoUri = resolvedLogo,
            visibility = visibility,
            requiresApproval = requiresApproval
        )
    }

    suspend fun joinOrRequestTeam(teamId: String): TeamOperationResult =
        teamRepo.joinOrRequestTeam(teamId)

    suspend fun inviteTeamMember(username: String): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        return teamRepo.inviteMember(teamId, username)
    }

    suspend fun respondToTeamInvitation(invitationId: String, accept: Boolean): TeamOperationResult =
        teamRepo.respondToInvitation(invitationId, accept)

    suspend fun respondToTeamJoinRequest(requestId: String, accept: Boolean): TeamOperationResult =
        teamRepo.respondToJoinRequest(requestId, accept)

    suspend fun removeTeamMember(targetUsername: String): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        return teamRepo.removeMember(teamId, targetUsername)
    }

    suspend fun transferTeamLeadership(newLeaderUsername: String): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        return teamRepo.transferLeadership(teamId, newLeaderUsername)
    }

    suspend fun leaveCurrentTeam(): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        return teamRepo.leaveTeam(teamId)
    }

    suspend fun disbandCurrentTeam(): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        return teamRepo.disbandTeam(teamId)
    }

    suspend fun updateCurrentTeamInfo(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        val resolvedLogo = resolveTeamLogoUrl(logoUri)
            .getOrElse { return TeamOperationResult.Failure(it.message ?: "Failed to upload team logo.") }
        return teamRepo.updateTeamInfo(
            teamId = teamId,
            name = name,
            description = description,
            logoUri = resolvedLogo,
            visibility = visibility,
            requiresApproval = requiresApproval
        )
    }

    private suspend fun resolveTeamLogoUrl(rawLogoUri: String?): Result<String?> {
        val trimmed = rawLogoUri?.trim()?.takeIf { it.isNotEmpty() } ?: return Result.success(null)
        if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            return Result.success(trimmed)
        }
        val userId = currentUserIdProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Result.failure(IllegalStateException("Please sign in to upload a team logo."))
        val supabaseTeamRepo = teamRepo as? SupabaseTeamRepository
            ?: return Result.failure(IllegalStateException("Team logo upload is unavailable."))

        val payload = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(trimmed)
                val resolver = getApplication<Application>().contentResolver
                val rawMime = resolver.getType(uri)?.lowercase(Locale.US)
                val mimeType = when (rawMime) {
                    "image/jpg", "image/jpeg" -> "image/jpeg"
                    "image/png" -> "image/png"
                    "image/webp" -> "image/webp"
                    null -> when {
                        trimmed.endsWith(".png", ignoreCase = true) -> "image/png"
                        trimmed.endsWith(".webp", ignoreCase = true) -> "image/webp"
                        else -> "image/jpeg"
                    }
                    else -> throw IllegalArgumentException("Use a JPG, PNG, or WEBP image.")
                }
                val stream = resolver.openInputStream(uri)
                    ?: throw IllegalStateException("Could not read the selected image.")
                val maxAllowed = MAX_TEAM_LOGO_BYTES.toInt()
                val bytes = stream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxAllowed) {
                            throw IllegalArgumentException("Image must be 100 KB or smaller.")
                        }
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
                if (bytes.isEmpty()) {
                    throw IllegalStateException("Selected image is empty.")
                }
                bytes to mimeType
            }
        }.getOrElse { return Result.failure(it) }

        return when (val uploadRes = supabaseTeamRepo.uploadTeamLogo(userId, payload.first, payload.second)) {
            is SupabaseResult.Success -> Result.success(uploadRes.data)
            is SupabaseResult.Failure -> Result.failure(IllegalStateException(uploadRes.message))
        }
    }

    // --- Support ---
    suspend fun submitSupportTicket(subject: String, category: String, message: String): Result<SupportTicket> =
        supportRepo.submitTicket(subject, category, message)

    // --- Support Assistant Chat (Backend keyword & help-text-line matching, ZERO real AI API) ---
    fun openAiSupportChat(orderId: String? = null) {
        if (!_uiState.value.isAuthenticated) return
        if (orderId != null) {
            _uiState.update { it.copy(pendingSupportOrderId = orderId) }
        }
        val alreadyLoaded = _uiState.value.aiChatSessionLoaded
        viewModelScope.launch {
            if (!alreadyLoaded) {
                _uiState.update { it.copy(isAiChatLoading = true) }
            }
            coroutineScope {
                if (!alreadyLoaded) {
                    launch {
                        val loaded = aiChatRepo.loadOrCreateActiveSession()
                        _uiState.update {
                            it.copy(
                                aiChatSession = loaded.session,
                                aiChatMessages = loaded.messages,
                                aiChatUsingLocalCache = loaded.usingLocalFallback,
                                isAiChatLoading = false,
                                aiChatSessionLoaded = true
                            )
                        }
                    }
                }
                launch {
                    val boot = aiChatRepo.fetchBootstrap()
                    _uiState.update { it.copy(supportBootstrap = boot) }
                }
                launch {
                    val latestDsu = dsuRepo.fetchLatestConfig()
                    _uiState.update { it.copy(dsuConfig = latestDsu) }
                }
                launch {
                    paymentRepo.refreshOrders()
                }
            }
        }
    }

    fun updateAiChatDraft(text: String) {
        _uiState.update { it.copy(aiChatDraft = text) }
    }

    fun saveAiChatScrollPosition(index: Int, offset: Int) {
        _uiState.update {
            it.copy(
                aiChatScrollIndex = index.coerceAtLeast(0),
                aiChatScrollOffset = offset.coerceAtLeast(0)
            )
        }
    }

    suspend fun updatePasswordViaDsu(newPassword: String): Result<Unit> =
        dsuRepo.updatePasswordDirect(newPassword)

    suspend fun joinTournamentFromDsu(matchId: String): Result<String> {
        return when (val res = registerForTournament(matchId)) {
            is RegistrationResult.Success -> Result.success("Joined match! Slot #${res.registration.slotNumber} reserved.")
            is RegistrationResult.Failure -> Result.failure(IllegalStateException(res.reason))
        }
    }

    fun sendAiSupportMessage(rawText: String, attachment: IncomingEvidenceItem? = null) {
        val text = rawText.trim()
        if ((text.isEmpty() && attachment == null) || _uiState.value.aiTypingPhase != AiTypingPhase.IDLE) return

        aiReplyJob?.cancel()
        aiReplyJob = viewModelScope.launch {
            val currentSession = _uiState.value.aiChatSession
            val tempUserId = "local-user-${System.currentTimeMillis()}"
            val nowLabel = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

            _uiState.update { state ->
                state.copy(
                    aiChatMessages = state.aiChatMessages + AiChatMessage(
                        id = tempUserId,
                        sessionId = currentSession?.id.orEmpty(),
                        role = AiChatRole.USER,
                        content = text.ifBlank { "Attached screenshot" },
                        source = AiResponseSource.SYSTEM,
                        createdAt = nowLabel,
                        attachmentLabel = attachment?.displayName
                    ),
                    aiTypingPhase = AiTypingPhase.THINKING
                )
            }

            val matchRes = aiChatRepo.matchAssistant(
                sessionId = currentSession?.id,
                query = text.ifBlank { "Attached screenshot" },
                orderId = _uiState.value.pendingSupportOrderId,
                attachment = attachment
            )

            attachment?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }

            matchRes.fold(
                onSuccess = { matched ->
                    val reply = matched.reply
                    val fullText = reply.text.ifBlank { "How else can I assist you?" }
                    val tempAssistantId = "streaming-${System.currentTimeMillis()}"

                    _uiState.update { state ->
                        state.copy(
                            aiChatSession = state.aiChatSession?.copy(id = matched.sessionId)
                                ?: AiChatSession(
                                    id = matched.sessionId,
                                    userId = state.user?.id.orEmpty(),
                                    title = "Support Assistant"
                                ),
                            aiTypingPhase = AiTypingPhase.TYPING,
                            aiChatMessages = state.aiChatMessages.map { msg ->
                                if (msg.id == tempUserId) msg.copy(id = matched.userMessageId, sessionId = matched.sessionId)
                                else msg
                            } + AiChatMessage(
                                id = tempAssistantId,
                                sessionId = matched.sessionId,
                                role = AiChatRole.ASSISTANT,
                                content = "",
                                source = reply.source,
                                isStreaming = true,
                                matchedTopic = reply.matchedTopic,
                                matchedKeywords = reply.matchedKeywords,
                                triggerFormType = reply.triggerFormType,
                                actionCards = reply.actionCards,
                                detectedLanguage = reply.detectedLanguage,
                                dsuEnvelope = reply.dsuEnvelope
                            )
                        )
                    }

                    val chunkSize = performanceProfile.typingChunkSize.coerceAtLeast(1)
                    val stepDelay = performanceProfile.typingStepDelayMs.coerceAtLeast(10L)
                    var cursor = 0
                    while (cursor < fullText.length) {
                        cursor = (cursor + chunkSize).coerceAtMost(fullText.length)
                        val partial = fullText.substring(0, cursor)
                        _uiState.update { state ->
                            state.copy(
                                aiChatMessages = state.aiChatMessages.map { msg ->
                                    if (msg.id == tempAssistantId) msg.copy(content = partial) else msg
                                }
                            )
                        }
                        if (cursor < fullText.length) delay(stepDelay)
                    }

                    _uiState.update { state ->
                        state.copy(
                            aiTypingPhase = AiTypingPhase.IDLE,
                            aiQuickSuggestions = reply.quickSuggestions,
                            aiChatUsingLocalCache = false,
                            aiChatMessages = state.aiChatMessages.map { msg ->
                                if (msg.id == tempAssistantId) {
                                    msg.copy(
                                        id = matched.assistantMessageId,
                                        content = fullText,
                                        isStreaming = false,
                                        createdAt = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()),
                                        triggerFormType = reply.triggerFormType,
                                        actionCards = reply.actionCards,
                                        detectedLanguage = reply.detectedLanguage,
                                        dsuEnvelope = reply.dsuEnvelope
                                    )
                                } else msg
                            }
                        )
                    }
                },
                onFailure = { err ->
                    val errMsg = AiChatMessage(
                        id = "err-${System.currentTimeMillis()}",
                        sessionId = currentSession?.id.orEmpty(),
                        role = AiChatRole.ASSISTANT,
                        content = err.message ?: "Unable to reach Support Assistant right now. Please check your internet connection and try again.",
                        source = AiResponseSource.SYSTEM,
                        createdAt = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                    )
                    _uiState.update { state ->
                        state.copy(
                            aiTypingPhase = AiTypingPhase.IDLE,
                            aiChatUsingLocalCache = true,
                            aiChatMessages = state.aiChatMessages + errMsg
                        )
                    }
                }
            )
        }
    }

    suspend fun submitBugReport(
        title: String,
        description: String,
        steps: String?,
        attachment: IncomingEvidenceItem?
    ): Result<String> {
        var uploadedPath: String? = null
        if (attachment != null) {
            val uploadRes = aiChatRepo.uploadSupportImage(attachment)
            uploadedPath = uploadRes.getOrElse { return Result.failure(it) }
        }
        val appCtx = getApplication<Application>()
        val versionName = runCatching {
            appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "1.0.0" }
        val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})"
        val res = aiChatRepo.submitBugReport(
            title = title,
            description = description,
            steps = steps,
            deviceInfo = deviceInfo,
            appVersion = versionName,
            attachmentPath = uploadedPath
        )
        attachment?.let { PaymentEvidenceStorage.deleteFile(it.localPath) }
        return res
    }

    fun markSupportFormSubmitted(messageId: String) {
        _uiState.update { state ->
            state.copy(
                aiChatMessages = state.aiChatMessages.map { msg ->
                    if (msg.id == messageId) msg.copy(isFormSubmitted = true) else msg
                }
            )
        }
    }

    fun submitAiFeedback(messageId: String, rating: Int) {
        if (rating != -1 && rating != 1) return
        val previous = _uiState.value.aiChatMessages.firstOrNull { it.id == messageId }?.feedbackRating ?: 0
        if (previous == rating) return
        // Optimistic UI update, revert if backend call fails
        _uiState.update { state ->
            state.copy(
                aiChatMessages = state.aiChatMessages.map { msg ->
                    if (msg.id == messageId) msg.copy(feedbackRating = rating) else msg
                }
            )
        }
        viewModelScope.launch {
            aiChatRepo.submitFeedback(messageId, rating).onFailure {
                _uiState.update { state ->
                    state.copy(
                        aiChatMessages = state.aiChatMessages.map { msg ->
                            if (msg.id == messageId) msg.copy(feedbackRating = previous) else msg
                        }
                    )
                }
            }
        }
    }

    fun clearAiSupportChat() {
        aiReplyJob?.cancel()
        aiReplyJob = null
        val currentSessionId = _uiState.value.aiChatSession?.id
        viewModelScope.launch {
            _uiState.update { it.copy(isAiChatLoading = true, aiTypingPhase = AiTypingPhase.IDLE) }
            val fresh = aiChatRepo.clearAndStartNewSession(currentSessionId)
            _uiState.update {
                it.copy(
                    aiChatSession = fresh.session,
                    aiChatMessages = fresh.messages,
                    aiQuickSuggestions = emptyList(),
                    aiChatUsingLocalCache = fresh.usingLocalFallback,
                    isAiChatLoading = false,
                    aiChatDraft = "",
                    aiChatScrollIndex = 0,
                    aiChatScrollOffset = 0,
                    aiChatSessionLoaded = true
                )
            }
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    suspend fun requestAccountDeletion(
        reason: String? = null,
        onDeleted: () -> Unit
    ): Result<String> {
        return when (val res = authRepo.requestAccountDeletion(reason)) {
            is AuthResult.Success -> {
                logout(onDeleted)
                Result.success(res.data)
            }
            is AuthResult.Failure -> {
                if (res.error is AuthError.SessionExpired) {
                    logout(onDeleted)
                }
                Result.failure(IllegalStateException(res.error.userMessage))
            }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        otpTimerJob?.cancel()
        aiReplyJob?.cancel()
        aiReplyJob = null
        otpUsed = false
        otpExpiresAtEpochSec = 0L
        stopLiveSync()
        synchronized(pendingChangedTables) { pendingChangedTables.clear() }
        viewModelScope.launch {
            authRepo.signOut()
            if (HNCM.isInitialized()) {
                runCatching { HNCM.onUserSignedOut() }
            }
            runCatching { remindersEngine.onLogout() }
            tournamentRepo.clear()
            matchRepo.clear()
            walletRepo.clear()
            leaderboardRepo.clear()
            notificationRepo.clear()
            supportRepo.clear()
            aiChatRepo.clearLocalCache()
            paymentRepo.clearForLogout()
            teamRepo.clear()
            lastFullRefreshAtMs = 0L
            routeRefreshTimestamps.clear()
            _uiState.update {
                it.copy(
                    isAuthenticated = false,
                    registrationStep = 0,
                    user = null,
                    profile = PlayerProfile.empty(),
                    authStage = AuthStage.WELCOME,
                    authWelcomeError = null,
                    authEmailInput = "",
                    otpInput = "",
                    otpError = null,
                    otpResendSeconds = 0,
                    otpAttemptsRemaining = AuthConstants.OTP_MAX_ATTEMPTS,
                    authEmailError = null,
                    onboardingError = null,
                    prefillGoogleName = null,
                    statusBannerMessage = null,
                    dataError = null,
                    isDataLoading = false,
                    isCoreLoaded = false,
                    isTournamentsLoading = false,
                    isWalletLoading = false,
                    isLeaderboardLoading = false,
                    isNotificationsLoading = false,
                    isTeamsLoading = false,
                    isRealtimeConnected = false,
                    lastSyncedAtLabel = null,
                    isAuthLoading = false,
                    isSearchActive = false,
                    filter = TournamentFilter(),
                    selectedHomeFilterId = "ALL",
                    selectedMatchesFilter = MatchesFilter.UPCOMING,
                    selectedTransactionFilter = null,
                    leaderboardCategory = LeaderboardCategory.OVERALL,
                    liveSyncRevision = 0L,
                    leaderboardEntries = emptyMap(),
                    aiChatSession = null,
                    aiChatMessages = emptyList(),
                    aiTypingPhase = AiTypingPhase.IDLE,
                    aiQuickSuggestions = emptyList(),
                    aiChatUsingLocalCache = false,
                    isAiChatLoading = false,
                    pendingDeepLink = null,
                    openTeamInvitesFromLink = false,
                    paymentOrders = emptyList(),
                    activePaymentOrder = null,
                    paymentReconciliations = emptyList(),
                    walletRestriction = WalletRestrictionSummary(),
                    isPaymentBusy = false,
                    evidenceProcessingState = EvidenceProcessingState.Idle,
                    incomingShareDraft = null,
                    preselectedShareOrderId = null,
                    supportBootstrap = SupportBootstrap(),
                    pendingSupportOrderId = null,
                    aiChatDraft = "",
                    aiChatScrollIndex = 0,
                    aiChatScrollOffset = 0,
                    aiChatSessionLoaded = false
                )
            }
            deepLinkDeduplicator.reset()
            onLoggedOut()
        }
    }

    override fun onCleared() {
        aiReplyJob?.cancel()
        realtimeClient.shutdown()
        super.onCleared()
    }

    companion object {
        private const val AUTOMATIC_REFRESH_COOLDOWN_MS = 4_000L
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
