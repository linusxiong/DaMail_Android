package app.damail.android.core.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.damail.android.core.network.DamailException
import app.damail.android.core.ui.R

/** Short user-facing text for any failure. Server messages are already localized. */
@Composable
fun Throwable.userMessage(): String = when (this) {
    is DamailException.Http -> message?.takeIf { it.isNotBlank() } ?: stringResource(R.string.common_error_server, status)
    is DamailException.Gated -> stringResource(R.string.common_error_access)
    is DamailException.Unauthorized -> stringResource(R.string.common_error_session)
    is DamailException.Network -> stringResource(R.string.common_error_network)
    is DamailException.Protocol -> stringResource(R.string.common_error_protocol)
    else -> message ?: stringResource(R.string.common_error_unknown)
}
