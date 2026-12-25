package com.example.data.repository

import com.example.data.mock.MockDataSource
import com.example.data.model.AppNotification
import com.example.data.model.FaqItem
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.model.PlayerProfile
import com.example.data.model.RegistrationResult
import com.example.data.model.RegistrationStatus
import com.example.data.model.SpecialFormat
import com.example.data.model.SupportTicket
import com.example.data.model.SupportTicketStatus
import com.example.data.model.Tournament
import com.example.data.model.TournamentFilter
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.data.model.Transaction
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.model.Wallet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Interfaces designed for clean Phase 2 backend replacement
interface TournamentRepository {
    val tournaments: StateFlow<List<Tournament>>
    fun getById(id: String): Tournament?
    fun filter(list: List<Tournament>, filter: TournamentFilter): List<Tournament>
    fun incrementFilledSlot(tournamentId: String)
}

interface MatchRepository {
    val registrations: StateFlow<List<TournamentRegistration>>
    fun register(tournament: Tournament, walletDeposit: Int, walletWinning: Int): RegistrationResult
    fun isRegistered(tournamentId: String): Boolean
}

interface WalletRepository {
    val wallet: StateFlow<Wallet>
    val transactions: StateFlow<List<Transaction>>
    fun addMoneyMock(amount: Int)
    fun withdrawMock(amount: Int): Result<Unit>
    fun deductEntryFee(tournament: Tournament): Result<Unit>
}

interface LeaderboardRepository {
    fun getEntries(category: LeaderboardCategory, profile: PlayerProfile): List<LeaderboardEntry>
}

interface NotificationRepository {
    val notifications: StateFlow<List<AppNotification>>
    fun markRead(id: String)
    fun markAllRead()
    fun pushLocal(notification: AppNotification)
}

interface SupportRepository {
    val faqs: List<FaqItem>
    val tickets: StateFlow<List<SupportTicket>>
    fun submitTicket(subject: String, category: String, message: String): SupportTicket
}

class MockTournamentRepository : TournamentRepository {
    private val _tournaments = MutableStateFlow(MockDataSource.tournaments)
    override val tournaments: StateFlow<List<Tournament>> = _tournaments.asStateFlow()

    override fun getById(id: String): Tournament? = _tournaments.value.find { it.id == id }

    override fun filter(list: List<Tournament>, filter: TournamentFilter): List<Tournament> {
        val q = filter.query.trim().lowercase(Locale.getDefault())
        return list.filter { t ->
            val matchesQuery = q.isEmpty() ||
                t.title.lowercase(Locale.getDefault()).contains(q) ||
                t.mapName.lowercase(Locale.getDefault()).contains(q) ||
                t.gameMode.code.lowercase(Locale.getDefault()).contains(q) ||
                t.matchType.label.lowercase(Locale.getDefault()).contains(q)
            val matchesMode = filter.gameMode == null || t.gameMode == filter.gameMode
            val matchesType = filter.matchType == null || t.matchType == filter.matchType
            val matchesSpecial = filter.specialFormat == SpecialFormat.STANDARD ||
                (t.gameMode.supportsSixVsSix() && t.specialFormat == filter.specialFormat)
            val matchesRule = filter.matchRule == null || t.matchRule == filter.matchRule
            val matchesStatus = filter.status == null || t.status == filter.status
            matchesQuery && matchesMode && matchesType && matchesSpecial && matchesRule && matchesStatus
        }
    }

    override fun incrementFilledSlot(tournamentId: String) {
        _tournaments.update { items ->
            items.map {
                if (it.id == tournamentId && it.filledSlots < it.totalSlots) {
                    it.copy(filledSlots = it.filledSlots + 1)
                } else it
            }
        }
    }
}

class MockMatchRepository : MatchRepository {
    private val _registrations = MutableStateFlow(MockDataSource.initialRegistrations)
    override val registrations: StateFlow<List<TournamentRegistration>> = _registrations.asStateFlow()

    override fun isRegistered(tournamentId: String): Boolean =
        _registrations.value.any { it.tournamentId == tournamentId }

    override fun register(
        tournament: Tournament,
        walletDeposit: Int,
        walletWinning: Int
    ): RegistrationResult {
        if (isRegistered(tournament.id)) {
            return RegistrationResult.Failure("You are already registered for this tournament.")
        }
        if (tournament.status != TournamentStatus.UPCOMING) {
            return RegistrationResult.Failure("Registration is closed for ${tournament.status.label.lowercase()} tournaments.")
        }
        if (tournament.isFull) {
            return RegistrationResult.Failure("All tournament slots are currently filled.")
        }
        if (walletDeposit + walletWinning < tournament.entryFee) {
            return RegistrationResult.Failure(
                "Insufficient wallet balance. Required: ₹${tournament.entryFee}, Available: ₹${walletDeposit + walletWinning}."
            )
        }
        val reg = TournamentRegistration(
            id = "reg_${System.currentTimeMillis()}",
            tournamentId = tournament.id,
            status = RegistrationStatus.CONFIRMED,
            isRoomPublished = false,
            registeredAt = "Just now"
        )
        _registrations.update { listOf(reg) + it }
        return RegistrationResult.Success(reg)
    }
}

