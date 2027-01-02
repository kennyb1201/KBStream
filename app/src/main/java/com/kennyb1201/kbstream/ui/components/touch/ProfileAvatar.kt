package com.kennyb1201.kbstream.ui.components.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.reporting.AvatarRenderDiagnostics
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.decoderArbiter
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.delay

/** Failed avatar decodes retry later instead of pinning initials for the session. */
internal const val AVATAR_FAILED_RETRY_MS = 15_000L

/** Bounded automatic retries; after this the initials fallback is final until the URL changes. */
internal const val AVATAR_MAX_RETRIES = 3

/**
 * The shared profile avatar token: custom image first, then the palette
 * initial, then the manage glyph. Used by the phone picker and bottom bar.
 */
@Composable
fun KBProfileAvatar(
    name: String,
    avatarIndex: Int,
    customAvatarUrl: String?,
    size: Dp,
    ringWidth: Dp = 0.dp
) {
    val avatarKind = AvatarRenderDiagnostics.kindOf(customAvatarUrl)
    var avatarAttempt by remember(customAvatarUrl) { mutableStateOf(0) }
    var avatarFailed by remember(customAvatarUrl, avatarAttempt) { mutableStateOf(false) }
    // Register before the AsyncImage request is composed so the avatar lane
    // is already decided when Coil's interceptor first sees the request.
    remember(customAvatarUrl) {
        decoderArbiter.noteAvatarUrl(customAvatarUrl)
        Unit
    }
    LaunchedEffect(customAvatarUrl, avatarFailed, avatarAttempt) {
        if (avatarFailed && customAvatarUrl != null && avatarAttempt < AVATAR_MAX_RETRIES) {
            delay(AVATAR_FAILED_RETRY_MS)
            AvatarRenderDiagnostics.recordRetry()
            avatarAttempt += 1
        }
    }
    key(customAvatarUrl, avatarAttempt) {
        when {
            customAvatarUrl != null && !avatarFailed -> AsyncImage(
                model = customAvatarUrl,
                contentDescription = null,
                onSuccess = { AvatarRenderDiagnostics.recordSuccess(avatarKind) },
                onError = {
                    AvatarRenderDiagnostics.recordError(avatarKind)
                    avatarFailed = true
                },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .border(width = ringWidth, color = KBTextHi, shape = CircleShape)
            )

            avatarIndex >= 0 || customAvatarUrl != null -> {
            val (bg, fg) = ProfileManager.AVATAR_COLORS[
                avatarIndex.coerceIn(0, ProfileManager.AVATAR_COUNT - 1)
            ]
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(Color(bg))
                    .border(width = ringWidth, color = KBTextHi, shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(1).uppercase(),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = (size.value * 0.36f).sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = Color(fg),
                    maxLines = 1
                )
            }
        }

            else -> Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_profile_manage),
                    contentDescription = stringResource(R.string.profile_picker_manage_description),
                    tint = KBTextLo,
                    modifier = Modifier.size(size * 0.4f)
                )
            }
        }
    }
}
