package com.example.data.mock

import com.example.data.model.GameMode
import com.example.data.model.MatchType
import com.example.data.model.PlayerProfile
import com.example.data.model.SlotMember
import com.example.data.model.SpecialFormat
import com.example.data.model.Tournament
import com.example.data.model.TournamentParticipantSlot

/**
 * Deterministic Phase 1 mock participant slot builder matching each tournament's
 * exact Game Mode, Match Type, Special Format (CS 6v6), and filledSlots/totalSlots counts.
 * Zero duplicate players, no private info exposed.
 */
object TournamentParticipantMockBuilder {

    private val mockPlayers: List<Pair<String, String>> = listOf(
        "viperx" to "VIPER_X",
        "reaper_ind" to "REAPER_IND",
        "shadowff" to "SHADOW_FF",
        "nova_strike" to "NOVA_STRIKE",
        "kronos_ff" to "KRONOS_FF",
        "blaze99" to "BLAZE_99",
        "frost_bite" to "FROST_BITE",
        "kairo_ff" to "KAIRO_X",
        "zen_sniper" to "ZEN_AWM",
        "nyx_clutch" to "NYX_OP",
        "rogue_ace" to "ROGUE_ACE",
        "titan_king" to "TITAN_K",
        "drift_ff" to "DRIFT_99",
        "storm_x" to "STORM_X",
        "ember_pro" to "EMBER_GG",
        "phantom_07" to "PHANTOM_07",
        "raptor_op" to "RAPTOR_OP",
        "cyber_wolf" to "CYBER_WOLF",
        "venom_ff" to "VENOM_IND",
        "atlas_gg" to "ATLAS_GG",
        "oryx_sniper" to "ORYX_SNIP",
        "flare_x" to "FLARE_X",
        "echo_rush" to "ECHO_RUSH",
        "blade_01" to "BLADE_01",
        "cobalt_ff" to "COBALT_FF",
        "helix_pro" to "HELIX_PRO",
        "onyx_gg" to "ONYX_GG",
        "pulse_x" to "PULSE_X",
        "spectre_ff" to "SPECTRE_FF",
        "vortex_99" to "VORTEX_99",
        "koda_rush" to "KODA_RUSH",
        "ash_ind" to "ASH_IND",
        "lynx_op" to "LYNX_OP",
        "saber_ff" to "SABER_FF",
        "ghost_21" to "GHOST_21",
        "dusk_pro" to "DUSK_PRO",
        "havoc_x" to "HAVOC_X",
        "orbit_gg" to "ORBIT_GG",
        "zenith_ff" to "ZENITH_FF",
        "falcon_op" to "FALCON_OP",
        "delta_99" to "DELTA_99",
        "iron_wolf" to "IRON_WOLF",
        "sigma_ff" to "SIGMA_FF",
        "krait_x" to "KRAIT_X",
        "bolt_ind" to "BOLT_IND",
        "aero_rush" to "AERO_RUSH",
        "nexus_gg" to "NEXUS_GG",
        "zero_01" to "ZERO_01"
    )

    private val mockTeamNames: List<String> = listOf(
        "Apex Crimson",
        "Viper Strike",
        "Titan Squad",
        "Nova Wolves",
        "Shadow Legion",
        "Obsidian Force",
        "Iron Reapers",
        "Redline Crew",
        "Ghost Protocol",
        "Phantom Unit",
        "Blaze Syndicate",
        "Storm Breakers",
        "Venom Core",
        "Apex Raiders",
        "Nightfall GG",
        "Alpha Dominion",
        "Raptor Pack",
        "Zenith Five",
        "Omega Pulse",
        "Delta Fury",
        "Flare Unit",
        "Drift Kings",
        "Cyber Fang",
        "Havoc Zero"
    )

    fun capacityFor(tournament: Tournament): Int = when {
        tournament.gameMode == GameMode.CS && tournament.specialFormat == SpecialFormat.SIX_VS_SIX -> 6
        tournament.matchType == MatchType.SOLO -> 1
        tournament.matchType == MatchType.DUO -> 2
        else -> 4
    }

