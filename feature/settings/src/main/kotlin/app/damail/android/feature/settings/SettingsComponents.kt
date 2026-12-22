package app.damail.android.feature.settings

import android.widget.Toast
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Space over the first card of a page: the large title already has some under it. */
internal val FirstCardGap = 8.dp

/** A card with the gap to the one above it. Pass [top] = 0 under a `GroupHeader`, which has its own. */
@Composable
internal fun SettingsCard(modifier: Modifier = Modifier, top: Dp = GroupDefaults.Gap, content: @Composable ColumnScope.() -> Unit) {
    GroupCard(modifier.padding(top = top), content = content)
}

/** Space under the last card. */
internal fun LazyListScope.endSpace() {
    item(key = "end", contentType = "spacer") { Spacer(Modifier.height(GroupDefaults.Gap)) }
}

/** End of a row that opens the browser instead of a page. */
@Composable
internal fun ExternalIcon(contentDescription: String? = null) {
    Icon(
        DamailIcons.OpenInNew,
        contentDescription = contentDescription,
        modifier = Modifier.padding(start = 10.dp).size(20.dp),
        tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.8f),
    )
}

/** End of a row whose action is running. */
@Composable
internal fun RowSpinner() {
    InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp, modifier = Modifier.padding(start = 12.dp))
}

/** Shows [message] once as a toast, then calls [onShown] so the state can drop it. */
@Composable
internal fun ToastEffect(message: String?, onShown: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(message) {
        if (message != null) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            onShown()
        }
    }
}
