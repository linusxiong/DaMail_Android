package app.damail.android.feature.assistant

import app.damail.android.core.model.AssistantEffort
import app.damail.android.core.model.AssistantModels

/** What the user picked for the next questions; null fields mean "server default" (the web does the same). */
data class ModelSelection(val channelId: String? = null, val model: String? = null, val effort: AssistantEffort? = null)

/** One selectable model of one channel. */
data class ModelOption(val channelId: String, val channelName: String, val model: String, val provider: String)

/** The selection as it applies to the current server configuration, ready to put in a request. */
data class ResolvedSelection(
    /** The picked model, or null for the server default. */
    val option: ModelOption?,
    /** The picked effort, or null for the default; always valid for [provider]. */
    val effort: AssistantEffort?,
    val provider: String,
)

/** The model and effort pickers, derived from GET /api/admin/assistant/models. */
data class ModelChoices(val models: AssistantModels) {
    val options: List<ModelOption> =
        models.channels.flatMap { c -> c.models.map { ModelOption(c.id, c.name, it, c.provider) } }

    val hasMultipleChannels: Boolean get() = models.channels.count { it.models.isNotEmpty() } > 1

    /** The configured default is one of [options] (so a list with only that entry offers no real choice). */
    private fun ModelOption.isDefault() = channelId == models.default.channelId && model == models.default.model

    /** More than the default model to choose from. */
    val hasModelChoice: Boolean get() = options.size > 1 || options.any { !it.isDefault() }

    /** Effort can be tuned whenever the server has models at all. */
    val hasEffortChoice: Boolean get() = options.isNotEmpty()

    /** Anthropic accepts all five levels, OpenAI-compatible APIs only low, medium, high (as the web does). */
    fun efforts(provider: String): List<AssistantEffort> =
        if (provider == "anthropic") AssistantEffort.entries else listOf(AssistantEffort.Low, AssistantEffort.Medium, AssistantEffort.High)

    /** Picks that no longer exist (model removed on the server, other instance) fall back to the defaults. */
    fun resolve(selection: ModelSelection): ResolvedSelection {
        val option = options.firstOrNull { it.channelId == selection.channelId && it.model == selection.model }
        val provider = option?.provider ?: models.default.provider
        return ResolvedSelection(option, selection.effort?.takeIf { it in efforts(provider) }, provider)
    }
}
