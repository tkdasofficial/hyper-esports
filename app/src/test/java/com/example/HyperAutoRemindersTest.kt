package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.model.GameMode
import com.example.data.model.MatchType
import com.example.data.model.RegistrationStatus
import com.example.data.model.Tournament
import com.example.data.model.TournamentRegistration
import com.example.data.model.TournamentStatus
import com.example.data.model.Transaction
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.reminders.HyperAutoRemindersEngine
import com.example.reminders.ReminderDatabase
import com.example.reminders.ReminderEntity
import com.example.reminders.ReminderEventType
import com.example.reminders.ReminderScheduler
import com.example.reminders.ReminderState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HyperAutoRemindersTest {

    private lateinit var context: Context
    private lateinit var db: ReminderDatabase
    private lateinit var engine: HyperAutoRemindersEngine
    private val postedNotifications = mutableListOf<ReminderEntity>()
    private var fakeNow = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        context.getSharedPreferences("hyper_auto_reminders_state", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, ReminderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        postedNotifications.clear()
        fakeNow = 1_700_000_000_000L
        engine = HyperAutoRemindersEngine(
            context = context,
            dao = db.reminderDao(),
            scheduler = ReminderScheduler(context),
            notifier = { entity ->
                postedNotifications += entity
                true
            },
            nowProvider = { fakeNow }
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun tournamentJoin_schedules30mAnd10m_withoutDuplicates() = runTest {
        val startsAt = fakeNow + 60L * 60L * 1000L
        val tour = sampleTournament(id = "t1", startsAt = startsAt, status = TournamentStatus.UPCOMING)
        val reg = sampleRegistration(tournamentId = "t1")

        engine.syncTournamentReminders(listOf(tour), listOf(reg), matchRemindersEnabled = true)
        engine.syncTournamentReminders(listOf(tour), listOf(reg), matchRemindersEnabled = true)

        val rows = db.reminderDao().getByEntityId("t1")
        assertEquals(2, rows.size)
        val r30 = rows.first { it.eventType == ReminderEventType.TOURNAMENT_JOIN_30M }
        val r10 = rows.first { it.eventType == ReminderEventType.TOURNAMENT_JOIN_10M }
        assertEquals(startsAt - 30L * 60L * 1000L, r30.scheduledAtEpochMillis)
        assertEquals(startsAt - 10L * 60L * 1000L, r10.scheduledAtEpochMillis)
        assertEquals(ReminderState.SCHEDULED, r30.state)
        assertEquals(ReminderState.SCHEDULED, r10.state)
    }

    @Test
    fun tournamentTimeChange_reschedulesExistingReminders() = runTest {
        val initialStart = fakeNow + 60L * 60L * 1000L
        val newStart = fakeNow + 120L * 60L * 1000L
        val reg = sampleRegistration(tournamentId = "t2")

        engine.syncTournamentReminders(
            listOf(sampleTournament("t2", initialStart, TournamentStatus.UPCOMING)),
            listOf(reg),
            matchRemindersEnabled = true
        )
        engine.syncTournamentReminders(
            listOf(sampleTournament("t2", newStart, TournamentStatus.UPCOMING)),
            listOf(reg),
            matchRemindersEnabled = true
        )

        val rows = db.reminderDao().getByEntityId("t2")
        assertEquals(2, rows.size)
        assertEquals(
            newStart - 30L * 60L * 1000L,
            rows.first { it.eventType == ReminderEventType.TOURNAMENT_JOIN_30M }.scheduledAtEpochMillis
        )
    }

    @Test
    fun tournamentCancelledOrCompleted_orUnregistered_cancelsPendingReminders() = runTest {
        val startsAt = fakeNow + 60L * 60L * 1000L
        val reg = sampleRegistration(tournamentId = "t3")

        engine.syncTournamentReminders(
            listOf(sampleTournament("t3", startsAt, TournamentStatus.UPCOMING)),
            listOf(reg),
            matchRemindersEnabled = true
        )
        assertEquals(2, db.reminderDao().getByState(ReminderState.SCHEDULED).size)

        // Cancel tournament
        engine.syncTournamentReminders(
            listOf(sampleTournament("t3", startsAt, TournamentStatus.CANCELLED)),
            listOf(reg),
            matchRemindersEnabled = true
        )
        assertEquals(0, db.reminderDao().getByState(ReminderState.SCHEDULED).size)
        assertTrue(db.reminderDao().getByEntityId("t3").all { it.state == ReminderState.CANCELLED })

        // Re-schedule, then lose registration
        engine.syncTournamentReminders(
            listOf(sampleTournament("t3", startsAt, TournamentStatus.UPCOMING)),
            listOf(reg),
            matchRemindersEnabled = true
        )
        engine.syncTournamentReminders(
            listOf(sampleTournament("t3", startsAt, TournamentStatus.UPCOMING)),
            emptyList(),
            matchRemindersEnabled = true
        )
        assertEquals(0, db.reminderDao().getByState(ReminderState.SCHEDULED).size)
    }

    @Test
    fun withdrawalLifecycle_schedulesOnce_doesNotRepeatWhilePending_cancelsAndNotifiesWhenCompleted() = runTest {
        // Seed baseline first so subsequent updates notify
        engine.syncTransactionReminders(emptyList(), walletAlertsEnabled = true)

        engine.onWithdrawalSubmitted("WD-101", amount = 500, walletAlertsEnabled = true)
        engine.onWithdrawalSubmitted("WD-101", amount = 500, walletAlertsEnabled = true)

        val pendingTx = Transaction(
            id = "tx-1",
            type = TransactionType.WITHDRAWAL,
            status = TransactionStatus.PENDING,
            amount = 500,
            title = "Withdrawal",
            timestamp = "Now",
            referenceId = "WD-101"
        )
        engine.syncTransactionReminders(listOf(pendingTx), walletAlertsEnabled = true)
        assertEquals(1, db.reminderDao().getByEventTypes(listOf(ReminderEventType.WITHDRAWAL_FOLLOWUP)).size)
        assertTrue(postedNotifications.isEmpty())

        // Completed -> cancels follow-up & notifies once
        val completedTx = pendingTx.copy(status = TransactionStatus.SUCCESS)
        engine.syncTransactionReminders(listOf(completedTx), walletAlertsEnabled = true)
        engine.syncTransactionReminders(listOf(completedTx), walletAlertsEnabled = true)

        val followUp = db.reminderDao().getById(HyperAutoRemindersEngine.withdrawalFollowUpReminderId("WD-101"))
        assertNotNull(followUp)
        assertEquals(ReminderState.CANCELLED, followUp?.state)
        assertEquals(1, postedNotifications.size)
        assertEquals("Withdrawal Completed", postedNotifications.single().title)
    }

    @Test
    fun walletBaseline_preventsSpamOnInitialLogin_andNotifiesNewCreditsOnce() = runTest {
        val oldDeposit = Transaction(
            id = "tx-old",
            type = TransactionType.DEPOSIT,
            status = TransactionStatus.SUCCESS,
            amount = 100,
            title = "Old Deposit",
            timestamp = "Yesterday",
            referenceId = "DEP-1"
        )
        // First sync seeds baseline silently
        engine.syncTransactionReminders(listOf(oldDeposit), walletAlertsEnabled = true)
        assertEquals(0, postedNotifications.size)

        // New winning arrives -> notifies exactly once
        val newWin = Transaction(
            id = "tx-win",
            type = TransactionType.WINNINGS,
            status = TransactionStatus.SUCCESS,
            amount = 250,
            title = "Match Winnings",
            timestamp = "Today",
            referenceId = "WIN-1"
        )
        engine.syncTransactionReminders(listOf(oldDeposit, newWin), walletAlertsEnabled = true)
        engine.syncTransactionReminders(listOf(oldDeposit, newWin), walletAlertsEnabled = true)
        assertEquals(1, postedNotifications.size)
        assertEquals("Winnings Credited", postedNotifications.single().title)
    }

    @Test
    fun recoverAfterBoot_expiresStaleAndFiresNearDueAndKeepsFuture() = runTest {
        val stale = ReminderEntity(
            reminderId = "rem-stale",
            eventType = ReminderEventType.TOURNAMENT_JOIN_30M,
            relatedEntityId = "t-stale",
            scheduledAtEpochMillis = fakeNow - 30L * 60L * 1000L,
            state = ReminderState.SCHEDULED,
            title = "Stale Match",
            description = "Expired",
            channelId = "tournament_reminders",
            createdAtEpochMillis = fakeNow - 60L * 60L * 1000L,
            updatedAtEpochMillis = fakeNow - 60L * 60L * 1000L
        )
        val nearDue = stale.copy(
            reminderId = "rem-near",
            relatedEntityId = "t-near",
            scheduledAtEpochMillis = fakeNow - 5L * 60L * 1000L,
            title = "Near Match"
        )
        val future = stale.copy(
            reminderId = "rem-future",
            relatedEntityId = "t-future",
            scheduledAtEpochMillis = fakeNow + 30L * 60L * 1000L,
            title = "Future Match"
        )
        db.reminderDao().upsert(stale)
        db.reminderDao().upsert(nearDue)
        db.reminderDao().upsert(future)

        engine.recoverAfterBoot()

        assertEquals(ReminderState.EXPIRED, db.reminderDao().getById("rem-stale")?.state)
        assertEquals(ReminderState.TRIGGERED, db.reminderDao().getById("rem-near")?.state)
        assertEquals(ReminderState.SCHEDULED, db.reminderDao().getById("rem-future")?.state)
        assertEquals(1, postedNotifications.size)
        assertEquals("Near Match", postedNotifications.single().title)
    }

    @Test
    fun reminderDatabase_preservesRecordsAcrossReopen_withoutDestructiveFallback() = runTest {
        val dbName = "test_reminders_persistence_${System.nanoTime()}.db"
        try {
            val firstDb = ReminderDatabase.buildDatabase(context, name = dbName, allowMainThreadQueries = true)
            val scheduledEntity = ReminderEntity(
                reminderId = "tour_t100_TOURNAMENT_JOIN_30M",
                eventType = ReminderEventType.TOURNAMENT_JOIN_30M,
                relatedEntityId = "t100",
                scheduledAtEpochMillis = fakeNow + 45L * 60L * 1000L,
                state = ReminderState.SCHEDULED,
                title = "Persistence Cup",
                description = "Match starts in 30 minutes.",
                channelId = "tournament_reminders",
                deepLinkUri = "com.heaven.hyperesports://tournament/t100",
                lastKnownStatus = "UPCOMING",
                createdAtEpochMillis = fakeNow - 10_000L,
                updatedAtEpochMillis = fakeNow - 5_000L
            )
            val cancelledEntity = scheduledEntity.copy(
                reminderId = "tour_t101_TOURNAMENT_JOIN_10M",
                relatedEntityId = "t101",
                state = ReminderState.CANCELLED,
                title = "Cancelled Cup"
            )
            firstDb.reminderDao().upsert(scheduledEntity)
            firstDb.reminderDao().upsert(cancelledEntity)
            firstDb.close()

            // Reopen simulating app upgrade / process restart using production builder (no destructive fallback)
            val reopenedDb = ReminderDatabase.buildDatabase(context, name = dbName, allowMainThreadQueries = true)
            val keptScheduled = reopenedDb.reminderDao().getById(scheduledEntity.reminderId)
            val keptCancelled = reopenedDb.reminderDao().getById(cancelledEntity.reminderId)
            assertNotNull(keptScheduled)
            assertEquals(scheduledEntity, keptScheduled)
            assertNotNull(keptCancelled)
            assertEquals(ReminderState.CANCELLED, keptCancelled?.state)

            // Boot / package-replaced recovery keeps cancelled record untouched and reschedules future once
            val recoveryEngine = HyperAutoRemindersEngine(
                context = context,
                dao = reopenedDb.reminderDao(),
                scheduler = ReminderScheduler(context),
                notifier = { true },
                nowProvider = { fakeNow }
            )
            recoveryEngine.recoverAfterBoot()
            recoveryEngine.recoverAfterBoot()
            assertEquals(ReminderState.SCHEDULED, reopenedDb.reminderDao().getById(scheduledEntity.reminderId)?.state)
            assertEquals(ReminderState.CANCELLED, reopenedDb.reminderDao().getById(cancelledEntity.reminderId)?.state)
            assertEquals(2, reopenedDb.reminderDao().getByEventTypes(
                listOf(ReminderEventType.TOURNAMENT_JOIN_30M, ReminderEventType.TOURNAMENT_JOIN_10M)
            ).size)
            reopenedDb.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    private fun sampleTournament(
        id: String,
        startsAt: Long,
        status: TournamentStatus
    ) = Tournament(
        id = id,
        title = "Bermuda Clash",
        gameMode = GameMode.BR,
        matchType = MatchType.SOLO,
        status = status,
        entryFee = 10,
        prizePool = 500,
        totalSlots = 48,
        filledSlots = 20,
        scheduleText = "27 Dec · 18:30",
        mapName = "Bermuda",
        imageRes = R.mipmap.ic_launcher,
        description = "Test tournament",
        rules = emptyList(),
        prizeDistribution = emptyList(),
        startsAtEpochMillis = startsAt
    )

    private fun sampleRegistration(tournamentId: String) = TournamentRegistration(
        id = "reg-$tournamentId",
        tournamentId = tournamentId,
        status = RegistrationStatus.CONFIRMED,
        registeredAt = "2026-12-27T10:00:00Z"
    )
}
