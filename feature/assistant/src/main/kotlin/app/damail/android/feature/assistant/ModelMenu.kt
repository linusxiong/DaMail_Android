package app.damail.android.feature.assistant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.AssistantEffort
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu

@Composable
internal fun AssistantEffort.label(): String = stringResource(
    when (this) {
        AssistantEffort.Low -> R.string.assistant_effort_low
        AssistantEffort.Medium -> R.string.assistant_effort_medium
        AssistantEffort.High -> R.string.assistant_effort_high
        AssistantEffort.XHigh -> R.string.assistant_effort_xhigh
        AssistantEffort.Max -> R.string.assistant_effort_max
    },
)

/** The model and effort currently in effect, e.g. "claude-x · Thinking: High"; empty until the server's models are known. */
@Composable
internal fun modelSubtitle(choices: ModelChoices?, resolved: ResolvedSelection?): String {
    if (choices == null || resolved == null || !choices.hasEffortChoice) return ""
    val model = resolved.option?.model ?: choices.models.default.model
    val effort = resolved.effort?.let { stringResource(R.string.assistant_effort_value, it.label()) }
    return listOfNotNull(model.ifBlank { null }, effort).joinToString(" · ")
}

/**
 * Top bar action: choose the model (when there is a choice) and the thinking effort for the next
 * questions. Both groups share one popup; a pick closes it.
 */
@Composable
internal fun ModelMenu(
    choices: ModelChoices,
    resolved: ResolvedSelection,
    onModel: (ModelOption?) -> Unit,
    onEffort: (AssistantEffort?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val defaultModel = stringResource(R.string.assistant_model_default_plain)
    val defaultModelNamed = choices.models.default.model.takeIf {
        it.isNotBlank()
    }?.let { stringResource(R.string.assistant_model_default, it) }
    val defaultEffort =
        choices.models.default.effort
            ?.takeIf { it in choices.efforts(resolved.provider) }
            ?.let { stringResource(R.string.assistant_effort_default_level, it.label()) }
            ?: stringResource(R.string.assistant_effort_default)
    val efforts = choices.efforts(resolved.provider).map { it to stringResource(R.string.assistant_effort_value, it.label()) }

    val entries =
        remember(choices, resolved, defaultModel, defaultModelNamed, defaultEffort, onModel, onEffort) {
            buildList {
                if (choices.hasModelChoice) {
                    add(
                        DropdownEntry(
                            listOf(
                                DropdownItem(defaultModelNamed ?: defaultModel, selected = resolved.option == null, onClick = {
                                    onModel(null)
                                }),
                            ),
                        ),
                    )
                    choices.models.channels.filter { it.models.isNotEmpty() }.forEach { channel ->
                        add(
                            DropdownEntry(
                                channel.models.map { model ->
                                    val option = ModelOption(channel.id, channel.name, model, channel.provider)
                                    DropdownItem(
                                        text = model,
                                        summary = channel.name.takeIf { choices.hasMultipleChannels },
                                        selected = resolved.option == option,
                                        onClick = { onModel(option) },
                                    )
                                },
                            ),
                        )
                    }
                }
                add(
                    DropdownEntry(
                        buildList {
                            add(DropdownItem(defaultEffort, selected = resolved.effort == null, onClick = { onEffort(null) }))
                            efforts.forEach { (effort, text) ->
                                add(DropdownItem(text, selected = resolved.effort == effort, onClick = { onEffort(effort) }))
                            }
                        },
                    ),
                )
            }
        }
    OverlayIconDropdownMenu(
        entries = entries,
        modifier = modifier,
        maxHeight = MENU_MAX_HEIGHT,
        collapseOnSelection = true,
        cornerRadius = BUTTON_HEIGHT / 2,
        minHeight = BUTTON_HEIGHT,
        minWidth = BUTTON_WIDTH,
    ) {
        Icon(DamailIcons.Tune, contentDescription = stringResource(R.string.assistant_model))
    }
}

private val MENU_MAX_HEIGHT = 420.dp

/** Both menus sit in one glass capsule of the top bar; the size of its icons elsewhere. */
private val BUTTON_WIDTH = 48.dp
private val BUTTON_HEIGHT = GlassDefaults.BarButton

/** Top bar action of an existing conversation: rename and delete, same wording as the list's long-press menu. */
@Composable
internal fun ChatMenu(onRename: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val rename = stringResource(R.string.assistant_rename)
    val delete = stringResource(app.damail.android.core.ui.R.string.common_delete)
    val entries =
        remember(rename, delete, onRename, onDelete) {
            listOf(DropdownEntry(listOf(DropdownItem(rename, onClick = onRename), DropdownItem(delete, onClick = onDelete))))
        }
    OverlayIconDropdownMenu(
        entries = entries,
        modifier = modifier,
        collapseOnSelection = true,
        cornerRadius = BUTTON_HEIGHT / 2,
        minHeight = BUTTON_HEIGHT,
        minWidth = BUTTON_WIDTH,
    ) {
        Icon(DamailIcons.More, contentDescription = stringResource(app.damail.android.core.ui.R.string.common_more))
    }
}
