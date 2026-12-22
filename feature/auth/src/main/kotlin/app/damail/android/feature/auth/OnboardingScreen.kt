package app.damail.android.feature.auth

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.CapsuleButton
import app.damail.android.core.ui.component.CapsuleStyle
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.RoundCheck
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.StatusColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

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

            Step.Gate -> GatePage(gate, vm.gate, onBack = { vm.back() })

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

/** Logo or check mark and a title in the middle, one button at the bottom: the first and the last step. */
@Composable
private fun HeroStep(logo: Boolean, title: String, button: String, onClick: () -> Unit) {
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (logo) {
                    Image(
                        ImageVector.vectorResource(CoreR.drawable.damail_logo),
                        contentDescription = null,
                        modifier = Modifier.size(112.dp),
                    )
                } else {
                    RoundCheck(checked = true, size = 100.dp, color = StatusColors.success)
                }
                SetupTitle(title, Modifier.padding(top = 20.dp))
            }
            SetupButtons { CapsuleButton(button, onClick, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun ServerStep(state: OnboardingUiState, vm: OnboardingViewModel) {
    SetupPage(
        icon = DamailIcons.ServerFilled,
        title = stringResource(R.string.auth_server),
        onBack = if (state.canGoBack) ({ vm.back() }) else null,
        buttons = {
            CapsuleButton(
                stringResource(if (state.checking) R.string.auth_checking else R.string.auth_next),
                vm::submitServer,
                Modifier.fillMaxWidth(),
                enabled = state.canSubmitServer,
            )
        },
    ) {
        GroupCard {
            InputRow(
                label = stringResource(R.string.auth_server),
                value = state.server,
                onValueChange = vm::onServer,
                placeholder = stringResource(R.string.auth_server_example),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                onGo = vm::submitServer,
                trailing =
                if (state.insecure) {
                    {
                        Icon(
                            DamailIcons.Warning,
                            stringResource(R.string.auth_insecure),
                            Modifier.size(22.dp),
                            tint = MiuixTheme.colorScheme.error,
                        )
                    }
                } else {
                    null
                },
            )
        }
        state.serverError?.let { SetupError(it.text()) }
    }
}

@Composable
private fun AccountStep(state: OnboardingUiState, vm: OnboardingViewModel) {
    SetupPage(
        icon = DamailIcons.AccountFilled,
        title = stringResource(R.string.auth_sign_in),
        detail = state.host,
        onBack = { vm.back() },
        buttons = {
            CapsuleButton(
                stringResource(if (state.busy) R.string.auth_signing_in else R.string.auth_sign_in),
                vm::submitAccount,
                Modifier.fillMaxWidth(),
                enabled = state.canSubmitAccount,
            )
        },
    ) {
        GroupCard {
            InputRow(
                label = stringResource(R.string.auth_username),
                labelWidth = AccountLabelWidth,
                value = state.username,
                onValueChange = vm::onUsername,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                divider = true,
            )
            InputRow(
                label = stringResource(R.string.auth_password),
                labelWidth = AccountLabelWidth,
                value = state.password,
                onValueChange = vm::onPassword,
                secret = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                onGo = vm::submitAccount,
            )
        }
        state.error?.let { SetupError(it.text()) }
    }
}

private val AccountLabelWidth = 98.sp

@Composable
private fun NotificationsStep(onAnswered: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswered() }
    SetupPage(
        icon = DamailIcons.NotificationsFilled,
        title = stringResource(R.string.auth_notifications_title),
        onBack = null,
        buttons = {
            CapsuleButton(
                stringResource(R.string.auth_allow),
                { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                Modifier.fillMaxWidth(),
            )
            CapsuleButton(stringResource(R.string.auth_skip), onAnswered, Modifier.fillMaxWidth(), style = CapsuleStyle.Plain)
        },
    )
}