class MockWalletRepository : WalletRepository {
    private val _wallet = MutableStateFlow(MockDataSource.initialWallet)
    override val wallet: StateFlow<Wallet> = _wallet.asStateFlow()

    private val _transactions = MutableStateFlow(MockDataSource.initialTransactions)
    override val transactions: StateFlow<List<Transaction>> = _transactions.asStateFlow()

    override fun addMoneyMock(amount: Int) {
        _wallet.update { it.copy(depositBalance = it.depositBalance + amount) }
        val tx = Transaction(
            id = "tx_${System.currentTimeMillis()}",
            type = TransactionType.DEPOSIT,
            status = TransactionStatus.SUCCESS,
            amount = amount,
            title = "Simulated Wallet Top-Up",
            timestamp = "Just now",
            referenceId = "MOCK-DEP-${(10000..99999).random()}"
        )
        _transactions.update { listOf(tx) + it }
    }

    override fun withdrawMock(amount: Int): Result<Unit> {
        val current = _wallet.value
        if (amount > current.winningBalance) {
            return Result.failure(IllegalArgumentException("Only Winning Balance (₹${current.winningBalance}) can be withdrawn."))
        }
        _wallet.update { it.copy(winningBalance = it.winningBalance - amount) }
        val tx = Transaction(
            id = "tx_${System.currentTimeMillis()}",
            type = TransactionType.WITHDRAWAL,
            status = TransactionStatus.PENDING,
            amount = amount,
            title = "Mock Withdrawal Request",
            timestamp = "Just now",
            referenceId = "MOCK-WDR-${(10000..99999).random()}"
        )
        _transactions.update { listOf(tx) + it }
        return Result.success(Unit)
    }

    override fun deductEntryFee(tournament: Tournament): Result<Unit> {
        val current = _wallet.value
        val fee = tournament.entryFee
        if (current.totalBalance < fee) {
            return Result.failure(IllegalStateException("Insufficient balance"))
        }
        val fromDeposit = fee.coerceAtMost(current.depositBalance)
        val remaining = fee - fromDeposit
        _wallet.update {
            it.copy(
                depositBalance = it.depositBalance - fromDeposit,
                winningBalance = it.winningBalance - remaining
            )
        }
        val tx = Transaction(
            id = "tx_${System.currentTimeMillis()}",
            type = TransactionType.ENTRY_FEE,
            status = TransactionStatus.SUCCESS,
            amount = fee,
            title = "${tournament.title} Entry",
            timestamp = "Just now",
            referenceId = "MOCK-ENT-${(10000..99999).random()}"
        )
        _transactions.update { listOf(tx) + it }
        return Result.success(Unit)
    }
}

class MockLeaderboardRepository : LeaderboardRepository {
    override fun getEntries(category: LeaderboardCategory, profile: PlayerProfile): List<LeaderboardEntry> {
        return MockDataSource.leaderboardEntries
            .filter { it.category == category }
            .map {
                if (it.isCurrentUser) {
                    it.copy(
                        playerName = profile.ign,
                        username = profile.username
                    )
                } else it
            }
            .sortedBy { it.rank }
    }
}

class MockNotificationRepository : NotificationRepository {
    private val _notifications = MutableStateFlow(MockDataSource.initialNotifications)
    override val notifications: StateFlow<List<AppNotification>> = _notifications.asStateFlow()

    override fun markRead(id: String) {
        _notifications.update { list ->
            list.map { if (it.id == id) it.copy(isRead = true) else it }
        }
    }

    override fun markAllRead() {
        _notifications.update { list -> list.map { it.copy(isRead = true) } }
    }

    override fun pushLocal(notification: AppNotification) {
        _notifications.update { listOf(notification) + it }
    }
}

class MockSupportRepository : SupportRepository {
    override val faqs: List<FaqItem> = MockDataSource.faqs
    private val _tickets = MutableStateFlow(MockDataSource.initialTickets)
    override val tickets: StateFlow<List<SupportTicket>> = _tickets.asStateFlow()

    override fun submitTicket(subject: String, category: String, message: String): SupportTicket {
        val dateStr = SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date())
        val ticket = SupportTicket(
            id = "TK-${(1100..9999).random()}",
            subject = subject.trim(),
            category = category,
            message = message.trim(),
            status = SupportTicketStatus.OPEN,
            createdAt = dateStr
        )
        _tickets.update { listOf(ticket) + it }
        return ticket
    }
}
