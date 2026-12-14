package app.damail.android.feature.settings

import android.widget.Toast
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** A grouped card as in miuix's settings page: 12 dp side margins, 12 dp above. */
@Composable
internal fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp), content = content)
}

/** Leading icon of a settings row (decorative: the row title says what it is). */
@Composable
internal fun RowIcon(icon: ImageVector, tint: Color = MiuixTheme.colorScheme.primary) {
    Icon(icon, contentDescription = null, tint = tint)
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
