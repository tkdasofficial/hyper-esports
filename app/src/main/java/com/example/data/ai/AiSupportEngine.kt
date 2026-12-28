package com.example.data.ai

import java.util.Locale
import kotlin.math.abs

/**
 * Abstraction for generating support replies so cloud AI can be swapped in
 * later while keyword-based smart help works instantly offline and online.
 */
interface AiSupportEngine {
    val isLiveAiEnabled: Boolean
    fun reply(query: String, context: AiSupportContext, history: List<AiChatMessage>): AiSupportReply
}

private data class KeywordRule(
    val id: String,
    val topic: String,
    val phrases: List<String> = emptyList(),
    val primaryKeywords: List<String> = emptyList(),
    val secondaryKeywords: List<String> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val buildResponse: (AiSupportContext) -> String
)

private data class ScoredCandidate(
    val topic: String,
    val score: Int,
    val matchedWords: List<String>,
    val body: String,
    val suggestions: List<String>
)

/**
 * Weighted keyword-detection support engine that inspects custom user questions,
 * normalizes synonyms/slang/typos, scores both built-in knowledge topics and live
 * Supabase FAQs, and handles compound multi-topic questions transparently.
 */
class LocalTemplateSupportEngine : AiSupportEngine {
    override val isLiveAiEnabled: Boolean = false

    override fun reply(
        query: String,
        context: AiSupportContext,
        history: List<AiChatMessage>
    ): AiSupportReply {
        val rawCleaned = query.trim()
        val normalized = normalizeQuery(rawCleaned)
        val tokens = tokenize(normalized)
        val firstName = context.playerName.trim().split(" ").firstOrNull().orEmpty().ifBlank {
            context.ign.ifBlank { "Player" }
        }

        if (tokens.isEmpty()) {
            return AiSupportReply(
                text = "Type a question using keywords like \"slots\", \"wallet\", \"withdraw\", \"team\", \"match format\", or \"fair play\" and I'll find the best answer right away.",
                source = AiResponseSource.TEMPLATE,
                quickSuggestions = listOf("Slots & Joining", "Wallet & Winnings", "Team Setup", "Fair Play"),
                matchedTopic = "Guide",
                matchedKeywords = emptyList()
            )
        }

        // Fast greeting detection for short greetings only
        if (tokens.size <= 3 && tokens.any { it in GREETING_WORDS }) {
            return AiSupportReply(
                text = "Hey $firstName! Ask me any custom question — I scan your keywords to give instant answers on tournament slots, wallet winnings, withdrawals, single-match rules, teams, login, and fair play.",
                source = AiResponseSource.TEMPLATE,
                quickSuggestions = listOf("Slots & Joining", "Wallet & Winnings", "Match Format", "Team Setup"),
                matchedTopic = "Welcome",
                matchedKeywords = tokens.filter { it in GREETING_WORDS }.take(2)
            )
        }

        // Score live Supabase FAQs dynamically
        val faqCandidates = scoreFaqs(normalized, tokens, context.faqAnswers)

        // Score built-in weighted keyword rules
        val ruleCandidates = RULES.mapNotNull { rule ->
            scoreRule(rule, normalized, tokens, context)
        }

        val allRanked = (faqCandidates + ruleCandidates)
            .sortedByDescending { it.score }

        val top = allRanked.firstOrNull()
        if (top == null || top.score < MIN_MATCH_SCORE) {
            return AiSupportReply(
                text = "I couldn't find an exact keyword match for \"$rawCleaned\".\n\nTry mentioning one of these keywords:\n• Slots / Join / Register\n• Wallet / Winning / Withdraw / Deposit / Refund\n• Format / Single Match / Squad / Solo / Duo\n• Team / Code / Invite / Roster\n• Hack / Emulator / Dispute / Fair Play\n• Login / OTP / Profile / IGN / UID\n\nOr go back to Help & Support to submit a ticket for human staff.",
                source = AiResponseSource.TEMPLATE,
                quickSuggestions = listOf("Slots & Joining", "Wallet & Winnings", "Team Setup", "Human Support"),
                matchedTopic = "No Match",
                matchedKeywords = emptyList()
            )
        }

        // Support compound questions when a second distinct topic also matches strongly
        val second = allRanked.drop(1).firstOrNull { cand ->
            cand.topic != top.topic &&
                cand.score >= SECONDARY_MIN_SCORE &&
                cand.score * 10 >= top.score * 5
        }

        val combinedText = if (second != null) {
            "${top.body}\n\n— Also about ${second.topic} —\n${second.body}"
        } else {
            top.body
        }

        val mergedKeywords = (top.matchedWords + second?.matchedWords.orEmpty())
            .distinct()
            .take(5)

        val mergedSuggestions = (top.suggestions + second?.suggestions.orEmpty())
            .distinct()
            .take(4)
            .ifEmpty { listOf("Slots & Joining", "Wallet & Winnings", "Human Support") }

        val topicLabel = if (second != null) "${top.topic} + ${second.topic}" else top.topic

        return AiSupportReply(
            text = combinedText,
            source = AiResponseSource.TEMPLATE,
            quickSuggestions = mergedSuggestions,
            matchedTopic = topicLabel,
            matchedKeywords = mergedKeywords
        )
    }

