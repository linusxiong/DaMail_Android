package app.damail.android.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * What to do about an access gate: sign in with the gate's own page (primary), or, when it may be Cloudflare Access,
 * enter a service token. Used by the setup wizard and the "verify again" prompt.
 */
@Composable
internal fun GateForm(
    state: GateUiState,
    onBrowser: () -> Unit,
    onClientId: (String) -> Unit,
    onSecret: (String) -> Unit,
    onVerify: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val field = Modifier.fillMaxWidth().widthIn(max = 480.dp)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.info?.host?.let { Text(it, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp) }
        TextButton(
            text = stringResource(R.string.auth_gate_browser),
            onClick = onBrowser,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = field,
        )
        if (state.showToken) {
            SmallTitle(text = stringResource(R.string.auth_gate_token), modifier = field)
            TextField(
                value = state.clientId,
                onValueChange = onClientId,
                label = stringResource(R.string.auth_gate_client_id),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                modifier = field,
            )
            TextField(
                value = state.clientSecret,
                onValueChange = onSecret,
                label = stringResource(R.string.auth_gate_client_secret),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Go,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(onGo = { onVerify() }),
                modifier = field,
            )
            state.error?.let { Text(it.text(), color = MiuixTheme.colorScheme.error, fontSize = 14.sp) }
            TextButton(
                text = stringResource(if (state.busy) R.string.auth_gate_verifying else R.string.auth_gate_verify),
                onClick = onVerify,
                enabled = state.canVerifyToken,
                modifier = field,
            )
        } else {
            state.error?.let { Text(it.text(), color = MiuixTheme.colorScheme.error, fontSize = 14.sp) }
        }
    }
}

@Composable
internal fun GateError.text(): String = when (this) {
    GateError.TokenRejected -> stringResource(R.string.auth_gate_token_rejected)
    GateError.NotPassed -> stringResource(R.string.auth_gate_not_passed)
    is GateError.Other -> error.text()
}
