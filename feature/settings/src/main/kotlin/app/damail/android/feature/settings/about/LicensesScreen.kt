package app.damail.android.feature.settings.about

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.GroupItem
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.util.openUrl
import app.damail.android.feature.settings.ExternalIcon
import app.damail.android.feature.settings.FirstCardGap
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.endSpace

/** Static list of the open-source libraries the app is built on (see [OpenSourceLibraries]). */
@Composable
fun LicensesScreen() {
    val context = LocalContext.current
    PageScaffold(title = stringResource(R.string.settings_licenses), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            itemsIndexed(OpenSourceLibraries, key = { _, it -> it.name }, contentType = { _, _ -> "library" }) { index, library ->
                val first = index == 0
                val last = index == OpenSourceLibraries.lastIndex
                GroupItem(first, last, Modifier.padding(top = if (first) FirstCardGap else 0.dp)) {
                    GroupRow(
                        title = library.name,
                        summary = library.license,
                        divider = !last,
                        onClick = { context.openUrl(library.url) },
                        trailing = { ExternalIcon() },
                    )
                }
            }
            endSpace()
        }
    }
}
