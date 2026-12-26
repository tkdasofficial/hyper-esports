package com.example

import com.example.data.ai.AiSupportContext
import com.example.data.ai.LocalTemplateSupportEngine
import com.example.data.model.GameMode
import com.example.data.model.MAX_TEAM_LOGO_BYTES
import com.example.data.model.MatchType
import com.example.data.model.Tournament
import com.example.data.model.TournamentStatus
import com.example.data.supabase.SupabaseRestClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditFixesUnitTest {

    @Test
    fun teamLogoLimitMatchesSupabaseBucketLimit() {
        assertEquals(SupabaseRestClient.MAX_TEAM_LOGO_BYTES.toLong(), MAX_TEAM_LOGO_BYTES)
        assertEquals(102400L, MAX_TEAM_LOGO_BYTES)
    }

    @Test
    fun supportEngineReflectsGatedRoomCredentialsLifecycle() {
        val engine = LocalTemplateSupportEngine()
        val ctx = AiSupportContext(
            playerName = "Player",
            ign = "TestIGN",
            walletTotalInr = 0,
            walletDepositInr = 0,
            walletWinningInr = 0,
            joinedMatchCount = 1,
            teamName = null,
            faqCount = 0
        )
        val reply = engine.reply("Where can I find the room id and room password?", ctx, emptyList())
        assertEquals("Room Details", reply.matchedTopic)
        assertFalse(reply.text.contains("removed from this app version", ignoreCase = true))
        assertTrue(reply.text.contains("My Matches", ignoreCase = true))
        assertTrue(reply.text.contains("completed", ignoreCase = true))
    }

    @Test
    fun tournamentRegistrationOpenDefaultsTrueAndSupportsClosedState() {
        val base = Tournament(
            id = "t-1",
            title = "Test Match",
            gameMode = GameMode.BR,
            matchType = MatchType.DUO,
            status = TournamentStatus.UPCOMING,
            entryFee = 10,
            prizePool = 100,
            totalSlots = 12,
            filledSlots = 4,
            scheduleText = "Today",
            mapName = "Bermuda",
            imageRes = 0,
            description = "",
            rules = emptyList(),
            prizeDistribution = emptyList()
        )
        assertTrue(base.registrationOpen)
        assertFalse(base.copy(registrationOpen = false).registrationOpen)
    }
}
