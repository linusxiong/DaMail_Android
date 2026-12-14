package app.damail.android.feature.auth

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.LaunchedEffect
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
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val FieldWidth = Modifier.fillMaxWidth().widthIn(max = 480.dp)

/** The setup wizard: welcome, server, gate (when there is one), account, notifications, done. Each step a title and its controls. */
@Composable
internal fun OnboardingScreen(vm: OnboardingViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val gate by vm.gate.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.begin() }
    BackHandler(enabled = state.canGoBack && !gate.browsing) { vm.back() }
    if (!state.started) return
    val target = vm.gateTarget()
    if (gate.browsing && target != null) {
        GateBrowser(server = target, verify = vm.gate::onBrowserCookies, onDone = vm.gate::closeBrowser, onCancel = vm.gate::closeBrowser)
        return
    }
    Crossfade(targetState = state.step, label = "onboarding-step") { step ->
        when (step) {
            Step.Welcome -> HeroStep(logo = true, title = "DaMail", button = stringResource(R.string.auth_start), onClick = vm::start)

            Step.Server -> ServerStep(state, vm)

            Step.Gate ->
                FormPage(stringResource(R.string.auth_gate_title), onBack = { vm.back() }) {
                    GateForm(
                        state = gate,
                        onBrowser = vm.gate::openBrowser,
                        onClientId = vm.gate::onClientId,
                        onSecret = vm.gate::onSecret,
                        onVerify = vm.gate::submitToken,
                    )
                }

            Step.Account -> AccountStep(state, vm)

            Step.Notifications -> NotificationsStep(onAnswered = vm::notificationsAnswered)

            Step.Done -> HeroStep(
                logo = false,
                title = stringResource(R.string.auth_done_title),
                button = stringResource(R.string.auth_open),
                onClick = vm::finish,
            )
        }
    }
}

/** Logo or check mark, a title and one button: the first and the last step. */
@Composable
private fun HeroStep(logo: Boolean, title: String, button: String, onClick: () -> Unit) {
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (logo) {
                val image: ImageVector = ImageVector.vectorResource(R.drawable.auth_logo)
                Image(image, contentDescription = null, modifier = Modifier.size(96.dp))
            } else {
                Icon(DamailIcons.Check, contentDescription = null, modifier = Modifier.size(72.dp), tint = MiuixTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(16.dp))
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(48.dp))
            TextButton(text = button, onClick = onClick, colors = ButtonDefaults.textButtonColorsPrimary(), modifier = FieldWidth)
        }
    }
}

/** A step with a title bar and a scrolling form that keeps clear of the keyboard. */
@Composable
private fun FormPage(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    PageScaffold(title = title, onBack = onBack, largeTitle = false) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun ServerStep(state: OnboardingUiState, vm: OnboardingViewModel) {
    FormPage(stringResource(R.string.auth_server), onBack = if (state.canGoBack) ({ vm.back() }) else null) {
        TextField(
            value = state.server,
            onValueChange = vm::onServer,
            label = stringResource(R.string.auth_server),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { vm.submitServer() }),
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
            modifier = FieldWidth,
        )
        state.serverError?.let { Text(it.text(), color = MiuixTheme.colorScheme.error, fontSize = 14.sp) }
        TextButton(
            text = stringResource(if (state.checking) R.string.auth_checking else R.string.auth_next),
            onClick = vm::submitServer,
            enabled = state.canSubmitServer,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = FieldWidth,
        )
    }
}

@Composable
private fun AccountStep(state: OnboardingUiState, vm: OnboardingViewModel) {
    FormPage(stringResource(R.string.auth_sign_in), onBack = { vm.back() }) {
        state.host?.let { Text(it, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp) }
        TextField(
            value = state.username,
            onValueChange = vm::onUsername,
            label = stringResource(R.string.auth_username),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = FieldWidth,
        )
        TextField(
            value = state.password,
            onValueChange = vm::onPassword,
            label = stringResource(R.string.auth_password),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.submitAccount() }),
            modifier = FieldWidth,
        )
        state.error?.let { Text(it.text(), color = MiuixTheme.colorScheme.error, fontSize = 14.sp) }
        TextButton(
            text = stringResource(if (state.busy) R.string.auth_signing_in else R.string.auth_sign_in),
            onClick = vm::submitAccount,
            enabled = state.canSubmitAccount,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = FieldWidth,
        )
    }
}

@Composable
private fun NotificationsStep(onAnswered: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswered() }
    FormPage(stringResource(R.string.auth_notifications_title), onBack = null) {
        Icon(DamailIcons.Notifications, contentDescription = null, modifier = Modifier.size(72.dp), tint = MiuixTheme.colorScheme.primary)
        Spacer(Modifier.height(24.dp))
        TextButton(
            text = stringResource(R.string.auth_allow),
            onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = FieldWidth,
        )
        TextButton(text = stringResource(R.string.auth_skip), onClick = onAnswered, modifier = FieldWidth)
    }
}
