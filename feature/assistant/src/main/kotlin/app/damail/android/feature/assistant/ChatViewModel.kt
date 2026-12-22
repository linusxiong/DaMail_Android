package app.damail.android.feature.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.AssistantChatContext
import app.damail.android.core.model.AssistantChatRequest
import app.damail.android.core.model.AssistantContext
import app.damail.android.core.model.AssistantConversation
import app.damail.android.core.model.AssistantEffort
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.AssistantModels
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The mail thread attached to the next question; [subject] is null until it has been loaded. */
data class ThreadContext(val threadId: String, val subject: String? = null)

data class ChatUiState(
    /**
     * The conversation this chat belongs to. Known up front when an existing one was opened; a new chat
     * learns it from the stream's first event. Held here, not in the route: replacing the route would
     * give the screen a new ViewModel and kill the running stream.
     */
    val conversationId: Long? = null,
    val title: String? = null,
    /** Oldest first. */
    val messages: List<ChatMessage> = emptyList(),
    /** An answer is being generated. */
    val streaming: Boolean = false,
    /** The history of an existing conversation is loading and nothing is cached yet. */
    val loadingHistory: Boolean = false,
    val historyError: Throwable? = null,
    val context: ThreadContext? = null,
    val choices: ModelChoices? = null,
    val selection: ModelSelection = ModelSelection(),
    /** A rename or delete the server refused; shown once, then [ChatViewModel.dismissActionError]. */
    val actionError: Throwable? = null,
    /** The conversation was deleted from this screen: the page goes back. */
    val deleted: Boolean = false,
) {
    val resolved: ResolvedSelection? get() = choices?.resolve(selection)

    val canSend: Boolean get() = !streaming && !loadingHistory && historyError == null
}

/**
 * One chat. Owns the stream of the running answer: leaving the screen cancels it (the server keeps
 * what it generated so far), exactly like switching conversations does on the web.
 */
