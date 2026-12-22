package app.damail.android.feature.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.CapsuleButton
import app.damail.android.core.ui.component.GroupButtonRow
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupHeader
import app.damail.android.core.ui.theme.DamailIcons

/**
 * What to do about an access gate: sign in with the gate's own page (the main button), or, when it may be Cloudflare
 * Access, enter a service token. Used by the setup wizard and the "verify again" prompt.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GatePage(state: GateUiState, gate: GateController, onBack: () -> Unit) {
    SetupPage(
        icon = DamailIcons.AccessFilled,
        title = stringResource(R.string.auth_gate_title),
        detail = state.info?.host,
        onBack = onBack,
        buttons = {
            // The button is the other way in, not the one being typed: the open keyboard leaves the room to the token's card.
            AnimatedVisibility(!WindowInsets.isImeVisible) {
                CapsuleButton(stringResource(R.string.auth_gate_browser), gate::openBrowser, Modifier.fillMaxWidth())
            }
        },
    ) {
        if (state.showToken) {
            GroupHeader(stringResource(R.string.auth_gate_token))
            GroupCard {
                InputRow(
                    label = stringResource(R.string.auth_gate_client_id),
                    labelWidth = TokenLabelWidth,
                    value = state.clientId,
                    onValueChange = gate::onClientId,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    divider = true,
                )
                InputRow(
                    label = stringResource(R.string.auth_gate_client_secret),
                    labelWidth = TokenLabelWidth,
                    value = state.clientSecret,
                    onValueChange = gate::onSecret,
                    secret = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    onGo = gate::submitToken,
                    divider = true,
                )
                GroupButtonRow(
                    text = stringResource(if (state.busy) R.string.auth_gate_verifying else R.string.auth_gate_verify),
                    onClick = gate::submitToken,
                    enabled = state.canVerifyToken,
                )
            }
        }
        state.error?.let { SetupError(it.text()) }
    }
}

private val TokenLabelWidth = 118.sp

@Composable
internal fun GateError.text(): String = when (this) {
    GateError.TokenRejected -> stringResource(R.string.auth_gate_token_rejected)
    GateError.NotPassed -> stringResource(R.string.auth_gate_not_passed)
    is GateError.Other -> error.text()
}