    private fun scoreFaqs(
        normalized: String,
        tokens: List<String>,
        faqs: List<Pair<String, String>>
    ): List<ScoredCandidate> {
        if (faqs.isEmpty()) return emptyList()
        return faqs.mapNotNull { (question, answer) ->
            val qNorm = normalizeQuery(question)
            val qTokens = tokenize(qNorm).filter { it.length >= 3 && it !in STOP_WORDS }.toSet()
            if (qTokens.isEmpty()) return@mapNotNull null
            var score = 0
            val matched = mutableListOf<String>()
            if (normalized.length >= 8 && qNorm.contains(normalized)) {
                score += 10
                matched.add(normalized.take(24))
            }
            for (token in tokens) {
                if (token in STOP_WORDS || token.length < 3) continue
                when {
                    token in qTokens -> {
                        score += 4
                        matched.add(token)
                    }
                    token.length >= 4 && qTokens.any { it.startsWith(token) || token.startsWith(it) } -> {
                        score += 2
                        matched.add(token)
                    }
                }
            }
            if (score >= 6) {
                ScoredCandidate(
                    topic = "FAQ",
                    score = score + 1, // slight edge when admin FAQ explicitly matches
                    matchedWords = matched.distinct().take(4),
                    body = "$answer\n\n(Matched FAQ: \"$question\")",
                    suggestions = listOf("Slots & Joining", "Wallet & Winnings", "Human Support")
                )
            } else {
                null
            }
        }
    }

    private fun scoreRule(
        rule: KeywordRule,
        normalized: String,
        tokens: List<String>,
        context: AiSupportContext
    ): ScoredCandidate? {
        var score = 0
        val matched = mutableListOf<String>()

        for (phrase in rule.phrases) {
            if (normalized.contains(phrase)) {
                score += PHRASE_WEIGHT
                matched.add(phrase)
            }
        }

        for (kw in rule.primaryKeywords) {
            when {
                tokens.any { it == kw } -> {
                    score += PRIMARY_WEIGHT
                    matched.add(kw)
                }
                kw.length >= 4 && tokens.any { it.length >= 4 && (it.startsWith(kw) || kw.startsWith(it)) } -> {
                    score += SECONDARY_WEIGHT
                    matched.add(kw)
                }
                kw.length >= 5 && tokens.any { it.length >= 5 && isWithinEditDistanceOne(it, kw) } -> {
                    score += FUZZY_WEIGHT
                    matched.add(kw)
                }
            }
        }

        for (kw in rule.secondaryKeywords) {
            when {
                tokens.any { it == kw } -> {
                    score += SECONDARY_WEIGHT
                    matched.add(kw)
                }
                kw.length >= 4 && tokens.any { it.length >= 4 && (it.startsWith(kw) || kw.startsWith(it)) } -> {
                    score += PREFIX_WEIGHT
                    matched.add(kw)
                }
            }
        }

        if (score <= 0) return null
        return ScoredCandidate(
            topic = rule.topic,
            score = score,
            matchedWords = matched.distinct().take(4),
            body = rule.buildResponse(context),
            suggestions = rule.suggestions
        )
    }

    private fun normalizeQuery(input: String): String {
        var text = input.lowercase(Locale.getDefault())
            .replace("₹", " inr ")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        // Expand common gaming & support abbreviations / typos before tokenizing
        SYNONYMS.forEach { (alias, canonical) ->
            text = text.replace(Regex("\\b$alias\\b"), canonical)
        }
        return text
    }