class ChatViewModel(
    private val gateway: AssistantGateway,
    private val preferences: AssistantPreferences,
    conversationId: Long?,
    contextThreadId: String?,
    /** Text deltas closer together than this are rendered in one step. */
    private val textBatchMillis: Long = TEXT_BATCH_MILLIS,
    /** Gets the answers of a loaded conversation ready to draw ([MarkdownCache.prepare]), newest first. */
    private val prepare: suspend (List<String>) -> Unit = {},
) : ViewModel() {
    private val _state =
        MutableStateFlow(
            ChatUiState(
                conversationId = conversationId,
                loadingHistory = conversationId != null,
                context = contextThreadId?.let { ThreadContext(it) },
            ),
        )
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var chatJob: Job? = null

    /** The history load in flight; declared before `init`, which starts the first one. */
    private var historyJob: Job? = null

    /** Messages as last loaded from the server or cache, to skip identical reloads. */
    private var loadedHistory: List<AssistantMessage>? = null

    init {
        conversationId?.let(::loadHistory)
        contextThreadId?.let(::loadContextSubject)
        loadModels()
        viewModelScope.launch { preferences.selection.collect { s -> _state.update { it.copy(selection = s) } } }
    }

    // ---- sending ----

    /** Sends [text] as the next question. Returns false when nothing was sent (blank, or an answer is still running). */
    fun send(text: String): Boolean {
        val content = text.trim()
        val s = _state.value
        if (content.isEmpty() || !s.canSend) return false
        val context = s.context?.let { AssistantContext(it.threadId, it.subject.orEmpty()) }
        start(content, context)
        return true
    }

    /** Asks the last question again after a failure (the web's "retry"). */
    fun retry() {
        val s = _state.value
        if (!s.canSend) return
        val last = s.messages.lastOrNull() ?: return
        val question = s.messages.getOrNull(s.messages.lastIndex - 1)?.takeIf { it.isUser && !last.isUser } ?: return
        // A request that never got an answer from the server leaves nothing there: drop the local pair so
        // the retry does not show up twice. Failures reported by the server are stored there, so they stay.
        if (last.failure != null) _state.update { it.copy(messages = it.messages.dropLast(2)) }
        start(question.message.content, question.message.context)
    }

    private fun start(content: String, context: AssistantContext?) {
        val s = _state.value
        val index = s.messages.size.toLong()
        val question = ChatMessage(index, AssistantMessage(AssistantRole.User, content, context = context))
        val reply = ChatMessage(index + 1, AssistantMessage(AssistantRole.Assistant), streaming = true)
        _state.update {
            it.copy(messages = it.messages + question + reply, streaming = true, context = null)
        }
        val resolved = s.resolved
        val request =
            AssistantChatRequest(
                content = content,
                conversationId = s.conversationId,
                channelId = resolved?.option?.channelId,
                model = resolved?.option?.model,
                effort = resolved?.effort,
                context = context?.let { AssistantChatContext(it.threadId) },
            )
        chatJob = viewModelScope.launch { runChat(request) }
    }

    private suspend fun runChat(request: AssistantChatRequest) {
        var failure: Throwable? = null
        var stopped = false
        try {
            gateway.chat(request).batchText(textBatchMillis).collect(::onEvent)
        } catch (e: CancellationException) {
            stopped = true
            throw e
        } catch (e: DamailException) {
            failure = e
        } finally {
            closeReply(stopped, failure)
            // Also after "stop": the cancelled coroutine must still leave the cache in step with the screen.
            withContext(NonCancellable) { persist() }
        }
    }

    private fun onEvent(event: AssistantEvent) {
        when (event) {
            is AssistantEvent.Conversation -> _state.update { it.copy(conversationId = event.id, title = event.title.ifBlank { it.title }) }

            is AssistantEvent.Title -> _state.update { it.copy(title = event.title.ifBlank { it.title }) }

            // Thinking text is not shown, so it must not cost a state emission per delta.
            is AssistantEvent.Thinking, AssistantEvent.Done -> Unit

            else -> updateReply { it.apply(event) }
        }
    }

    private fun updateReply(transform: (ChatMessage) -> ChatMessage) {
        _state.update { s ->
            val last = s.messages.lastOrNull() ?: return@update s
            if (!last.streaming) return@update s
            val next = transform(last)
            if (next === last) s else s.copy(messages = s.messages.dropLast(1) + next)
        }
    }

    private fun closeReply(stopped: Boolean, failure: Throwable?) {
        _state.update { s ->
            val last = s.messages.lastOrNull()
            val messages = if (last != null && last.streaming) s.messages.dropLast(1) + last.finish(stopped, failure) else s.messages
            s.copy(messages = messages, streaming = false)
        }
    }

    /** Remembers what the screen shows so reopening the conversation is instant. Skipped after failures: the server decides what was kept. */
    private suspend fun persist() {
        val s = _state.value
        val id = s.conversationId ?: return
        if (s.messages.any { it.failure != null }) return
        gateway.saveConversation(AssistantConversation(id, s.title.orEmpty(), s.messages.map { it.message }))
    }

    /** Stops the running answer. What was generated stays; the server saves the partial answer on its side. */
    fun stop() {
        chatJob?.cancel()
    }

    // ---- the conversation itself (header menu) ----

    /** Renames this conversation. A new chat has no id yet; the menu is only offered once it has one. */
    fun rename(title: String) {
        val id = _state.value.conversationId ?: return
        val clean = title.trim().ifEmpty { return }
        viewModelScope.launch {
            try {
                val saved = gateway.rename(id, clean)
                _state.update { it.copy(title = saved) }
            } catch (e: DamailException) {
                _state.update { it.copy(actionError = e) }
            }
        }
    }

    /** Deletes this conversation; a running answer is stopped first. */
    fun delete() {
        val id = _state.value.conversationId ?: return
        chatJob?.cancel()
        viewModelScope.launch {
            try {
                gateway.delete(id)
                _state.update { it.copy(deleted = true) }
            } catch (e: DamailException) {
                _state.update { it.copy(actionError = e) }
            }
        }
    }

    fun dismissActionError() = _state.update { it.copy(actionError = null) }

    // ---- context and model ----

    fun removeContext() = _state.update { it.copy(context = null) }

    fun selectModel(option: ModelOption?) = saveSelection { it.copy(channelId = option?.channelId, model = option?.model) }

    fun selectEffort(effort: AssistantEffort?) = saveSelection { it.copy(effort = effort) }

    private fun saveSelection(change: (ModelSelection) -> ModelSelection) {
        val next = change(_state.value.selection)
        _state.update { it.copy(selection = next) }
        viewModelScope.launch { preferences.save(next) }
    }

    // ---- citations ----

    /** The email an answer cites (`[#123]`); null when it is gone or the lookup failed. The repository remembers answers. */
    suspend fun citedMessage(messageId: Long): AssistantMessageRef? = try {
        gateway.cited(messageId)
    } catch (e: DamailException) {
        null
    }

    /** What [citedMessage] already found for an email, without asking. */
    fun knownCitedMessage(messageId: Long): AssistantMessageRef? = gateway.knownCited(messageId)

    /** Finds the thread of an email an answer cites; null when it is gone or the lookup failed. */
    suspend fun threadOfCitedMessage(messageId: Long): String? = citedMessage(messageId)?.threadId

    // ---- loading ----

    fun reload() {
        val id = _state.value.conversationId ?: return
        loadHistory(id)
    }

    /**
     * Fetches the conversation again when the screen comes back to the front: questions asked on the web in the
     * meantime show up here (the server sends no event for them). Nothing happens for a chat without an id yet,
     * while an answer is streaming, or while a load is already on its way (the one started when the screen opened).
     */
    fun refresh() {
        val s = _state.value
        val id = s.conversationId ?: return
        if (s.streaming || historyJob?.isActive == true) return
        historyJob =
            viewModelScope.launch {
                try {
                    applyHistory(gateway.fetchConversation(id))
                } catch (e: DamailException) {
                    // What is on screen stays; the next return to the screen tries again.
                }
            }
    }

    private fun loadHistory(id: Long) {
        _state.update { it.copy(historyError = null, loadingHistory = it.messages.isEmpty()) }
        historyJob = viewModelScope.launch {
            val cached = gateway.cachedConversation(id)
            if (cached != null) applyHistory(cached)
            try {
                applyHistory(gateway.fetchConversation(id))
            } catch (e: DamailException) {
                // A cached copy is still good to read; only an empty screen needs the error.
                _state.update {
                    if (it.messages.isEmpty()) it.copy(loadingHistory = false, historyError = e) else it.copy(loadingHistory = false)
                }
            }
        }
    }

    private suspend fun applyHistory(conversation: AssistantConversation) {
        // Never replace what a running or finished local answer shows with an older server copy.
        if (_state.value.streaming || conversation.messages == loadedHistory) {
            _state.update { it.copy(loadingHistory = false) }
            return
        }
        // A row whose answer is not ready comes in empty and grows a frame later. So the end, where a chat opens, waits
        // for its answers, and the ones above are made ready before anyone scrolls there.
        val answers = conversation.messages.asReversed().filter { it.role == AssistantRole.Assistant }.map { it.content }
        prepare(answers.take(FIRST_ANSWERS))
        viewModelScope.launch { prepare(answers) }
        loadedHistory = conversation.messages
        _state.update {
            if (it.streaming) {
                it
            } else {
                it.copy(
                    title = conversation.title.ifBlank { it.title },
                    messages = conversation.messages.mapIndexed { i, m -> ChatMessage(i.toLong(), m) },
                    loadingHistory = false,
                    historyError = null,
                )
            }
        }
    }

    private fun loadContextSubject(threadId: String) {
        viewModelScope.launch {
            val subject =
                try {
                    gateway.threadSubject(threadId)
                } catch (e: DamailException) {
                    ""
                }
            _state.update { s ->
                if (s.context?.threadId == threadId) s.copy(context = s.context.copy(subject = subject)) else s
            }
        }
    }

    private fun loadModels() {
        viewModelScope.launch {
            gateway.cachedModels()?.let(::applyModels)
            try {
                applyModels(gateway.fetchModels())
            } catch (e: DamailException) {
                // Pickers just stay hidden; the server default is used.
            }
        }
    }

    private fun applyModels(models: AssistantModels) = _state.update { it.copy(choices = ModelChoices(models)) }

    private companion object {
        const val TEXT_BATCH_MILLIS = 50L

        /** Answers that can be on screen when a conversation opens; more than a screenful only when they are tiny. */
        const val FIRST_ANSWERS = 4
    }
}
