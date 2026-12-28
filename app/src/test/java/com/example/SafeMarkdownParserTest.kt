package com.example

import com.example.data.ai.AiChatMessage
import com.example.data.ai.AiChatRole
import com.example.data.ai.AiResponseSource
import com.example.data.ai.SupportActionCard
import com.example.data.ai.SupportBootstrap
import com.example.ui.components.MarkdownBlock
import com.example.ui.components.SafeMarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeMarkdownParserTest {

    @Test
    fun parse_handlesHeadingsParagraphsListsTablesCalloutsAndDividers() {
        val sample = """
            ## Payment Recovery
            Follow the **verified steps** below or share `HSP-12345678`.

            - Open Wallet
            * Tap expired order
            • Upload receipt

            1. Submit proof
            2. Wait for review

            | Order Status | Expected Timeline |
            | --- | --- |
            | **Pending** | 15–30 minutes |
            | Rejected | Re-check UTR |

            > **Note:** Never edit a bank screenshot.

            ---
        """.trimIndent()

        val blocks = SafeMarkdownParser.parse(sample)
        assertEquals(7, blocks.size)

        val h = blocks[0] as MarkdownBlock.Heading
        assertEquals(2, h.level)
        assertEquals("Payment Recovery", h.text)

        assertTrue(blocks[1] is MarkdownBlock.Paragraph)

        val bullets = blocks[2] as MarkdownBlock.BulletList
        assertEquals(listOf("Open Wallet", "Tap expired order", "Upload receipt"), bullets.items)

        val numbered = blocks[3] as MarkdownBlock.NumberedList
        assertEquals(listOf("1" to "Submit proof", "2" to "Wait for review"), numbered.items)

        val table = blocks[4] as MarkdownBlock.Table
        assertEquals(listOf("Order Status", "Expected Timeline"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals("15–30 minutes", table.rows[0][1])

        val callout = blocks[5] as MarkdownBlock.Callout
        assertTrue(callout.text.contains("Never edit a bank screenshot."))

        assertTrue(blocks[6] is MarkdownBlock.Divider)
    }

    @Test
    fun parse_stripsHtmlAndScriptsSafely() {
        val dirty = "Hello <script>alert('xss')</script><b>Player</b> <img src=x onerror=bad()>"
        val plain = SafeMarkdownParser.toPlainText(dirty)
        assertFalse(plain.contains("<script"))
        assertFalse(plain.contains("alert("))
        assertFalse(plain.contains("<img"))
        assertFalse(plain.contains("<b>"))
        assertTrue(plain.contains("Hello"))
        assertTrue(plain.contains("Player"))
    }

    @Test
    fun parseInline_cleansMalformedMarkdownWithoutLeakingSymbols() {
        val spans = SafeMarkdownParser.parseInline("Check **Wallet balance and *stray `HSP-999`")
        val rendered = spans.joinToString("") { it.text }
        assertFalse(rendered.contains("**"))
        assertFalse(rendered.contains("`"))
        assertFalse(rendered.contains("*"))
        assertTrue(spans.any { it.code && it.text == "HSP-999" })
    }

    @Test
    fun parseInline_preservesBoldAndCodeFlags() {
        val spans = SafeMarkdownParser.parseInline("Pay via **UPI** ref `HSP-0001` now.")
        assertTrue(spans.any { it.bold && it.text == "UPI" })
        assertTrue(spans.any { it.code && it.text == "HSP-0001" })
    }

    @Test
    fun toPlainText_omitsRawMarkdownDelimiters() {
        val md = "## Title\nUse **Wallet** for `HSP-42`\n> Important tip"
        val plain = SafeMarkdownParser.toPlainText(md)
        assertFalse(plain.contains("##"))
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("`"))
        assertFalse(plain.contains(">"))
        assertTrue(plain.contains("Title"))
        assertTrue(plain.contains("Wallet"))
        assertTrue(plain.contains("HSP-42"))
        assertTrue(plain.contains("Important tip"))
    }

    @Test
    fun fridayModels_keepUserFacingIdentityAndActionCards() {
        val boot = SupportBootstrap()
        assertEquals("Support Assistant", boot.assistantTitle)
        assertEquals("Friday", boot.engineBrand)
        assertEquals("HEAVEN", boot.engineOwner)
        assertEquals("SUPPORT", AiResponseSource.TEMPLATE.badgeLabel)

        val msg = AiChatMessage(
            id = "msg-1",
            sessionId = "sess-1",
            role = AiChatRole.ASSISTANT,
            content = "## Wallet",
            actionCards = listOf(SupportActionCard("Open Wallet", "wallet")),
            detectedLanguage = "hinglish",
            feedbackRating = 1
        )
        assertEquals(1, msg.actionCards.size)
        assertEquals("wallet", msg.actionCards.first().route)
        assertEquals("hinglish", msg.detectedLanguage)
        assertEquals(1, msg.feedbackRating)
    }
}
