package app.damail.android.feature.auth

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.damail.android.core.data.session.SignInError

@Composable
internal fun SignInError.text(): String = when (this) {
    SignInError.InvalidUrl -> stringResource(R.string.auth_error_url)
    SignInError.NotDamail -> stringResource(R.string.auth_error_not_damail)
    SignInError.NeedsSetup -> stringResource(R.string.auth_error_setup)
    is SignInError.Rejected -> message ?: stringResource(R.string.auth_error_rejected)
    is SignInError.Network -> stringResource(R.string.auth_error_network)
    is SignInError.Gated -> stringResource(R.string.auth_error_gate)
}