    private fun tokenize(normalized: String): List<String> =
        normalized.split(" ").filter { it.isNotBlank() }

    private fun isWithinEditDistanceOne(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        if (a == b) return true
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++
                j++
            } else {
                edits++
                if (edits > 1) return false
                when {
                    a.length > b.length -> i++
                    b.length > a.length -> j++
                    else -> {
                        i++
                        j++
                    }
                }
            }
        }
        if (i < a.length || j < b.length) edits++
        return edits <= 1
    }

    companion object {
        private const val PHRASE_WEIGHT = 6
        private const val PRIMARY_WEIGHT = 4
        private const val SECONDARY_WEIGHT = 2
        private const val FUZZY_WEIGHT = 2
        private const val PREFIX_WEIGHT = 1
        private const val MIN_MATCH_SCORE = 3
        private const val SECONDARY_MIN_SCORE = 4

        private val GREETING_WORDS = setOf("hi", "hello", "hey", "yo", "hola", "namaste", "hii", "helo")

        private val STOP_WORDS = setOf(
            "the", "and", "for", "this", "that", "with", "from", "what", "when", "where",
            "your", "have", "does", "cant", "will", "about", "there", "their", "help",
            "please", "need", "show", "want", "tell", "like", "make", "just", "how",
            "can", "you", "are", "was", "not", "but", "why", "who", "its", "get"
        )

        private val SYNONYMS = listOf(
            "ff" to "free fire",
            "bgmi" to "game",
            "wdraw" to "withdraw",
            "withdrw" to "withdraw",
            "withdrawl" to "withdraw",
            "cashout" to "withdraw",
            "payout" to "withdraw",
            "bal" to "balance",
            "walet" to "wallet",
            "amt" to "amount",
            "rs" to "inr",
            "rupee" to "inr",
            "rupees" to "inr",
            "paise" to "inr",
            "tm8" to "teammate",
            "tm" to "team",
            "reg" to "register",
            "registr" to "register",
            "jion" to "join",
            "tournment" to "tournament",
            "tourny" to "tournament",
            "pwd" to "password",
            "pass" to "password",
            "txn" to "transaction",
            "tx" to "transaction",
            "acc" to "account",
            "acct" to "account",
            "notif" to "notification",
            "lb" to "leaderboard",
            "admin" to "staff",
            "mod" to "staff",
            "owner" to "staff",
            "cheater" to "cheat",
            "hacker" to "hack",
            "aimbot" to "hack",
            "script" to "hack",
            "panel" to "hack",
            "pc" to "emulator"
        )

        private val RULES = listOf(
            KeywordRule(
                id = "withdraw",
                topic = "Withdrawals",
                phrases = listOf("how to withdraw", "withdraw money", "withdraw winning", "payout time", "bank transfer"),
                primaryKeywords = listOf("withdraw", "withdrawal", "upi", "bank", "redeem", "payout"),
                secondaryKeywords = listOf("winning", "pending", "hours", "wallet", "inr"),
                suggestions = listOf("Wallet Balance", "Refund & Failed Payment", "Human Support"),
                buildResponse = { ctx ->
                    "You can withdraw from your Winning Balance (currently ₹${ctx.walletWinningInr}). Deposit funds are strictly for tournament entry fees.\n\nGo to Wallet → Withdraw, enter your amount and verified UPI details. Most withdrawals are reviewed within 24 hours."
                }
            ),
            KeywordRule(
                id = "deposit",
                topic = "Deposits",
                phrases = listOf("add money", "add cash", "add funds", "how to deposit", "deposit money"),
                primaryKeywords = listOf("deposit", "topup", "recharge", "pay"),
                secondaryKeywords = listOf("wallet", "upi", "entry", "inr", "money", "cash"),
                suggestions = listOf("Wallet Balance", "Refund & Failed Payment", "Slots & Joining"),
                buildResponse = { ctx ->
                    "To add funds for entry fees, open Wallet → Deposit and choose your amount. Your current Deposit Balance is ₹${ctx.walletDepositInr} (Total Wallet: ₹${ctx.walletTotalInr}).\n\nIf a deposit stays pending after payment, submit a Support Ticket under Payment & Wallet with your reference ID."
                }
            ),
            KeywordRule(
                id = "wallet_winnings",
                topic = "Wallet & Winnings",
                phrases = listOf("wallet shows 0", "balance is 0", "prize not added", "winning not received", "didn't get prize"),
                primaryKeywords = listOf("wallet", "balance", "winning", "winnings", "prize", "reward", "earning", "earnings"),
                secondaryKeywords = listOf("won", "win", "inr", "money", "missing", "zero", "0", "credited"),
                suggestions = listOf("Withdrawals", "Deposits", "Human Support"),
                buildResponse = { ctx ->
                    "Your live Hyper Wallet breakdown:\n• Total Balance: ₹${ctx.walletTotalInr}\n• Deposit Balance: ₹${ctx.walletDepositInr}\n• Winning Balance: ₹${ctx.walletWinningInr}\n\nVerified match winnings credit directly to Winning Balance. If a completed match win is missing, submit a Support Ticket under Payment & Wallet with the match title."
                }
            ),
            KeywordRule(
                id = "refund",
                topic = "Refund & Payments",
                phrases = listOf("money deducted", "amount deducted", "payment failed", "get refund", "cancel entry"),
                primaryKeywords = listOf("refund", "deducted", "debited", "failed", "stuck", "transaction", "cancel"),
                secondaryKeywords = listOf("payment", "pending", "fee", "entry", "wallet", "inr"),
                suggestions = listOf("Wallet & Winnings", "Human Support", "Slots & Joining"),
                buildResponse = { _ ->
                    "If an entry fee or deposit was deducted but failed to confirm, check Wallet → Transactions for its reference ID.\n\nSubmit a Support Ticket under Payment & Wallet with the transaction reference and match name so staff can verify and refund promptly."
                }
            ),
            KeywordRule(
                id = "hspvrs_verification",
                topic = "Payment Verification",
                phrases = listOf(
                    "source not verified", "unrecognized app", "share receipt", "timestamp mismatch",
                    "time mismatch", "duplicate utr", "reconciliation pending", "account restricted",
                    "wallet restricted", "wallet frozen", "manual review", "receipt rejected",
                    "gallery upload", "assisted upload", "payment reversed"
                ),
                primaryKeywords = listOf(
                    "utr", "rrn", "receipt", "screenshot", "reconciliation", "reconciled",
                    "evidence", "timestamp", "duplicate", "restricted", "frozen", "reversed"
                ),
                secondaryKeywords = listOf("verify", "verification", "pending", "expired", "source", "gpay", "phonepe", "paytm", "bhim"),
                suggestions = listOf("Wallet & Winnings", "Deposits", "Human Support"),
                buildResponse = { _ ->
                    "Every payment deposit is verified by our backend before your wallet balance updates — Friday cannot approve, credit, reverse, or lift account restrictions automatically.\n\n" +
                        "• Pending / Reconciliation Pending: Waiting for final confirmation against the payment record (typically 24 hrs).\n" +
                        "• Unrecognized or Unverified Source: Always share receipts directly from your official UPI app (BHIM, Google Pay, PhonePe, Paytm).\n" +
                        "• Time / Reference Mismatch or Duplicate UTR: Submit the exact 12-digit UTR for manual review; duplicate references cannot be reused across orders.\n" +
                        "• Expired Order with Completed Payment: You may upload a receipt image via Support Assistant as manually supplied evidence (est. 24–48 hrs).\n" +
                        "• Temporarily Restricted / Reversed: Contact Human Support with your Order ID if you need a review."
                }
            ),
            KeywordRule(
                id = "slots_joining",
                topic = "Slots & Joining",
                phrases = listOf("someone joined", "already joined", "ghost slot", "how to join", "not joined", "slot count", "slot bug"),
                primaryKeywords = listOf("slot", "slots", "join", "register", "registration", "seat", "spot", "occupied"),
                secondaryKeywords = listOf("empty", "full", "participant", "someone", "player", "count", "free"),
                suggestions = listOf("Match Format", "Team Setup", "Wallet & Winnings"),
                buildResponse = { ctx ->
                    "Slot counters reflect real confirmed registrations only — if nobody has joined a tournament, its slot count strictly shows 0.\n\nTo join an upcoming match:\n1. Open the tournament card.\n2. Review Teams/Players and Rules.\n3. Tap JOIN NOW to reserve your slot.\n\nYou currently have ${ctx.joinedMatchCount} registered match${if (ctx.joinedMatchCount == 1) "" else "es"}."
                }
            ),
            KeywordRule(
                id = "match_format",
                topic = "Match Format",
                phrases = listOf("how many matches", "multiple matches", "single match", "prize distribution", "dynamic tab", "teams tab"),
                primaryKeywords = listOf("format", "round", "rounds", "multiple", "single", "mode", "br", "cs", "lw", "bermuda", "kalahari", "purgatory"),
                secondaryKeywords = listOf("tournament", "match", "distribution", "prize", "tab", "squad", "solo", "duo"),
                suggestions = listOf("Slots & Joining", "Team Setup", "Fair Play"),
                buildResponse = { _ ->
                    "Every Hyper eSports tournament follows a strict single-match format: 1 tournament = 1 match = 1 prize pool.\n\nParticipant tabs are dynamic: Squad matches show squad names under \"Teams\", while Solo and Duo matches show \"Players\"."
                }
            ),
            KeywordRule(
                id = "teams",
                topic = "Team & Squad Setup",
                phrases = listOf("create team", "join team", "team code", "change leader", "invite player", "leave team", "kick member"),
                primaryKeywords = listOf("team", "squad", "duo", "solo", "teammate", "roster", "invite", "leader", "disband", "code"),
                secondaryKeywords = listOf("create", "join", "leave", "kick", "member", "players", "request"),
                suggestions = listOf("Slots & Joining", "Match Format", "Fair Play"),
                buildResponse = { ctx ->
                    val statusLine = if (!ctx.teamName.isNullOrBlank()) {
                        "You're currently in team \"${ctx.teamName}\"."
                    } else {
                        "You're not in a team yet — go to Profile → Teams to create one or join with a team code."
                    }
                    "$statusLine\n\nLeaders can invite teammates, accept join requests, transfer leadership, or update visibility in Team Settings. Make sure every player's IGN and UID match before joining."
                }
            ),
            KeywordRule(
                id = "fair_play",
                topic = "Fair Play & Disputes",
                phrases = listOf("report hacker", "report player", "match dispute", "wrong result", "cheating player"),
                primaryKeywords = listOf("hack", "cheat", "emulator", "fair", "ban", "banned", "dispute", "report", "scam", "teaming", "exploit"),
                secondaryKeywords = listOf("rule", "rules", "disqualified", "suspicious", "result", "proof", "video"),
                suggestions = listOf("Human Support", "Match Format", "Slots & Joining"),
                buildResponse = { _ ->
                    "Fair Play is strictly enforced: emulators, scripts, hacks, exploits, and teaming lead to instant disqualification.\n\nTo report a player or dispute a result, submit a Support Ticket with the match title, player IGN, and details."
                }
            ),
            KeywordRule(
                id = "room_details",
                topic = "Room Details",
                phrases = listOf("room id", "room password", "custom room", "where is room", "room details"),
                primaryKeywords = listOf("room", "password", "credentials"),
                secondaryKeywords = listOf("custom", "id", "details", "join", "match"),
                suggestions = listOf("Slots & Joining", "Notifications", "Human Support"),
                buildResponse = { _ ->
                    "Once an admin publishes Room ID and Password, they appear inside My Matches and Tournament Details for confirmed participants only.\n\nRoom credentials stay hidden until published and are automatically removed after the match is completed."
                }
            ),
            KeywordRule(
                id = "profile_ign",
                topic = "Profile & IGN/UID",
                phrases = listOf("change ign", "change uid", "update profile", "edit name", "game uid", "in game name"),
                primaryKeywords = listOf("ign", "uid", "profile", "username", "free", "fire", "dob", "age", "name"),
                secondaryKeywords = listOf("change", "update", "edit", "save", "wrong", "id", "game"),
                suggestions = listOf("Login & Account", "Team Setup", "Fair Play"),
                buildResponse = { ctx ->
                    val currentIgn = ctx.ign.ifBlank { "not set" }
                    "Your current IGN is \"$currentIgn\". To update your In-Game Name, Free Fire UID, or profile info, open Profile → Player Details and save.\n\nAlways enter the exact IGN and UID you use inside Free Fire MAX."
                }
            ),
            KeywordRule(
                id = "auth_login",
                topic = "Login & Account",
                phrases = listOf("cant login", "otp not received", "google sign in", "sign out", "logout", "verify email"),
                primaryKeywords = listOf("login", "signin", "signup", "otp", "email", "google", "logout", "account", "verify", "verification"),
                secondaryKeywords = listOf("code", "resend", "expired", "failed", "sign", "auth", "session"),
                suggestions = listOf("Profile & IGN/UID", "Human Support"),
                buildResponse = { _ ->
                    "Hyper eSports supports verified Email OTP (8-digit code) and Google Sign-In.\n\nIf an OTP hasn't arrived, check Spam/Promotions and tap Resend after the timer finishes. To switch accounts, use Sign Out inside Profile or Settings."
                }
            ),
            KeywordRule(
                id = "theme_perf",
                topic = "Theme & Performance",
                phrases = listOf("dark mode", "light mode", "system theme", "app lagging", "low end", "app slow", "app crash"),
                primaryKeywords = listOf("theme", "dark", "light", "system", "lag", "slow", "crash", "fps", "memory", "ram", "bug", "setting", "settings"),
                secondaryKeywords = listOf("mode", "appearance", "color", "battery", "device", "freeze", "phone"),
                suggestions = listOf("Profile & IGN/UID", "Human Support"),
                buildResponse = { _ ->
                    "Switch between System, Light, and Dark monochrome themes anytime in Profile → Settings.\n\nLow-end devices automatically use reduced image caching, no extra glow/shadow layers, lighter typing animations, and slower background polling to keep performance smooth."
                }
            ),
            KeywordRule(
                id = "leaderboard",
                topic = "Leaderboard & Stats",
                phrases = listOf("how rank works", "my rank", "not on leaderboard", "win stats"),
                primaryKeywords = listOf("leaderboard", "rank", "ranking", "rankings", "stats", "points", "mvp", "kills", "score"),
                secondaryKeywords = listOf("top", "podium", "overall", "wins", "matches", "played"),
                suggestions = listOf("Wallet & Winnings", "Match Format"),
                buildResponse = { _ ->
                    "Leaderboards rank players based on verified completed match results. Open the Leaderboard tab to filter categories and view the top 3 podium plus your stats."
                }
            ),
            KeywordRule(
                id = "notifications",
                topic = "Notifications",
                phrases = listOf("not getting notification", "turn off alert", "mute notification"),
                primaryKeywords = listOf("notification", "notifications", "alert", "alerts", "reminder", "reminders", "bell", "push"),
                secondaryKeywords = listOf("mute", "off", "on", "setting", "update", "match"),
                suggestions = listOf("Theme & Performance", "Slots & Joining"),
                buildResponse = { _ ->
                    "Tap the bell icon on any main tab to view your latest alerts and mark them read. You can customize notification toggles in Profile → Settings."
                }
            ),
            KeywordRule(
                id = "entry_fee",
                topic = "Entry Fees",
                phrases = listOf("free match", "free tournament", "entry fee", "how much cost"),
                primaryKeywords = listOf("fee", "fees", "cost", "price", "entry", "paid", "free"),
                secondaryKeywords = listOf("join", "wallet", "inr", "tournament", "match"),
                suggestions = listOf("Slots & Joining", "Deposits", "Wallet & Winnings"),
                buildResponse = { _ ->
                    "Each tournament displays its entry fee on the card (either FREE or an INR amount). Paid entries deduct from your Deposit Balance first, then Winning Balance if needed."
                }
            ),
            KeywordRule(
                id = "human_support",
                topic = "Human Support",
                phrases = listOf("talk to human", "real person", "customer care", "submit ticket", "need staff"),
                primaryKeywords = listOf("ticket", "human", "agent", "staff", "contact", "complaint", "escalate", "support", "issue", "problem"),
                secondaryKeywords = listOf("help", "care", "call", "email", "resolve", "response"),
                suggestions = listOf("Wallet & Winnings", "Fair Play", "Refund & Payments"),
                buildResponse = { _ ->
                    "For account-specific reviews, payment checks, or match disputes, go back to Help & Support and submit a ticket under \"New Request\". Include your match title, IGN, and a brief description so staff can respond directly."
                }
            )
        )
    }
}
