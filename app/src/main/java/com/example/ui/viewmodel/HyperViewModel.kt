package com.example.ui.viewmodel

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.auth.AuthConstants
import com.example.data.auth.AuthError
import com.example.data.auth.AuthRepository
import com.example.data.auth.AuthResult
import com.example.data.auth.AuthenticatedUserBundle
import com.example.data.auth.EncryptedSessionStore
import com.example.data.auth.NativeGoogleSignInHelper
import com.example.data.auth.SupabaseAuthRepository
import com.example.data.local.PreferencesStore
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
import com.example.data.repository.MockLeaderboardRepository
import com.example.data.repository.MockMatchRepository
import com.example.data.repository.MockNotificationRepository
import com.example.data.repository.MockSupportRepository
import com.example.data.repository.MockTeamRepository
import com.example.data.repository.MockTournamentRepository
import com.example.data.repository.MockWalletRepository
import com.example.data.repository.NotificationRepository
import com.example.data.repository.SupportRepository
import com.example.data.repository.TeamRepository
import com.example.data.repository.TournamentRepository
import com.example.data.repository.WalletRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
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
    val selectedHomeFilter: HomeQuickFilter = HomeQuickFilter.ALL,
    val isSearchActive: Boolean = false,
    val registrations: List<TournamentRegistration> = emptyList(),
    val selectedMatchesFilter: MatchesFilter = MatchesFilter.UPCOMING,
    val wallet: Wallet = Wallet(depositBalance = 0, winningBalance = 0),
    val transactions: List<Transaction> = emptyList(),
    val selectedTransactionFilter: TransactionType? = null,
    val leaderboardCategory: LeaderboardCategory = LeaderboardCategory.OVERALL,
    val notifications: List<AppNotification> = emptyList(),
    val faqs: List<FaqItem> = emptyList(),
    val tickets: List<SupportTicket> = emptyList(),
    val notificationPrefs: NotificationPreferences = NotificationPreferences(),
    val securityPrefs: SecurityPreferences = SecurityPreferences(),
    val statusBannerMessage: String? = null,
    val teams: List<ManagedTeam> = emptyList(),
    val currentTeamId: String? = null,
    val teamInvitations: List<TeamInvitation> = emptyList(),
    val teamJoinRequests: List<TeamJoinRequest> = emptyList(),
    val teamUserDirectory: List<TeamUserDirectoryEntry> = emptyList()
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
                (t.gameMode.supportsSixVsSix() && t.specialFormat == filter.specialFormat)
            val matchRule = filter.matchRule == null || t.matchRule == filter.matchRule
            val matchStatus = filter.status == null || t.status == filter.status
            matchQ && matchMode && matchType && matchFormat && matchRule && matchStatus
        }

    val unreadNotificationsCount: Int
        get() = notifications.count { !it.isRead }
}

class HyperViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsStore = PreferencesStore(application.applicationContext)
    private val sessionStore = EncryptedSessionStore(application.applicationContext)
    private val authRepo: AuthRepository = SupabaseAuthRepository.create(sessionStore, prefsStore)
    private val tournamentRepo: TournamentRepository = MockTournamentRepository()
    private val matchRepo: MatchRepository = MockMatchRepository()
    private val walletRepo: WalletRepository = MockWalletRepository()
    private val leaderboardRepo: LeaderboardRepository = MockLeaderboardRepository()
    private val notificationRepo: NotificationRepository = MockNotificationRepository()
    private val supportRepo: SupportRepository = MockSupportRepository()
    private val teamRepo: TeamRepository = MockTeamRepository(notificationRepo)

    private val _uiState = MutableStateFlow(
        HyperUiState(
            faqs = supportRepo.faqs,
            teamUserDirectory = teamRepo.userDirectory
        )
    )
    val uiState: StateFlow<HyperUiState> = _uiState.asStateFlow()

    private var otpTimerJob: Job? = null
    private var otpExpiresAtEpochSec: Long = 0L
    private var otpUsed: Boolean = false

    init {
        viewModelScope.launch {
            val initial = prefsStore.sessionFlow.first()
            when (val restored = authRepo.restoreSession()) {
                is AuthResult.Success -> {
                    val bundle = restored.data
                    if (bundle != null) {
                        val syncedProfile = bundle.profile.toPlayerProfile()
                        teamRepo.restoreFromJson(initial.teamStateJson, syncedProfile.username)
                        val restoredTeam = teamRepo.currentTeamId.value?.let { teamRepo.findById(it) }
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
                                profile = syncedProfile.copy(team = restoredTeam?.toLegacyTeam()),
                                notificationPrefs = initial.notificationPrefs,
                                securityPrefs = initial.securityPrefs,
                                teams = teamRepo.teams.value,
                                currentTeamId = teamRepo.currentTeamId.value,
                                teamInvitations = teamRepo.invitations.value,
                                teamJoinRequests = teamRepo.joinRequests.value
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isInitialized = true,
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
                    val keepCachedOffline = restored.error is AuthError.NetworkError &&
                        initial.isAuthenticated &&
                        initial.userId.isNotBlank()
                    if (keepCachedOffline) {
                        val cachedProfile = PlayerProfile.empty().copy(
                            legalName = initial.savedLegalName,
                            username = initial.savedUsername,
                            dateOfBirth = initial.savedDob,
                            ign = initial.savedIgn,
                            gameUid = initial.savedUid,
                            isVerified = initial.savedIsVerified,
                            memberSince = initial.savedMemberSince.ifBlank { "New" }
                        )
                        teamRepo.restoreFromJson(initial.teamStateJson, cachedProfile.username)
                        val restoredTeam = teamRepo.currentTeamId.value?.let { teamRepo.findById(it) }
                        _uiState.update {
                            it.copy(
                                isInitialized = true,
                                appearanceMode = initial.appearanceMode,
                                isAuthenticated = true,
                                registrationStep = initial.registrationStep.coerceIn(1, 3),
                                user = User(initial.userId, initial.authEmail, initial.authProvider),
                                profile = cachedProfile.copy(team = restoredTeam?.toLegacyTeam()),
                                notificationPrefs = initial.notificationPrefs,
                                securityPrefs = initial.securityPrefs,
                                teams = teamRepo.teams.value,
                                currentTeamId = teamRepo.currentTeamId.value,
                                teamInvitations = teamRepo.invitations.value,
                                teamJoinRequests = teamRepo.joinRequests.value
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isInitialized = true,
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

        // Observe repository streams
        viewModelScope.launch {
            combine(
                tournamentRepo.tournaments,
                matchRepo.registrations,
                walletRepo.wallet,
                walletRepo.transactions,
                notificationRepo.notifications
            ) { tours, regs, wallet, txs, notifs ->
                listOf(tours, regs, wallet, txs, notifs)
            }.collect { values ->
                @Suppress("UNCHECKED_CAST")
                _uiState.update {
                    it.copy(
                        tournaments = values[0] as List<Tournament>,
                        registrations = values[1] as List<TournamentRegistration>,
                        wallet = values[2] as Wallet,
                        transactions = values[3] as List<Transaction>,
                        notifications = values[4] as List<AppNotification>
                    )
                }
            }
        }

        viewModelScope.launch {
            supportRepo.tickets.collect { tickets ->
                _uiState.update { it.copy(tickets = tickets) }
            }
        }

        // Observe team repository streams and sync profile.team dynamically
        viewModelScope.launch {
            combine(
                teamRepo.teams,
                teamRepo.currentTeamId,
                teamRepo.invitations,
                teamRepo.joinRequests
            ) { teams, currentId, invitations, requests ->
                Quadruple(teams, currentId, invitations, requests)
            }.collect { (teams, currentId, invitations, requests) ->
                val activeTeam = currentId?.let { id -> teams.find { it.id == id } }
                _uiState.update { state ->
                    state.copy(
                        teams = teams,
                        currentTeamId = currentId,
                        teamInvitations = invitations,
                        teamJoinRequests = requests,
                        profile = state.profile.copy(team = activeTeam?.toLegacyTeam())
                    )
                }
            }
        }
    }

    fun setAppearanceMode(mode: AppearanceMode) {
        _uiState.update { it.copy(appearanceMode = mode) }
        viewModelScope.launch { prefsStore.setAppearanceMode(mode) }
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

    private fun applyAuthenticatedBundle(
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

    fun setHomeFilter(filter: HomeQuickFilter) {
        _uiState.update { it.copy(selectedHomeFilter = filter) }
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
            // Enforce: 6v6 only valid for CS!
            val safeSpecial = if (mode == GameMode.CS) state.filter.specialFormat else SpecialFormat.STANDARD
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
            val safe = if (state.filter.gameMode == GameMode.CS) format else SpecialFormat.STANDARD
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

    fun registerForTournament(tournamentId: String): RegistrationResult {
        val tournament = tournamentRepo.getById(tournamentId)
            ?: return RegistrationResult.Failure("Tournament not found.")
        val wallet = walletRepo.wallet.value
        val result = matchRepo.register(tournament, wallet.depositBalance, wallet.winningBalance)
        if (result is RegistrationResult.Success) {
            walletRepo.deductEntryFee(tournament)
            tournamentRepo.incrementFilledSlot(tournamentId)
            notificationRepo.pushLocal(
                AppNotification(
                    id = "n_${System.currentTimeMillis()}",
                    category = NotificationCategory.MATCHES,
                    group = NotificationGroup.TODAY,
                    title = "Registered: ${tournament.title}",
                    description = "Simulated entry fee ₹${tournament.entryFee} deducted. Room details will appear once published.",
                    timestamp = "Just now",
                    isRead = false
                )
            )
        }
        return result
    }

    // --- Wallet ---
    fun addMoneyMock(amount: Int) {
        walletRepo.addMoneyMock(amount)
        notificationRepo.pushLocal(
            AppNotification(
                id = "n_${System.currentTimeMillis()}",
                category = NotificationCategory.WALLET,
                group = NotificationGroup.TODAY,
                title = "Mock Deposit Successful",
                description = "₹$amount added to your Deposit Balance (simulated).",
                timestamp = "Just now",
                isRead = false
            )
        )
    }

    fun withdrawMoneyMock(amount: Int): Result<Unit> {
        val res = walletRepo.withdrawMock(amount)
        if (res.isSuccess) {
            notificationRepo.pushLocal(
                AppNotification(
                    id = "n_${System.currentTimeMillis()}",
                    category = NotificationCategory.WALLET,
                    group = NotificationGroup.TODAY,
                    title = "Mock Withdrawal Queued",
                    description = "₹$amount simulated withdrawal is pending review.",
                    timestamp = "Just now",
                    isRead = false
                )
            )
        }
        return res
    }

    fun setMatchesFilter(filter: MatchesFilter) {
        _uiState.update { it.copy(selectedMatchesFilter = filter) }
    }

    fun setTransactionFilter(type: TransactionType?) {
        _uiState.update { it.copy(selectedTransactionFilter = type) }
    }

    // --- Leaderboard ---
    fun setLeaderboardCategory(category: LeaderboardCategory) {
        _uiState.update { it.copy(leaderboardCategory = category) }
    }

    fun getLeaderboardEntries(category: LeaderboardCategory): List<LeaderboardEntry> =
        leaderboardRepo.getEntries(category, _uiState.value.profile)

    // --- Notifications ---
    fun markNotificationRead(id: String) = notificationRepo.markRead(id)
    fun markAllNotificationsRead() = notificationRepo.markAllRead()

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
        viewModelScope.launch { prefsStore.updateNotificationPrefs(prefs) }
    }

    fun updateSecurityPrefs(prefs: SecurityPreferences) {
        viewModelScope.launch { prefsStore.updateSecurityPrefs(prefs) }
    }

    // --- Team Management ---
    private fun persistTeamState() {
        val snapshot = teamRepo.exportToJson()
        viewModelScope.launch { prefsStore.saveTeamStateJson(snapshot) }
    }

    fun validateTeamCode(rawCode: String): String? = teamRepo.validateTeamCode(rawCode)

    fun validateTeamName(name: String, excludeTeamId: String? = null): String? =
        teamRepo.validateTeamName(name, excludeTeamId)

    fun findTeamByCode(rawCode: String): ManagedTeam? = teamRepo.findByCode(rawCode)

    fun findTeamById(id: String): ManagedTeam? = teamRepo.findById(id)

    fun hasPendingJoinRequestFor(teamId: String): Boolean {
        val user = _uiState.value.profile.username
        return _uiState.value.teamJoinRequests.any {
            it.teamId == teamId &&
                it.applicantUsername.equals(user, ignoreCase = true) &&
                it.status == JoinRequestStatus.PENDING
        }
    }

    fun createTeam(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult {
        val res = teamRepo.createTeam(
            name = name,
            description = description,
            logoUri = logoUri,
            visibility = visibility,
            requiresApproval = requiresApproval,
            creator = _uiState.value.profile
        )
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun joinOrRequestTeam(teamId: String): TeamOperationResult {
        val res = teamRepo.joinOrRequestTeam(teamId, _uiState.value.profile)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun inviteTeamMember(username: String): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        val res = teamRepo.inviteMember(teamId, username, _uiState.value.profile.username)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun respondToTeamInvitation(invitationId: String, accept: Boolean): TeamOperationResult {
        val res = teamRepo.respondToInvitation(invitationId, accept, _uiState.value.profile)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun respondToTeamJoinRequest(requestId: String, accept: Boolean): TeamOperationResult {
        val res = teamRepo.respondToJoinRequest(requestId, accept, _uiState.value.profile.username)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun removeTeamMember(targetUsername: String): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        val res = teamRepo.removeMember(teamId, targetUsername, _uiState.value.profile.username)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun transferTeamLeadership(newLeaderUsername: String): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        val res = teamRepo.transferLeadership(teamId, newLeaderUsername, _uiState.value.profile.username)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun leaveCurrentTeam(): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        val res = teamRepo.leaveTeam(teamId, _uiState.value.profile.username)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun disbandCurrentTeam(): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        val res = teamRepo.disbandTeam(teamId, _uiState.value.profile.username)
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    fun updateCurrentTeamInfo(
        name: String,
        description: String,
        logoUri: String?,
        visibility: TeamVisibility,
        requiresApproval: Boolean
    ): TeamOperationResult {
        val teamId = _uiState.value.currentTeamId
            ?: return TeamOperationResult.Failure("You do not belong to a team.")
        val res = teamRepo.updateTeamInfo(
            teamId = teamId,
            name = name,
            description = description,
            logoUri = logoUri,
            visibility = visibility,
            requiresApproval = requiresApproval,
            actorUsername = _uiState.value.profile.username
        )
        if (res is TeamOperationResult.Success) persistTeamState()
        return res
    }

    // --- Support ---
    fun submitSupportTicket(subject: String, category: String, message: String) {
        supportRepo.submitTicket(subject, category, message)
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun logout(onLoggedOut: () -> Unit) {
        otpTimerJob?.cancel()
        otpUsed = false
        otpExpiresAtEpochSec = 0L
        viewModelScope.launch {
            authRepo.signOut()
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
                    isAuthLoading = false,
                    isSearchActive = false,
                    filter = TournamentFilter()
                )
            }
            onLoggedOut()
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
