package com.example.data.mock

import com.example.data.model.InvitationStatus
import com.example.data.model.JoinRequestStatus
import com.example.data.model.ManagedTeam
import com.example.data.model.ManagedTeamMember
import com.example.data.model.TeamInvitation
import com.example.data.model.TeamJoinRequest
import com.example.data.model.TeamRole
import com.example.data.model.TeamUserDirectoryEntry
import com.example.data.model.TeamVisibility

object TeamMockDataSource {

    val teamCodeRegex = Regex("^#[A-Z]{3}\\d{4}$")

    val bannedTeamWords = setOf("admin", "official", "hyper", "moderator", "staff")

    val initialTeams: List<ManagedTeam> = listOf(
        ManagedTeam(
            id = "team_apex",
            name = "Apex Crimson",
            code = "#APX2048",
            description = "Aggressive BR Squad grinding daily evening customs and weekend finals.",
            visibility = TeamVisibility.PUBLIC,
            requiresApproval = false,
            leaderUsername = "shadowff",
            members = listOf(
                ManagedTeamMember("shadowff", "Kabir Nair", "APX_SHADOW", "1920384756", TeamRole.LEADER, "10 Nov 2025"),
                ManagedTeamMember("ryo_rush", "Ryo Patel", "APX_RYO", "2837465019", TeamRole.MEMBER, "14 Nov 2025"),
                ManagedTeamMember("vex_ff", "Vex Rao", "APX_VEX", "4455667788", TeamRole.MEMBER, "02 Dec 2025")
            ),
            createdAt = "10 Nov 2025"
        ),
        ManagedTeam(
            id = "team_viper",
            name = "Viper Strike",
            code = "#VPR8821",
            description = "Tactical CS 4v4 and 6v6 roster. Approval required before entry.",
            visibility = TeamVisibility.PUBLIC,
            requiresApproval = true,
            leaderUsername = "viperx",
            members = listOf(
                ManagedTeamMember("viperx", "Dev Kapoor", "VPR_DEV", "3019283746", TeamRole.LEADER, "01 Nov 2025"),
                ManagedTeamMember("storm_igl", "Ansh Mehta", "VPR_STORM", "5566778899", TeamRole.MEMBER, "08 Nov 2025"),
                ManagedTeamMember("echo_ff", "Riya Sen", "VPR_ECHO", "6677889900", TeamRole.MEMBER, "20 Nov 2025"),
                ManagedTeamMember("drift_99", "Samir Joshi", "VPR_DRIFT", "7788990011", TeamRole.MEMBER, "05 Dec 2025")
            ),
            createdAt = "01 Nov 2025"
        ),
        ManagedTeam(
            id = "team_titan",
            name = "Titan Squad",
            code = "#TTN5590",
            description = "Full competitive championship roster.",
            visibility = TeamVisibility.PUBLIC,
            requiresApproval = false,
            leaderUsername = "kronos_ff",
            members = listOf(
                ManagedTeamMember("kronos_ff", "Arjun Das", "TTN_KRONOS", "8182838485", TeamRole.LEADER, "12 Oct 2025"),
                ManagedTeamMember("ace_ind", "Neel Verma", "TTN_ACE", "8283848586", TeamRole.MEMBER, "14 Oct 2025"),
                ManagedTeamMember("frost_9", "Karan Gill", "TTN_FROST", "8384858687", TeamRole.MEMBER, "19 Oct 2025"),
                ManagedTeamMember("bolt_ff", "Tarun Roy", "TTN_BOLT", "8485868788", TeamRole.MEMBER, "25 Oct 2025"),
                ManagedTeamMember("rex_pro", "Yash Malik", "TTN_REX", "8586878889", TeamRole.MEMBER, "01 Nov 2025")
            ),
            createdAt = "12 Oct 2025"
        ),
        ManagedTeam(
            id = "team_phantom",
            name = "Phantom Ops",
            code = "#PHT9001",
            description = "Private invite-only squad for scrims and ranked push.",
            visibility = TeamVisibility.PRIVATE,
            requiresApproval = false,
            leaderUsername = "reaper_ind",
            members = listOf(
                ManagedTeamMember("reaper_ind", "Vikram Singh", "PHT_REAPER", "9091929394", TeamRole.LEADER, "18 Nov 2025"),
                ManagedTeamMember("ghost_x", "Sonia Jain", "PHT_GHOST", "9192939495", TeamRole.MEMBER, "21 Nov 2025")
            ),
            createdAt = "18 Nov 2025"
        ),
        ManagedTeam(
            id = "team_nova",
            name = "Nova Wolves",
            code = "#NVX3029",
            description = "Fast-rotating Lone Wolf & BR squad welcoming sharp fraggers.",
            visibility = TeamVisibility.PUBLIC,
            requiresApproval = true,
            leaderUsername = "nova_igl",
            members = listOf(
                ManagedTeamMember("nova_igl", "Zoya Khan", "NVX_ZOYA", "3132333435", TeamRole.LEADER, "02 Dec 2025"),
                ManagedTeamMember("lynx_ff", "Aman Bose", "NVX_LYNX", "3233343536", TeamRole.MEMBER, "06 Dec 2025"),
                ManagedTeamMember("zero_aim", "Nikhil Iyer", "NVX_ZERO", "3334353637", TeamRole.MEMBER, "12 Dec 2025")
            ),
            createdAt = "02 Dec 2025"
        )
    )

