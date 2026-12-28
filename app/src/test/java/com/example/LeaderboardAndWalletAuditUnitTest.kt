package com.example

import com.example.data.model.LeaderboardCategory
import com.example.data.model.LeaderboardEntry
import com.example.data.model.PlayerProfile
import com.example.data.model.Wallet
import com.example.data.payment.PaymentOrder
import com.example.data.payment.PaymentOrderStatus
import com.example.data.payment.QrCodeGenerator
import com.example.data.payment.UpiUriBuilder
import com.example.data.supabase.formatLeaderboardPoints
import com.example.data.supabase.normalizeTop100OverallLeaderboard
import com.example.data.supabase.resolvePersonalLeaderboardStanding
import com.example.data.validation.Validators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaderboardAndWalletAuditUnitTest {

    // --- PART 1: LEADERBOARD ---

    @Test
    fun leaderboard_sortsDescendingByPointsAndCapsAtTop100() {
        val raw = (1..120).map { i ->
            LeaderboardEntry(
                rank = i,
                playerName = "Player $i",
                username = "user_$i",
                points = i * 10, // intentionally ascending so sort must reverse
                wins = i % 5,
                matches = i,
                earnings = i * 100,
                category = LeaderboardCategory.OVERALL,
                isCurrentUser = i == 120
            )
        }

        val normalized = normalizeTop100OverallLeaderboard(raw)

        assertEquals(100, normalized.size)
        assertEquals(1, normalized.first().rank)
        assertEquals(1200, normalized.first().points)
        assertEquals("Player 120", normalized.first().playerName)
        assertEquals(100, normalized.last().rank)
        assertEquals(210, normalized.last().points)
        // Verify strictly non-increasing points across all 100 entries
        for (idx in 0 until normalized.lastIndex) {
            assertTrue(normalized[idx].points >= normalized[idx + 1].points)
            assertEquals(idx + 1, normalized[idx].rank)
        }
    }

    @Test
    fun leaderboard_formatsPointsWithLabelBeforeCommaFormattedValue() {
        assertEquals("PTS  0", formatLeaderboardPoints(0))
        assertEquals("PTS  0", formatLeaderboardPoints(-25))
        assertEquals("PTS  2,450", formatLeaderboardPoints(2450))
        assertEquals("PTS  1,234,567", formatLeaderboardPoints(1_234_567))
        assertFalse(formatLeaderboardPoints(2450).endsWith("PTS"))
    }

    @Test
    fun leaderboard_personalStanding_insideTop100_usesActualRowAndAvatar() {
        val entries = listOf(
            LeaderboardEntry(1, "Alpha", "alpha_u", 3000, 5, 10, 500, LeaderboardCategory.OVERALL, false, "https://cdn.example/a.png"),
            LeaderboardEntry(2, "FRIEZA HAWK", "tusharkantidas", 2450, 3, 8, 300, LeaderboardCategory.OVERALL, true, "https://cdn.example/me.png")
        )
        val profile = PlayerProfile.empty().copy(
            legalName = "Tushar Kanti Das",
            username = "tusharkantidas",
            ign = "OLD IGN",
            currentRank = 9,
            totalPoints = 100
        )

        val standing = resolvePersonalLeaderboardStanding(entries, profile)

        assertEquals(2, standing.rank)
        assertEquals("2", standing.rankLabel)
        assertEquals("FRIEZA HAWK", standing.displayName)
        assertEquals(2450, standing.points)
        assertEquals("https://cdn.example/me.png", standing.avatarUrl)
    }

    @Test
    fun leaderboard_personalStanding_outsideTop100_usesOverallRankAndDisplayNameNotUsername() {
        val profile = PlayerProfile.empty().copy(
            legalName = "Tushar Kanti Das",
            username = "tusharkantidas",
            ign = "FRIEZA HAWK",
            currentRank = 142,
            totalPoints = 820,
            avatarUrl = "https://cdn.example/p.png"
        )

        val standing = resolvePersonalLeaderboardStanding(emptyList(), profile)

        assertEquals(142, standing.rank)
        assertEquals("142", standing.rankLabel)
        assertEquals("FRIEZA HAWK", standing.displayName)
        assertNotEquals("tusharkantidas", standing.displayName)
        assertEquals(820, standing.points)
        assertEquals("https://cdn.example/p.png", standing.avatarUrl)
    }

    @Test
    fun leaderboard_personalStanding_fallsBackToLegalNameNeverUsername() {
        val profile = PlayerProfile.empty().copy(
            legalName = "Aarav Sharma",
            username = "aarav_99",
            ign = "",
            currentRank = 105,
            totalPoints = 410
        )

        val standing = resolvePersonalLeaderboardStanding(emptyList(), profile)

        assertEquals("Aarav Sharma", standing.displayName)
        assertNotEquals("aarav_99", standing.displayName)
    }

    @Test
    fun leaderboard_personalStanding_unrankedShowsNaAndZeroPoints() {
        val profile = PlayerProfile.empty().copy(
            legalName = "New Player",
            username = "new_player_handle",
            ign = "Rookie",
            currentRank = 0,
            totalPoints = 0
        )

        val standing = resolvePersonalLeaderboardStanding(emptyList(), profile)

        assertNull(standing.rank)
        assertEquals("N/A", standing.rankLabel)
        assertNotEquals("0", standing.rankLabel)
        assertEquals(0, standing.points)
        assertEquals("Rookie", standing.displayName)
    }

    // --- PART 2: QR ROUND-TRIP & ATTEMPT REGENERATION ---

    @Test
    fun qrCode_realEncodeAndDecodeRoundTripMatchesExactUpiPayload() {
        val uri = UpiUriBuilder.buildPayUri(
            upiId = "hyper.merchant@okicici",
            receiverName = "Hyper eSports Official",
            amount = 250.0,
            transactionRef = "ORD-20261228-A1"
        )
        assertNotNull(uri)

        val matrix = QrCodeGenerator.encodeBitMatrix(uri!!, size = 320)
        assertNotNull(matrix)
        val decoded = QrCodeGenerator.decodeBitMatrix(matrix!!)
        assertEquals(uri, decoded)
        assertTrue(decoded!!.contains("pa=hyper.merchant%40okicici"))
        assertTrue(decoded.contains("am=250.00"))
        assertTrue(decoded.contains("cu=INR"))
        assertTrue(decoded.contains("tr=ORD-20261228-A1"))
    }

    @Test
    fun qrCode_restartedAttemptGeneratesDistinctDecodedReference() {
        val attempt1 = UpiUriBuilder.buildPayUri("hyper.merchant@okicici", "Hyper eSports", 100.0, "ORD-900-A1")!!
        val attempt2 = UpiUriBuilder.buildPayUri("hyper.merchant@okicici", "Hyper eSports", 100.0, "ORD-900-A2")!!

        val decoded1 = QrCodeGenerator.decodeBitMatrix(QrCodeGenerator.encodeBitMatrix(attempt1, 320)!!)
        val decoded2 = QrCodeGenerator.decodeBitMatrix(QrCodeGenerator.encodeBitMatrix(attempt2, 320)!!)

        assertEquals(attempt1, decoded1)
        assertEquals(attempt2, decoded2)
        assertNotEquals(decoded1, decoded2)
        assertTrue(decoded1!!.contains("tr=ORD-900-A1"))
        assertTrue(decoded2!!.contains("tr=ORD-900-A2"))
    }

    // --- PART 2: TIMER, 2-MINUTE EXPIRY & STATUS RULES ---

    @Test
    fun paymentOrder_twoMinuteTimerAndBackgroundExpiryBehaveDeterministically() {
        val start = 1_750_000_000_000L
        val order = PaymentOrder(
            id = "ord-1",
            orderCode = "HYP-1001",
            amount = 100.0,
            receiverName = "Hyper eSports",
            upiId = "test@okbank",
            status = PaymentOrderStatus.ACTIVE,
            activeAttemptId = "att-1",
            activeAttemptCode = "HYP-1001-A1",
            timeoutSeconds = 120,
            expiresAtIso = "",
            expiresAtEpochMs = start + 120_000L,
            serverOffsetMs = 0L
        )
        assertEquals(120, order.remainingSeconds(nowLocalMs = start))
        assertFalse(order.isExpiredLocally(nowLocalMs = start + 119_000L))
        // Simulate returning from background after 2 minutes elapsed
        assertEquals(0, order.remainingSeconds(nowLocalMs = start + 125_000L))
        assertTrue(order.isExpiredLocally(nowLocalMs = start + 125_000L))
    }

    @Test
    fun paymentOrder_restartAllowedOnlyForExpiredNotTerminalOrReviewStates() {
        assertTrue(PaymentOrderStatus.EXPIRED.canRestart)
        assertFalse(PaymentOrderStatus.ACTIVE.canRestart)
        assertFalse(PaymentOrderStatus.RESTARTED.canRestart)
        assertFalse(PaymentOrderStatus.MANUAL_REVIEW_PENDING.canRestart)
        assertFalse(PaymentOrderStatus.EVIDENCE_SUBMITTED.canRestart)
        assertFalse(PaymentOrderStatus.UNDER_REVIEW.canRestart)
        assertFalse(PaymentOrderStatus.VERIFIED.canRestart)
        assertFalse(PaymentOrderStatus.CREDITED.canRestart)
        assertFalse(PaymentOrderStatus.REJECTED.canRestart)
        assertFalse(PaymentOrderStatus.CANCELLED.canRestart)
    }

    // --- PART 2: WITHDRAWAL & WALLET VALIDATION ---

    @Test
    fun withdrawalValidation_rejectsInvalidMinMaxDecimalAndInsufficientBalances() {
        assertNotNull(Validators.validateAmount("", maxBalance = 500, minAmount = 50))
        assertNotNull(Validators.validateAmount("0", maxBalance = 500, minAmount = 50))
        assertNotNull(Validators.validateAmount("-100", maxBalance = 500, minAmount = 50))
        assertNotNull(Validators.validateAmount("49", maxBalance = 500, minAmount = 50))
        assertNotNull(Validators.validateAmount("500.50", maxBalance = 1000, minAmount = 50))
        assertNotNull(Validators.validateAmount("abc", maxBalance = 500, minAmount = 50))
        assertNotNull(Validators.validateAmount("501", maxBalance = 500, minAmount = 50))
        assertNotNull(Validators.validateAmount("50001", maxBalance = minOf(60_000, 50_000), minAmount = 50))

        // Valid boundaries
        assertNull(Validators.validateAmount("50", maxBalance = 500, minAmount = 50))
        assertNull(Validators.validateAmount("500", maxBalance = 500, minAmount = 50))
        assertNull(Validators.validateAmount("50000", maxBalance = minOf(60_000, 50_000), minAmount = 50))
    }

    @Test
    fun wallet_totalBalanceAlwaysEqualsDepositPlusWinning() {
        val wallet = Wallet(depositBalance = 350, winningBalance = 650)
        assertEquals(1000, wallet.totalBalance)
    }
}
