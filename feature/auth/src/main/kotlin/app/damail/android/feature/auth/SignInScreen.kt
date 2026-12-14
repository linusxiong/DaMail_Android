package app.damail.android.feature.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.session.SignInError
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Instance URL + username + password. Works with any self-hosted DaMail instance. */
@Composable
fun SignInScreen() {
    val vm = graphViewModel { SignInViewModel(it.session) }
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(72.dp))
            Image(ImageVector.vectorResource(R.drawable.auth_logo), contentDescription = null, modifier = Modifier.size(72.dp))
            Text("DaMail", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(24.dp))
            val fieldModifier = Modifier.fillMaxWidth().widthIn(max = 480.dp)
            TextField(
                value = state.server,
                onValueChange = vm::onServer,
                label = stringResource(R.string.auth_server),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                trailingIcon =
                if (state.insecure) {
                    {
                        Icon(
                            DamailIcons.Warning,
                            stringResource(R.string.auth_insecure),
                            Modifier.padding(end = 12.dp),
                            tint = MiuixTheme.colorScheme.error,
                        )
                    }
                } else {
                    null
                },
                modifier = fieldModifier,
            )
            TextField(
                value = state.username,
                onValueChange = vm::onUsername,
                label = stringResource(R.string.auth_username),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                modifier = fieldModifier,
            )
            TextField(
                value = state.password,
                onValueChange = vm::onPassword,
                label = stringResource(R.string.auth_password),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { vm.submit() }),
                modifier = fieldModifier,
            )
            state.error?.let { Text(it.text(), color = MiuixTheme.colorScheme.error, fontSize = 14.sp) }
            TextButton(
                text = stringResource(if (state.busy) R.string.auth_signing_in else R.string.auth_sign_in),
                onClick = vm::submit,
                enabled = state.canSubmit,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = fieldModifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun SignInError.text(): String = when (this) {
    SignInError.InvalidUrl -> stringResource(R.string.auth_error_url)
    SignInError.NotDamail -> stringResource(R.string.auth_error_not_damail)
    SignInError.NeedsSetup -> stringResource(R.string.auth_error_setup)
    is SignInError.Rejected -> message ?: stringResource(R.string.auth_error_rejected)
    is SignInError.Network -> stringResource(R.string.auth_error_network)
}
