package com.example

import com.example.data.ai.AiResponseSource
import com.example.data.ai.AiSupportContext
import com.example.data.ai.LocalTemplateSupportEngine
import com.example.data.model.SlotMember
import com.example.data.supabase.RawSlotEntry
import com.example.data.supabase.buildTournamentSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotsAndSupportUnitTest {

    @Test
    fun unjoinedTournament_hasZeroOccupiedSlots() {
        val slots = buildTournamentSlots(
            totalSlots = 12,
            memberCapacity = 4,
            entries = emptyList()
        )
        assertEquals(12, slots.size)
        assertTrue(slots.all { it.isEmpty })
        assertEquals(0, slots.count { !it.isEmpty })
    }

    @Test
    fun buildTournamentSlots_ignoresInvalidSlotNumbersAndGroupsSquad() {
        val slots = buildTournamentSlots(
            totalSlots = 4,
            memberCapacity = 4,
            entries = listOf(
                RawSlotEntry(slotNumber = 0, teamName = "Ghost", member = SlotMember("g", "Ghost")),
                RawSlotEntry(slotNumber = -2, teamName = "Bad", member = SlotMember("b", "Bad")),
                RawSlotEntry(slotNumber = 2, teamName = "Alpha Squad", member = SlotMember("u1", "AlphaOne", true)),
                RawSlotEntry(slotNumber = 2, teamName = "Alpha Squad", member = SlotMember("u2", "AlphaTwo", false))
            )
        )
        assertEquals(4, slots.size)
        assertEquals(1, slots.count { !it.isEmpty })
        assertTrue(slots[0].isEmpty)
        assertEquals("Alpha Squad", slots[1].teamName)
        assertEquals(2, slots[1].members.size)
        assertTrue(slots[2].isEmpty)
        assertTrue(slots[3].isEmpty)
    }

    @Test
    fun templateSupportEngine_isHonestAndReportsWalletContext() {
        val engine = LocalTemplateSupportEngine()
        assertFalse(engine.isLiveAiEnabled)

        val ctx = AiSupportContext(
            playerName = "Tushar",
            ign = "HyperPro",
            walletTotalInr = 3900,
            walletDepositInr = 0,
            walletWinningInr = 3900,
            joinedMatchCount = 2,
            teamName = "Omega Squad",
            faqCount = 1,
            faqAnswers = listOf(
                "How do withdrawals work?" to "Withdrawals are reviewed within 24 hours via UPI."
            )
        )

        val walletReply = engine.reply("What is my winning wallet balance?", ctx, emptyList())
        assertEquals(AiResponseSource.TEMPLATE, walletReply.source)
        assertTrue(walletReply.text.contains("₹3900"))

        val faqReply = engine.reply("How do withdrawals work right now?", ctx, emptyList())
        assertEquals(AiResponseSource.TEMPLATE, faqReply.source)
        assertTrue(faqReply.text.contains("24 hours"))
    }

    @Test
    fun keywordEngine_detectsCustomQuestionsTyposAndCompoundTopics() {
        val engine = LocalTemplateSupportEngine()
        val ctx = AiSupportContext(
            playerName = "Tushar",
            ign = "HyperPro",
            walletTotalInr = 3900,
            walletDepositInr = 500,
            walletWinningInr = 3400,
            joinedMatchCount = 3,
            teamName = "Omega Squad",
            faqCount = 0
        )

        val typoReply = engine.reply("how to withdrawl my winning rs to upi?", ctx, emptyList())
        assertEquals("Withdrawals", typoReply.matchedTopic)
        assertTrue(typoReply.text.contains("₹3400"))
        assertTrue(typoReply.matchedKeywords.isNotEmpty())

        val slotReply = engine.reply("why is a ghost slot showing someone joined?", ctx, emptyList())
        assertEquals("Slots & Joining", slotReply.matchedTopic)
        assertTrue(slotReply.text.contains("real confirmed registrations"))

        val compoundReply = engine.reply("someone using aimbot hack in my tournment and I want refund", ctx, emptyList())
        assertTrue(compoundReply.text.contains("Fair Play"))
        assertTrue(compoundReply.text.contains("refund"))

        val unknownReply = engine.reply("xyzzy qwerty foobar", ctx, emptyList())
        assertEquals("No Match", unknownReply.matchedTopic)
        assertTrue(unknownReply.text.contains("Submit a ticket", ignoreCase = true))
    }
}
