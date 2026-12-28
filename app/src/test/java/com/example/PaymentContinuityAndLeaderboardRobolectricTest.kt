package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.model.PlayerProfile
import com.example.data.payment.CachedPaymentAttemptEntity
import com.example.data.payment.CachedPaymentOrderEntity
import com.example.data.payment.PaymentContinuityDatabase
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.PendingEvidenceEntity
import com.example.ui.screens.LeaderboardScreen
import com.example.ui.screens.PaymentOrderScreen
import com.example.ui.theme.HyperEsportsTheme
import com.example.ui.viewmodel.HyperUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PaymentContinuityAndLeaderboardRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: PaymentContinuityDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PaymentContinuityDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- ROOM DB CONTINUITY TESTS ---

    @Test
    fun roomDb_persistsOrderAttemptsRelationshipAndPreventsDuplicates() = runBlocking {
        val dao = db.dao()
        val order = CachedPaymentOrderEntity(
            id = "order-1",
            userId = "user-A",
            orderCode = "HYP-101",
            amount = 200.0,
            receiverName = "Hyper eSports",
            status = "active",
            attemptCount = 2,
            activeAttemptId = "att-2",
            activeAttemptCode = "HYP-101-A2",
            expiresAtIso = "2026-12-28T10:02:00Z",
            expiresAtEpochMs = 1_800_000_000_000L,
            timeoutSeconds = 120,
            slaLabel = null,
            rejectionReason = null,
            createdAtLabel = "Just now",
            updatedAtMs = 100L
        )
        dao.upsertOrder(order)
        dao.upsertOrder(order.copy(updatedAtMs = 200L)) // duplicate upsert replaces cleanly

        val a1 = CachedPaymentAttemptEntity("att-1", "user-A", "order-1", 1, "HYP-101-A1", null, "expired", 1000L)
        val a2 = CachedPaymentAttemptEntity("att-2", "user-A", "order-1", 2, "HYP-101-A2", "com.phonepe.app", "active", 2000L)
        dao.upsertAttempts(listOf(a1, a2))

        val orders = dao.observeOrders("user-A").first()
        assertEquals(1, orders.size)
        assertEquals(200L, orders.first().updatedAtMs)

        val attempts = dao.getAttemptsForOrder("order-1", "user-A")
        assertEquals(2, attempts.size)
        assertEquals("att-2", attempts[0].id)
        assertEquals("att-1", attempts[1].id)
        assertEquals("com.phonepe.app", attempts[0].selectedUpiPackage)
    }

    @Test
    fun roomDb_persistsLocalExpiryAndIsolatesUsers() = runBlocking {
        val dao = db.dao()
        val oA = CachedPaymentOrderEntity("oA", "user-A", "HYP-A", 100.0, "R", "active", 1, "a1", "HYP-A-A1", "", 100L, 120, null, null, "Now", 10L)
        val oB = CachedPaymentOrderEntity("oB", "user-B", "HYP-B", 150.0, "R", "active", 1, "b1", "HYP-B-A1", "", 200L, 120, null, null, "Now", 10L)
        dao.upsertOrders(listOf(oA, oB))

        dao.updateOrderStatus("oA", "user-A", "expired", 500L)

        assertEquals("expired", dao.getOrderById("oA", "user-A")?.status)
        assertEquals("active", dao.getOrderById("oB", "user-B")?.status)
        assertNull(dao.getOrderById("oB", "user-A"))

        dao.clearOrdersForUser("user-A")
        assertTrue(dao.observeOrders("user-A").first().isEmpty())
        assertEquals(1, dao.observeOrders("user-B").first().size)
    }

    @Test
    fun roomDb_pendingEvidenceQueuePersistAndClear() = runBlocking {
        val dao = db.dao()
        val pending = PendingEvidenceEntity(
            id = "order-1_abc123",
            userId = "user-A",
            orderId = "order-1",
            localPath = "/tmp/receipt.jpg",
            displayName = "receipt.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 4096,
            sha256Hex = "abc123",
            textPayload = null,
            route = "share_receipt",
            createdAtMs = 999L
        )
        dao.upsertPendingEvidence(pending)
        assertEquals(1, dao.observePendingEvidence("user-A").first().size)

        dao.deletePendingEvidence("order-1_abc123")
        assertTrue(dao.observePendingEvidence("user-A").first().isEmpty())
    }

    @Test
    fun roomDb_neverStoresRawUpiIdColumn() {
        val fieldNames = CachedPaymentOrderEntity::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue("CachedPaymentOrderEntity must not store raw upiId", fieldNames.none { "upi" in it })
    }

    // --- LEADERBOARD COMPOSE UI TESTS ---

    @Test
    fun leaderboardUi_rendersCapsuleRowsNoFiltersNoEarningsAndPersonalUnrankedCard() {
        val entries = listOf(
            LeaderboardEntry(1, "FRIEZA HAWK", "tusharkantidas", 2450, 4, 10, 1500, LeaderboardCategory.OVERALL, false),
            LeaderboardEntry(2, "NOVA STRIKE", "nova_99", 1980, 2, 8, 800, LeaderboardCategory.OVERALL, false)
        )
        val unrankedState = HyperUiState(
            isCoreLoaded = true,
            profile = PlayerProfile.empty().copy(ign = "ROOKIE PLAYER", username = "rookie_handle", currentRank = 0, totalPoints = 0)
        )

        composeRule.setContent {
            HyperEsportsTheme {
                LeaderboardScreen(
                    state = unrankedState,
                    entries = entries,
                    onOpenProfile = {},
                    onOpenNotifications = {}
                )
            }
        }

        // Exact formatting & Display Names
        composeRule.onNodeWithText("FRIEZA HAWK").assertIsDisplayed()
        composeRule.onNodeWithText("PTS  2,450").assertIsDisplayed()
        composeRule.onNodeWithText("Showing Top 100 Players").assertIsDisplayed()

        // Fixed personal rank card shows N/A and PTS  0 (never rank 0)
        composeRule.onNodeWithTag("leaderboard_personal_card").assertIsDisplayed()
        composeRule.onNodeWithText("N/A").assertIsDisplayed()
        composeRule.onNodeWithText("PTS  0").assertIsDisplayed()

        // Forbidden elements must NOT exist
        composeRule.onNodeWithText("Solo").assertDoesNotExist()
        composeRule.onNodeWithText("Duo").assertDoesNotExist()
        composeRule.onNodeWithText("Squad").assertDoesNotExist()
        composeRule.onNodeWithText("EARNINGS").assertDoesNotExist()
        composeRule.onNodeWithText("YOU").assertDoesNotExist()
        composeRule.onNodeWithText("@tusharkantidas").assertDoesNotExist()
    }

    // --- PAYMENT ORDER & TRANSACTION DETAILS COMPOSE UI TESTS ---

    @Test
    fun paymentOrderUi_rejectedOrderDoesNotShowRestartButtonOrQr() {
        val rejected = PaymentOrder(
            id = "o-rej",
            orderCode = "HYP-REJ",
            amount = 100.0,
            receiverName = "Hyper eSports",
            status = PaymentOrderStatus.REJECTED,
            expiresAtIso = "",
            expiresAtEpochMs = 0L,
            rejectionReason = "UTR not found"
        )
        composeRule.setContent {
            HyperEsportsTheme {
                PaymentOrderScreen(
                    order = rejected,
                    isBusy = false,
                    onBack = {},
                    onOpenHelp = {},
                    onOrderExpired = {},
                    onRecordUpiSelection = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("payment_order_restart_button").assertDoesNotExist()
        composeRule.onNodeWithTag("payment_order_qr_card").assertDoesNotExist()
        composeRule.onNodeWithText("Payment Rejected").assertIsDisplayed()
    }

    @Test
    fun paymentOrderUi_expiredOrderShowsSupportButtonAndNoRestartOrQr() {
        val expired = PaymentOrder(
            id = "o-exp",
            orderCode = "HYP-EXP",
            amount = 100.0,
            receiverName = "Hyper eSports",
            status = PaymentOrderStatus.EXPIRED,
            expiresAtIso = "",
            expiresAtEpochMs = 0L
        )
        composeRule.setContent {
            HyperEsportsTheme {
                PaymentOrderScreen(
                    order = expired,
                    isBusy = false,
                    onBack = {},
                    onOpenHelp = {},
                    onOrderExpired = {},
                    onRecordUpiSelection = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("Payment Session Expired").assertIsDisplayed()
        composeRule.onNodeWithTag("payment_order_contact_support_button")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("payment_order_restart_button").assertDoesNotExist()
        composeRule.onNodeWithTag("payment_order_qr_card").assertDoesNotExist()
        composeRule.onNodeWithText("Retry Payment").assertDoesNotExist()
        composeRule.onNodeWithText("Resume Payment").assertDoesNotExist()
    }

    @Test
    fun transactionDetailsUi_expiredOrderShowsFridaySupportWithoutRestartOrShare() {
        val expired = PaymentOrder(
            id = "o-tx-exp",
            orderCode = "HYP-TXEXP",
            amount = 150.0,
            receiverName = "Hyper eSports",
            status = PaymentOrderStatus.EXPIRED,
            expiresAtIso = "",
            expiresAtEpochMs = 0L
        )
        composeRule.setContent {
            HyperEsportsTheme {
                com.example.ui.screens.TransactionDetailsScreen(
                    order = expired,
                    isBusy = false,
                    onBack = {},
                    onRefreshOrder = {},
                    onOpenActivePaymentOrder = {},
                    onOpenSupportAssistant = {}
                )
            }
        }
        composeRule.onNodeWithText("Payment Session Expired").assertIsDisplayed()
        composeRule.onNodeWithTag("tx_details_contact_support_button").assertIsDisplayed()
        composeRule.onNodeWithTag("tx_details_restart_button").assertDoesNotExist()
        composeRule.onNodeWithTag("tx_details_submit_evidence_button").assertDoesNotExist()
    }

    @Test
    fun paymentOrderUi_payableOrderMissingUpiIdTriggersRefresh() {
        var refreshedOrderId: String? = null
        val futureMs = System.currentTimeMillis() + 120_000L
        val restored = PaymentOrder(
            id = "o-restore",
            orderCode = "HYP-RST",
            amount = 100.0,
            receiverName = "Hyper eSports",
            upiId = null, // simulates Room hydration after process restart
            status = PaymentOrderStatus.ACTIVE,
            expiresAtIso = "",
            expiresAtEpochMs = futureMs
        )
        composeRule.setContent {
            HyperEsportsTheme {
                PaymentOrderScreen(
                    order = restored,
                    isBusy = false,
                    onBack = {},
                    onOpenHelp = {},
                    onOrderExpired = {},
                    onRecordUpiSelection = { _, _ -> },
                    onRefreshOrder = { refreshedOrderId = it }
                )
            }
        }
        composeRule.waitForIdle()
        assertNotNull(refreshedOrderId)
        assertEquals("o-restore", refreshedOrderId)
    }

    @Test
    fun paymentOrderUi_pendingReviewAndSuccessStatesRenderExpectedCopy() {
        val pending = PaymentOrder(
            id = "o-pend",
            orderCode = "HYP-PEND",
            amount = 100.0,
            receiverName = "Hyper eSports",
            status = PaymentOrderStatus.EVIDENCE_SUBMITTED,
            expiresAtIso = "",
            expiresAtEpochMs = 0L
        )
        composeRule.setContent {
            HyperEsportsTheme {
                PaymentOrderScreen(
                    order = pending,
                    isBusy = false,
                    onBack = {},
                    onOpenHelp = {},
                    onOrderExpired = {},
                    onRecordUpiSelection = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("Verification in Progress").assertIsDisplayed()
        composeRule.onNodeWithTag("payment_order_qr_card").assertDoesNotExist()
    }
}
