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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.data.model.MAX_TEAM_LOGO_BYTES
import com.example.data.model.MAX_TEAM_MEMBERS
import com.example.data.model.TeamRole
import com.example.data.model.TeamVisibility
import com.example.ui.theme.HyperTheme

/**
 * Blueprint rounded-square team avatar displaying an uploaded logo URI via Coil,
 * or a crisp high-contrast monogram fallback when unavailable.
 */
@Composable
fun TeamLogoAvatar(
    logoUri: String?,
    teamName: String,
    size: Dp = 44.dp,
    highlightBorder: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = CircleShape
    val borderColor = if (highlightBorder) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
    else HyperTheme.colors.subtleDivider

    var loadFailed by remember(logoUri) { mutableStateOf(false) }

    if (logoUri.isNullOrBlank() || loadFailed) {
        MonogramAvatarTile(
            label = teamName.ifBlank { "SQ" },
            size = size,
            inverted = highlightBorder,
            cornerRadius = size / 2,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(HyperTheme.colors.deepSurface)
                .border(1.dp, borderColor, shape),
            contentAlignment = Alignment.Center
        ) {
            val context = LocalContext.current
            val sizePx = with(LocalDensity.current) { size.roundToPx() }
            val imageRequest = remember(context, logoUri, sizePx) {
                ImageRequest.Builder(context)
                    .data(Uri.parse(logoUri))
                    .size(sizePx)
                    .precision(Precision.INEXACT)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = "$teamName logo",
                contentScale = ContentScale.Crop,
                onError = { loadFailed = true },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
            )
        }
    }
}

/**
 * Blueprint rounded-rectangle Team Code badge with independent >= 48.dp Copy touch target.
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
        color = HyperTheme.colors.elevatedSurface,
        border = BorderStroke(1.dp, HyperTheme.colors.subtleDivider),
        modifier = modifier
            .height(48.dp)
            .clickable(role = Role.Button) {
                clipboard.setText(AnnotatedString(code))
                onCopied("Team Code copied: $code")
            }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = code.uppercase(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "Copy team code",
                tint = HyperTheme.colors.mutedText,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
fun TeamRoleBadge(role: TeamRole) {
    val isLeader = role == TeamRole.LEADER
    MicroTagBadge(
        text = role.label,
        inverted = isLeader,
        textColor = if (isLeader) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.mutedText,
        bgColor = if (isLeader) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface
    )
}

@Composable
fun TeamVisibilityPill(visibility: TeamVisibility) {
    MicroTagBadge(
        text = visibility.label,
        inverted = false,
        textColor = if (visibility == TeamVisibility.PRIVATE) MaterialTheme.colorScheme.onSurface
        else HyperTheme.colors.supportingText,
        bgColor = HyperTheme.colors.deepSurface
    )
}

@Composable
fun TeamMemberCountPill(
    memberCount: Int,
    maxMembers: Int = MAX_TEAM_MEMBERS
) {
    val isFull = memberCount >= maxMembers
    MicroTagBadge(
        text = "$memberCount/$maxMembers",
        inverted = isFull,
        textColor = if (isFull) MaterialTheme.colorScheme.onPrimary else HyperTheme.colors.supportingText,
        bgColor = if (isFull) MaterialTheme.colorScheme.primary else HyperTheme.colors.elevatedSurface
    )
}

/**
 * Zero-permission Android Photo Picker row for selecting, previewing, changing, or removing a Team Logo.
 * Validates supported image MIME type and max file size (100 KB).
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
            onValidationError("Image must be 100 KB or smaller.")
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
            teamName = teamName.ifBlank { "SQ" },
            size = 80.dp,
            highlightBorder = true
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HyperSecondaryButton(
                text = if (logoUri.isNullOrBlank()) "Upload Logo" else "Change Logo",
                leadingIcon = Icons.Filled.PhotoLibrary,
                height = 48.dp,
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
                    containerColor = HyperTheme.colors.elevatedSurface,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    testTag = "team_logo_remove_button"
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        } else {
            Text(
                text = "Optional • JPG, PNG, or WEBP up to 100 KB",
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
    val initials = label.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .let { words ->
            if (words.size >= 2) "${words[0].first()}${words[1].first()}"
            else label.trim().take(2)
        }
        .uppercase()
        .ifEmpty { "PL" }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isLeader) MaterialTheme.colorScheme.primary else HyperTheme.colors.deepSurface)
            .border(
                1.dp,
                if (isLeader) MaterialTheme.colorScheme.primary else HyperTheme.colors.subtleDivider,
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Black
            ),
            color = if (isLeader) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        )
    }
}
