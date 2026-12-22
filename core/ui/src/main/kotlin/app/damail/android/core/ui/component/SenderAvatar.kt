package app.damail.android.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import top.yukonga.miuix.kmp.basic.Text

private val AvatarColors =
    listOf(
        Color(0xFF1677FF),
        Color(0xFF13A8A8),
        Color(0xFF52C41A),
        Color(0xFFFA8C16),
        Color(0xFFEB2F96),
        Color(0xFF722ED1),
        Color(0xFF2F54EB),
        Color(0xFFFA541C),
    )

/**
 * Domains the instance has no icon for (404). Coil does not cache failures, so without this every
 * avatar of such a sender would hit the server again. Process-wide; cleared on restart.
 */
private val missingIcons: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/**
 * Domains whose icon was shown before. Their avatars start without the letter: it would be composed and measured only to be
 * dropped in the next frame, for every row that scrolls in, even with the icon in the memory cache.
 */
private val shownIcons: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/**
 * Sender initial on a stable color; the sender's domain icon (served and cached by the instance at
 * /api/admin/icons/<domain>) replaces it once loaded.
 */
@Composable
fun SenderAvatar(name: String?, address: String?, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val label = (name?.takeIf { it.isNotBlank() } ?: address ?: "?").trim()
    val initial = label.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    val color = AvatarColors[((address ?: label).lowercase().hashCode() and 0x7fffffff) % AvatarColors.size]
    val domain = address?.substringAfter('@', "")?.lowercase()?.takeIf { it.contains('.') }
    var iconLoaded by remember(domain) { mutableStateOf(domain != null && domain in shownIcons) }
    Box(
        modifier.size(size).clip(CircleShape).background(if (iconLoaded) Color.White else color),
        contentAlignment = Alignment.Center,
    ) {
        if (!iconLoaded) Text(initial, color = Color.White, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.42f).sp)
        if (domain != null && domain !in missingIcons) {
            AsyncImage(
                model = "http://damail.invalid/api/admin/icons/$domain",
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
                onSuccess = {
                    iconLoaded = true
                    shownIcons += domain
                },
                onError = { state ->
                    iconLoaded = false
                    shownIcons -= domain
                    // Only a definite "no icon" is remembered; network errors may succeed later.
                    if ((state.result.throwable as? coil3.network.HttpException)?.response?.code == 404) missingIcons += domain
                },
            )
        }
    }
}
