package com.example.data.repository

import com.example.data.model.AppNotification
import com.example.data.model.FaqItem
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.model.RegistrationResult
import com.example.data.model.SupportTicket
import com.example.data.model.Tournament
import com.example.data.model.TournamentFilter
import com.example.data.model.TournamentMatch
import com.example.data.model.TournamentParticipantSlot
import com.example.data.model.TournamentRegistration
import com.example.data.model.Transaction
import com.example.data.model.Wallet
import kotlinx.coroutines.flow.StateFlow

interface TournamentRepository {
    val tournaments: StateFlow<List<Tournament>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>
    suspend fun refresh()
    fun getById(id: String): Tournament?
    fun filter(list: List<Tournament>, filter: TournamentFilter): List<Tournament>
    suspend fun fetchSlots(tournament: Tournament): List<TournamentParticipantSlot>
    suspend fun fetchMatches(tournamentId: String): List<TournamentMatch>
    fun clear()
}

interface MatchRepository {
    val registrations: StateFlow<List<TournamentRegistration>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>
    suspend fun refresh()
    suspend fun register(tournamentId: String, teamId: String? = null): RegistrationResult
    fun isRegistered(tournamentId: String): Boolean
    fun clear()
}

interface WalletRepository {
    val wallet: StateFlow<Wallet>
    val transactions: StateFlow<List<Transaction>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>
    suspend fun refresh()
    suspend fun requestDeposit(amount: Int, paymentReference: String): Result<String>
    suspend fun requestWithdrawal(amount: Int, payoutNote: String): Result<String>
    fun clear()
}

interface LeaderboardRepository {
    val entriesByCategory: StateFlow<Map<LeaderboardCategory, List<LeaderboardEntry>>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>
    suspend fun refresh(category: LeaderboardCategory)
    fun clear()
}

interface NotificationRepository {
    val notifications: StateFlow<List<AppNotification>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>
    suspend fun refresh()
    suspend fun markRead(id: String)
    suspend fun markAllRead()
    fun clear()
}

interface SupportRepository {
    val faqs: StateFlow<List<FaqItem>>
    val tickets: StateFlow<List<SupportTicket>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>
    suspend fun refresh()
    suspend fun submitTicket(subject: String, category: String, message: String): Result<SupportTicket>
    fun clear()
}