    val userDirectory: List<TeamUserDirectoryEntry> = listOf(
        TeamUserDirectoryEntry("kairo_ff", "Kairo Sharma", "HX_KAIRO", "3910448215", null),
        TeamUserDirectoryEntry("zen_sniper", "Zen Mishra", "HX_ZEN", "1829403716", null),
        TeamUserDirectoryEntry("nyx_supp", "Nyx Gupta", "HX_NYX", "4019283746", null),
        TeamUserDirectoryEntry("blaze99", "Rohan Blaze", "BLZ_99", "5120394857", null),
        TeamUserDirectoryEntry("frost_igl", "Ishan Frost", "FRT_IGL", "6231405968", null),
        TeamUserDirectoryEntry("mira_cs", "Mira Shah", "MIRA_CS", "7342516079", null),
        TeamUserDirectoryEntry("shadowff", "Kabir Nair", "APX_SHADOW", "1920384756", "team_apex"),
        TeamUserDirectoryEntry("viperx", "Dev Kapoor", "VPR_DEV", "3019283746", "team_viper")
    )

    fun initialInvitations(currentUsername: String): List<TeamInvitation> = listOf(
        TeamInvitation(
            id = "inv_nova_01",
            teamId = "team_nova",
            teamName = "Nova Wolves",
            teamLogoUri = null,
            teamLeaderUsername = "nova_igl",
            memberCount = 3,
            inviteeUsername = currentUsername,
            status = InvitationStatus.PENDING,
            createdAt = "Today, 11:20 AM"
        )
    )

    val initialJoinRequests: List<TeamJoinRequest> = listOf(
        TeamJoinRequest(
            id = "jr_seed_01",
            teamId = "team_viper",
            applicantUsername = "blaze99",
            applicantDisplayName = "Rohan Blaze",
            applicantIgn = "BLZ_99",
            applicantUid = "5120394857",
            status = JoinRequestStatus.PENDING,
            createdAt = "Yesterday, 6:40 PM"
        )
    )

    fun generateTeamCode(existingCodes: Set<String>): String {
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        repeat(40) {
            val prefix = (1..3).map { letters.random() }.joinToString("")
            val digits = (1000..9999).random()
            val candidate = "#$prefix$digits"
            if (candidate !in existingCodes) return candidate
        }
        return "#HYP${(1000..9999).random()}"
    }

    fun formatShortCode(raw: String): String {
        val cleaned = raw.trim().uppercase().replace(" ", "")
        return if (cleaned.startsWith("#")) cleaned else "#$cleaned"
    }
}
