package com.example.ui.components

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.MAX_TEAM_LOGO_BYTES
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.TeamRole
import com.example.data.model.TeamVisibility
import com.example.ui.theme.CrimsonRed
import com.example.ui.theme.HyperTheme
import com.example.ui.theme.IceWhite

/**
 * Circular team avatar displaying an uploaded logo URI via Coil,
 * or the official Hyper eSports team icon fallback when unavailable.
 */
@Composable
fun TeamLogoAvatar(
    logoUri: String?,
    teamName: String,
    size: Dp = 44.dp,
    highlightBorder: Boolean = false,
    modifier: Modifier = Modifier
) {
    val borderColor = if (highlightBorder) {
        CrimsonRed.copy(alpha = 0.6f)
    } else {
        HyperTheme.colors.subtleDivider
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (logoUri.isNullOrBlank()) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .border(1.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (!logoUri.isNullOrBlank()) {
            AsyncImage(
                model = Uri.parse(logoUri),
                contentDescription = "$teamName logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Groups,
                contentDescription = "$teamName icon",
                tint = CrimsonRed,
                modifier = Modifier.size(size * 0.54f)
            )
        }
    }
}

/**
 * Capsule Team Code badge with independent Copy button.
 */
@Composable
fun TeamCodePill(
    code: String,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "copy_team_code_button"
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier.height(40.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = code,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Spacer(modifier = Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        clipboard.setText(AnnotatedString(code))
                        onCopied("Team Code copied: $code")
                    }
                    .testTag(testTag),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = "Copy team code",
                    tint = HyperTheme.colors.coralTint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun TeamRoleBadge(role: TeamRole) {
    val isLeader = role == TeamRole.LEADER
    HyperBadge(
        text = role.label.uppercase(),
        backgroundColor = if (isLeader) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (isLeader) MaterialTheme.colorScheme.onPrimaryContainer else HyperTheme.colors.mutedText
    )
}

@Composable
fun TeamVisibilityPill(visibility: TeamVisibility) {
    HyperBadge(
        text = visibility.label.uppercase(),
        backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (visibility == TeamVisibility.PRIVATE) HyperTheme.colors.coralTint else MaterialTheme.colorScheme.onSurface
    )
}

@Composable
fun TeamMemberCountPill(
    memberCount: Int,
    maxMembers: Int = MAX_TEAM_MEMBERS
) {
    val isFull = memberCount >= maxMembers
    HyperBadge(
        text = "$memberCount/$maxMembers",
        backgroundColor = if (isFull) CrimsonRed.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (isFull) CrimsonRed else MaterialTheme.colorScheme.onSurface
    )
}

/**
 * Zero-permission Android Photo Picker row for selecting, previewing, changing, or removing a Team Logo.
 * Validates supported image MIME type and max file size (5 MB).
 */
@Composable
fun TeamLogoPickerSection(
    logoUri: String?,
    teamName: String,
    errorMessage: String?,
    onLogoSelected: (String?) -> Unit,
    onValidationError: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val allowedMimeTypes = setOf("image/jpeg", "image/png", "image/webp")

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val mimeType = context.contentResolver.getType(uri)
        if (mimeType != null && mimeType !in allowedMimeTypes) {
            onValidationError("Use a JPG, PNG, or WEBP image.")
            return@rememberLauncherForActivityResult
        }
        val sizeBytes = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
        if (sizeBytes > MAX_TEAM_LOGO_BYTES) {
            onValidationError("Image must be 5 MB or smaller.")
            return@rememberLauncherForActivityResult
        }
        onValidationError(null)
        onLogoSelected(uri.toString())
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TeamLogoAvatar(
            logoUri = logoUri,
            teamName = teamName.ifBlank { "Team" },
            size = 84.dp,
            highlightBorder = true
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HyperSecondaryButton(
                text = if (logoUri.isNullOrBlank()) "Upload Logo" else "Change Logo",
                leadingIcon = Icons.Filled.PhotoLibrary,
                height = 40.dp,
                onClick = {
                    pickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                testTag = "team_logo_upload_button"
            )
            if (!logoUri.isNullOrBlank()) {
                HyperCircleIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "Remove logo",
                    onClick = {
                        onValidationError(null)
                        onLogoSelected(null)
                    },
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    iconTint = CrimsonRed,
                    circleSize = 40.dp,
                    testTag = "team_logo_remove_button"
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        } else {
            Text(
                text = "Optional • JPG, PNG, or WEBP up to 5 MB",
                style = MaterialTheme.typography.bodySmall,
                color = HyperTheme.colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MemberInitialAvatar(
    label: String,
    isLeader: Boolean,
    size: Dp = 40.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isLeader) CrimsonRed else MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.take(2).uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = if (isLeader) IceWhite else MaterialTheme.colorScheme.onSurface
        )
    }
}