    fun buildSlots(
        tournament: Tournament,
        currentProfile: PlayerProfile,
        isRegistered: Boolean
    ): List<TournamentParticipantSlot> {
        val totalSlots = tournament.totalSlots.coerceAtLeast(0)
        if (totalSlots == 0) return emptyList()

        val capacity = capacityFor(tournament)
        val filledCount = tournament.filledSlots.coerceIn(0, totalSlots)
        val seedOffset = kotlin.math.abs(tournament.id.hashCode()) % mockPlayers.size

        // Filter out current user's username so we never duplicate them
        val pool = mockPlayers.filterNot { (username, _) ->
            username.equals(currentProfile.username, ignoreCase = true)
        }
        val currentUserSlotIndex = if (isRegistered && filledCount > 0) 0 else -1

        var poolCursor = seedOffset % pool.size
        fun nextPlayer(): SlotMember {
            val idx = poolCursor % pool.size
            poolCursor++
            val (u, ign) = pool[idx]
            return SlotMember(username = u, ign = ign, isCurrentUser = false)
        }

        val usedTeamNames = mutableSetOf<String>()
        fun nextTeamName(slotIndex: Int): String {
            val base = mockTeamNames[(slotIndex + seedOffset) % mockTeamNames.size]
            return if (usedTeamNames.add(base)) base else "$base ${slotIndex + 1}"
        }

        return (0 until totalSlots).map { index ->
            val slotNumber = index + 1
            if (index >= filledCount) {
                TournamentParticipantSlot(
                    slotNumber = slotNumber,
                    teamName = null,
                    members = emptyList(),
                    capacity = capacity
                )
            } else {
                val isUserSlot = index == currentUserSlotIndex
                val userTeamName = currentProfile.team?.name?.takeIf { it.isNotBlank() }

                when (capacity) {
                    1 -> {
                        val member = if (isUserSlot) {
                            SlotMember(
                                username = currentProfile.username,
                                ign = currentProfile.ign,
                                isCurrentUser = true
                            )
                        } else {
                            nextPlayer()
                        }
                        TournamentParticipantSlot(
                            slotNumber = slotNumber,
                            teamName = null,
                            members = listOf(member),
                            capacity = 1
                        )
                    }

                    else -> {
                        // Make one non-full slot partially filled on upcoming multi-player tournaments for realistic UX
                        val memberCount = when {
                            isUserSlot && currentProfile.team != null -> {
                                val teamCount = currentProfile.team.members.size.coerceIn(1, capacity)
                                if (teamCount < capacity) teamCount else capacity
                            }
                            !isUserSlot && index == filledCount - 1 && filledCount < totalSlots && index > 0 -> {
                                (capacity - 1).coerceAtLeast(1)
                            }
                            else -> capacity
                        }

                        val members = if (isUserSlot && currentProfile.team != null) {
                            val fromTeam = currentProfile.team.members.take(capacity).mapIndexed { mIdx, tm ->
                                val isSelf = tm.ign.equals(currentProfile.ign, ignoreCase = true) || mIdx == 0
                                SlotMember(
                                    username = if (isSelf) currentProfile.username else tm.ign.lowercase().replace(" ", "_"),
                                    ign = tm.ign,
                                    isCurrentUser = isSelf
                                )
                            }
                            fromTeam
                        } else {
                            buildList {
                                if (isUserSlot) {
                                    add(
                                        SlotMember(
                                            username = currentProfile.username,
                                            ign = currentProfile.ign,
                                            isCurrentUser = true
                                        )
                                    )
                                }
                                while (size < memberCount) {
                                    add(nextPlayer())
                                }
                            }
                        }

                        val teamLabel = if (isUserSlot && userTeamName != null) {
                            usedTeamNames.add(userTeamName)
                            userTeamName
                        } else {
                            nextTeamName(index)
                        }

                        TournamentParticipantSlot(
                            slotNumber = slotNumber,
                            teamName = teamLabel,
                            members = members,
                            capacity = capacity
                        )
                    }
                }
            }
        }
    }
}
