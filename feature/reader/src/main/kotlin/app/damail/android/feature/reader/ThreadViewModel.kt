package app.damail.android.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.AttachmentMeta
import app.damail.android.core.model.Folder
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.Label
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.LabelChange
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MessageAction
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.TranslateOutcome
import app.damail.android.feature.reader.data.AttachmentRepository
import app.damail.android.feature.reader.data.ReaderRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * State and actions of one conversation. The thread comes from the cache (ADR 0004) and is
 * refreshed from the server on open and on live events; changes are applied locally first and
 * rolled back when the server refuses them.
 */
@OptIn(FlowPreview::class)
class ThreadViewModel(
    private val repo: ReaderRepository,
    private val files: AttachmentRepository,
    private val liveEvents: Flow<LiveEvent>,
    autoLoadImages: Flow<Boolean>,
    private val threadId: String,
    private val focusMessageId: Long? = null,
    private val now: () -> Instant = Instant::now,
    private val reanalyzeTimeoutMillis: Long = REANALYZE_TIMEOUT_MILLIS,
    summaries: Flow<Boolean> = flowOf(true),
) : ViewModel() {
    private val _state = MutableStateFlow(ThreadUiState())
    val state: StateFlow<ThreadUiState> = _state.asStateFlow()

    private val knownMessages = HashSet<Long>()
    private var initialised = false
    private var markedRead = false
    private var refreshing: Job? = null
    private val reanalyzeStart = HashMap<Long, String>()
    private var sequence = 0L

    init {
        viewModelScope.launch { repo.observe(threadId).collect { it?.let(::onThread) } }
        viewModelScope.launch { autoLoadImages.collect { value -> _state.update { it.copy(autoLoadImages = value) } } }
        viewModelScope.launch { summaries.collect { value -> _state.update { it.copy(showSummaries = value) } } }
        viewModelScope.launch {
            try {
                files.trim()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Old downloads are cleaned up on the next visit.
            }
        }
        viewModelScope.launch {
            liveEvents.filter(::concernsThread).debounce(LIVE_DEBOUNCE_MILLIS).collect { refresh(quiet = true) }
        }
        refresh(quiet = false)
    }

    // ---- loading ----

    fun refresh(quiet: Boolean = false) {
        if (refreshing?.isActive == true) return
        refreshing =
            viewModelScope.launch {
                try {
                    val thread = repo.refresh(threadId)
                    onThread(thread)
                    markReadOnce(thread)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DamailException) {
                    onRefreshFailed(e, quiet)
                }
            }
    }

    /** Gets another conversation ready to be opened; ends with this page. */
    fun prefetch(threadId: String) {
        viewModelScope.launch { repo.prefetch(threadId) }
    }

    private fun onRefreshFailed(e: DamailException, quiet: Boolean) {
        val gone = e is DamailException.Http && e.status == NOT_FOUND
        _state.update { s ->
            when {
                gone -> s.copy(loading = false, thread = null, notFound = true, error = null)
                s.thread != null -> if (quiet) s else s.copy(notice = notice(error = e))
                else -> s.copy(loading = false, error = e)
            }
        }
    }

    private fun concernsThread(event: LiveEvent): Boolean {
        val accounts = _state.value.thread?.messages?.mapTo(HashSet()) { it.accountId } ?: return false
        val account =
            when (event) {
                is LiveEvent.MessagesUpdated -> event.accountId
                is LiveEvent.NewMessages -> event.accountId
                is LiveEvent.FollowUpsUpdated -> event.accountId
                else -> return false
            }
        return account == LiveEvent.ANY_ACCOUNT || account in accounts
    }

    private fun onThread(incoming: MailThread) {
        // Read the current state first: the bookkeeping below must not run inside the update lambda, which may be retried.
        val current = _state.value
        val thread = incoming.reusing(current.thread)
        val newUnread = thread.messages.filter { it.id !in knownMessages && !it.seen }.map { it.id }
        val expanded =
            if (initialised) {
                null
            } else {
                setOfNotNull(thread.messages.lastOrNull()?.id, focusMessageId?.takeIf { id -> thread.messages.any { it.id == id } }) +
                    thread.messages.filter { !it.seen }.map { it.id }
            }
        knownMessages += thread.messages.map { it.id }
        initialised = true
        val finished = reanalyzeStart.filter { (id, since) ->
            thread.messages.firstOrNull { it.id == id }?.insight?.createdAt != since
        }.keys
        finished.forEach { reanalyzeStart.remove(it) }
        _state.update { s ->
            s.copy(
                thread = thread,
                loading = false,
                error = null,
                notFound = false,
                expanded = expanded ?: (s.expanded + newUnread),
                reanalyzing = s.reanalyzing - finished,
            )
        }
    }

    /** Opening a conversation reads it (once per visit, so marking a message unread later sticks). */
    private suspend fun markReadOnce(thread: MailThread) {
        if (markedRead) return
        markedRead = true
        val unread = thread.messages.filter { !it.seen }.map { it.id }
        if (unread.isEmpty()) return
        try {
            repo.act(unread, MessageAction.Read)
            val patched = (_state.value.thread ?: thread).withSeen(unread, true)
            _state.update { it.copy(thread = patched) }
            repo.store(patched)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DamailException) {
            _state.update { it.copy(notice = notice(res = R.string.reader_mark_read_failed, error = e)) }
        }
    }

    // ---- per-message view state ----

    fun toggleExpanded(messageId: Long) = _state.update { it.copy(expanded = it.expanded.toggle(messageId)) }

    /** Expanding everything opens at most the newest [MAX_EXPAND_ALL] messages: each expanded HTML message is a WebView. */
    fun setAllExpanded(expanded: Boolean) = _state.update { s ->
        s.copy(
            expanded = if (expanded) s.thread?.messages?.takeLast(MAX_EXPAND_ALL)?.map { it.id }?.toSet().orEmpty() else emptySet(),
        )
    }

    fun allowImages(messageId: Long) = _state.update { it.copy(imagesAllowed = it.imagesAllowed + messageId) }

    fun toggleOriginal(messageId: Long) = _state.update { it.copy(showOriginal = it.showOriginal.toggle(messageId)) }

    fun consumeNotice(seq: Long) = _state.update { if (it.notice?.seq == seq) it.copy(notice = null) else it }

    fun consumeFileAction(seq: Long) = _state.update { if (it.fileAction?.seq == seq) it.copy(fileAction = null) else it }

    // ---- actions on the whole conversation (bottom toolbar) ----

    fun archive() = perform(MessageAction.Archive, inboxIds(), leave = true)

    fun notJunk() = perform(MessageAction.Inbox, junkIds(), leave = true)

    fun moveTo(folder: Folder) {
        val ids = _state.value.thread?.messages.orEmpty().filter { it.folder != folder.path }.map { it.id }
        perform(MessageAction.Move, ids, folderId = folder.id, leave = true)
    }

    // ---- what needs a yes first: delete, delete for good, move to Junk ----

    /** What [kind] would take away: one message, or all of the conversation it applies to ([messageId] null). Null: nothing. */
    fun removal(kind: Removal.Kind, messageId: Long?, folder: Folder? = null): Removal? {
        val messages = _state.value.thread?.messages.orEmpty()
        val ids = messages.filter { (messageId == null || it.id == messageId) && kind.concerns(it) }.map { it.id }
        if (ids.isEmpty()) return null
        return Removal(kind, ids, conversation = messageId == null && messages.size > 1, folderId = folder?.id)
    }

    /** Does what the user agreed to, as far as it still applies: the mail may have been dealt with elsewhere meanwhile. */
    fun remove(removal: Removal) {
        val (asked, others) = _state.value.thread?.messages.orEmpty().partition { it.id in removal.ids }
        perform(
            action = if (removal.folderId == null) removal.kind.action else MessageAction.Move,
            ids = asked.filter(removal.kind::concerns).map { it.id },
            folderId = removal.folderId,
            // Mail that came in while the question was open is still to be read here.
            leave = if (removal.conversation) others.none(removal.kind::concerns) else others.isEmpty(),
        )
    }

    // ---- message-level actions ----

    fun setStarred(messageId: Long, starred: Boolean) =
        perform(if (starred) MessageAction.Star else MessageAction.Unstar, listOf(messageId)) { it.withFlagged(listOf(messageId), starred) }

    fun setRead(messageId: Long, read: Boolean) =
        perform(if (read) MessageAction.Read else MessageAction.Unread, listOf(messageId)) { it.withSeen(listOf(messageId), read) }

    fun setReplyDismissed(messageId: Long, dismissed: Boolean) = perform(
        if (dismissed) MessageAction.DismissNeedsReply else MessageAction.RestoreNeedsReply,
        listOf(messageId),
    ) { it.withReplyDismissed(listOf(messageId), dismissed) }

    fun archiveMessage(messageId: Long) = perform(MessageAction.Archive, listOf(messageId), leave = isOnlyMessage(messageId))

    fun notJunkMessage(messageId: Long) = perform(MessageAction.Inbox, listOf(messageId), leave = isOnlyMessage(messageId))

    fun moveMessage(messageId: Long, folder: Folder) =
        perform(MessageAction.Move, listOf(messageId), folderId = folder.id, leave = isOnlyMessage(messageId))

    private fun isOnlyMessage(id: Long) = _state.value.thread?.messages?.singleOrNull()?.id == id

    private fun inboxIds() = _state.value.thread?.messages.orEmpty().filter { it.inInbox }.map { it.id }

    private fun junkIds() = _state.value.thread?.messages.orEmpty().filter { it.inJunk }.map { it.id }

    /**
     * Runs a batch action. With [patch] the change shows immediately and is rolled back on failure;
     * without it (moves, deletes) the thread is re-read from the server afterwards. With [leave] the page goes on as
     * soon as the server agreed: what is on screen stays as it is, so the way out never flashes "not found".
     */
    private fun perform(
        action: MessageAction,
        ids: List<Long>,
        folderId: Long? = null,
        leave: Boolean = false,
        patch: ((MailThread) -> MailThread)? = null,
    ) {
        if (ids.isEmpty()) return
        val before = _state.value.thread ?: return
        val optimistic = patch?.invoke(before)
        _state.update { it.copy(thread = optimistic ?: it.thread, working = true) }
        viewModelScope.launch {
            try {
                repo.act(ids, action, folderId)
                when {
                    optimistic != null -> repo.store(_state.value.thread ?: optimistic)

                    leave -> {
                        _state.update { it.copy(working = false, leave = true) }
                        refreshCache()
                    }

                    else -> refreshAfterMove()
                }
                _state.update { it.copy(working = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                val rolledBack = if (optimistic != null) before else null
                _state.update { it.copy(thread = rolledBack ?: it.thread, working = false, notice = notice(error = e)) }
            }
        }
    }

    /** The move itself succeeded, so a failed re-read is not an error; a 404 means the last message left the thread. */
    private suspend fun refreshAfterMove() {
        try {
            onThread(repo.refresh(threadId))
        } catch (e: DamailException) {
            if (e is DamailException.Http && e.status == NOT_FOUND) _state.update { it.copy(thread = null, notFound = true) }
        }
    }

    /** Brings the cache up to date for the next visit (a 404 drops the entry); the page is already closing. */
    private suspend fun refreshCache() {
        try {
            repo.refresh(threadId)
        } catch (_: DamailException) {
            // The next visit refreshes anyway.
        }
    }

    // ---- translation, analysis, unsubscribe ----

    fun translate(messageId: Long, force: Boolean = false) {
        val s = _state.value
        if (messageId in s.translating || s.translateCooldown) return
        _state.update { it.copy(translating = it.translating + messageId) }
        viewModelScope.launch {
            try {
                when (val outcome = repo.translate(messageId, force)) {
                    is TranslateOutcome.Done -> {
                        val patched = _state.value.thread?.withTranslation(messageId, outcome.translation)
                        _state.update { it.copy(thread = patched ?: it.thread, showOriginal = it.showOriginal - messageId) }
                        patched?.let { repo.store(it) }
                    }

                    is TranslateOutcome.Busy -> {
                        _state.update {
                            it.copy(
                                translateCooldown = true,
                                notice =
                                outcome.message?.let { text -> notice(text = text) }
                                    ?: notice(res = R.string.reader_translate_busy, args = listOf(outcome.retryAfterSeconds)),
                            )
                        }
                        launch {
                            delay(outcome.retryAfterSeconds * MILLIS_PER_SECOND)
                            _state.update { it.copy(translateCooldown = false) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                _state.update { it.copy(notice = notice(error = e)) }
            } finally {
                _state.update { it.copy(translating = it.translating - messageId) }
            }
        }
    }

    /** Queues a new analysis; it counts as done when the stored insight changes (event stream), or after a timeout. */
    fun reanalyze(messageId: Long) {
        if (messageId in _state.value.reanalyzing) return
        val since = _state.value.thread?.messages?.firstOrNull { it.id == messageId }?.insight?.createdAt.orEmpty()
        _state.update { it.copy(reanalyzing = it.reanalyzing + messageId) }
        reanalyzeStart[messageId] = since
        viewModelScope.launch {
            try {
                repo.reanalyze(messageId)
                delay(reanalyzeTimeoutMillis)
                if (reanalyzeStart.remove(messageId) != null) {
                    _state.update {
                        it.copy(reanalyzing = it.reanalyzing - messageId, notice = notice(res = R.string.reader_reanalyze_slow))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                reanalyzeStart.remove(messageId)
                _state.update { it.copy(reanalyzing = it.reanalyzing - messageId, notice = notice(error = e)) }
            }
        }
    }

    /** Asks the server to unsubscribe. For `link` the screen has already opened the page. */
    fun unsubscribe(messageId: Long) {
        viewModelScope.launch {
            try {
                val result = repo.unsubscribe(messageId)
                // For a link the page is the answer; the server's "opened" text adds nothing.
                val announce = result.method != "link" && result.message.isNotBlank()
                if (announce) _state.update { it.copy(notice = notice(text = result.message)) }
                try {
                    onThread(repo.refresh(threadId))
                } catch (_: DamailException) {
                    // The unsubscribe went through; the next refresh shows its state.
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                _state.update { it.copy(notice = notice(error = e)) }
            }
        }
    }

    // ---- follow-up, labels ----

    /** Reminds after [days] days if there is no reply. */
    fun remindIn(messageId: Long, days: Long) {
        val dueAt = now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS).toString()
        followUp(messageId, R.string.reader_follow_up_set) { repo.remindAt(messageId, dueAt) }
    }

    /** Reminds at [at] (moved into what the server accepts: a few minutes to a year ahead) if there is no reply. */
    fun remindAt(messageId: Long, at: Instant) {
        val dueAt = FollowUpTime.clamp(at, now()).truncatedTo(ChronoUnit.MILLIS).toString()
        followUp(messageId, R.string.reader_follow_up_set) { repo.remindAt(messageId, dueAt) }
    }

    fun stopWaiting(messageId: Long) = followUp(messageId, R.string.reader_follow_up_done) { repo.stopWaiting(messageId) }

    fun clearFollowUp(messageId: Long) {
        viewModelScope.launch {
            try {
                repo.clearFollowUp(messageId)
                val patched = _state.value.thread?.withFollowUp(messageId, null)
                _state.update { it.copy(thread = patched ?: it.thread) }
                patched?.let { repo.store(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                _state.update { it.copy(notice = notice(error = e)) }
            }
        }
    }

    private fun followUp(messageId: Long, done: Int, call: suspend () -> FollowUpBrief) {
        viewModelScope.launch {
            try {
                val brief = call()
                val patched = _state.value.thread?.withFollowUp(messageId, brief)
                _state.update { it.copy(thread = patched ?: it.thread, notice = notice(res = done)) }
                patched?.let { repo.store(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                _state.update { it.copy(notice = notice(error = e)) }
            }
        }
    }

    /** Adds or removes one label; shown at once, undone if the server refuses. */
    fun setLabel(messageId: Long, label: Label, add: Boolean) =
        setLabel(messageId, LabelBrief(label.id, label.name, label.names, label.color), add)

    fun setLabel(messageId: Long, label: LabelBrief, add: Boolean) {
        val before = _state.value.thread ?: return
        val current = before.messages.firstOrNull { it.id == messageId }?.labels ?: return
        val next = if (add) current.filter { it.id != label.id } + label else current.filter { it.id != label.id }
        _state.update { it.copy(thread = before.withLabels(messageId, next)) }
        viewModelScope.launch {
            try {
                val saved = repo.setLabels(
                    messageId,
                    if (add) LabelChange(add = listOf(label.id)) else LabelChange(remove = listOf(label.id)),
                )
                val patched = (_state.value.thread ?: before).withLabels(messageId, saved)
                _state.update { it.copy(thread = patched) }
                repo.store(patched)
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                _state.update { it.copy(thread = it.thread?.withLabels(messageId, current), notice = notice(error = e)) }
            }
        }
    }

    // ---- pickers ----

    /** The folders of one mailbox for "move to": the cached ones at once, then the server's (once per visit). */
    fun loadFolders(accountId: Long) = loadPicker(
        key = "folders:$accountId",
        cached = { repo.cachedFolders(accountId) },
        fresh = { repo.folders(accountId) },
    ) { folders -> _state.update { it.copy(folders = it.folders + (accountId to folders.sortedForMoving())) } }

    /** Every label for the label picker, in the same way. */
    fun loadLabels() = loadPicker("labels", repo::cachedLabels, repo::labels) { labels -> _state.update { it.copy(labels = labels) } }

    private val loadedPickers = HashSet<String>()

    private fun <T> loadPicker(key: String, cached: suspend () -> List<T>?, fresh: suspend () -> List<T>, show: (List<T>) -> Unit) {
        if (!loadedPickers.add(key)) return
        viewModelScope.launch {
            val known = cached()
            if (known != null) show(known)
            try {
                show(fresh())
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                loadedPickers -= key
                // With something to pick from there is nothing to report.
                if (known == null) _state.update { it.copy(notice = notice(error = e)) }
            }
        }
    }

    // ---- attachments ----

    fun openAttachment(messageId: Long, attachment: AttachmentMeta) = download(messageId, attachment, Delivery.Open)

    fun shareAttachment(messageId: Long, attachment: AttachmentMeta) = download(messageId, attachment, Delivery.Share)

    fun saveAttachment(messageId: Long, attachment: AttachmentMeta) = download(messageId, attachment, Delivery.Save)

    private enum class Delivery { Open, Share, Save }

    private fun download(messageId: Long, attachment: AttachmentMeta, delivery: Delivery) {
        val key = "$messageId:${attachment.index}"
        if (key in _state.value.downloading) return
        _state.update { it.copy(downloading = it.downloading + key) }
        viewModelScope.launch {
            try {
                val file = files.download(messageId, attachment.index, attachment.filename)
                when (delivery) {
                    Delivery.Save -> {
                        val saved = files.saveToDownloads(file, attachment.contentType)
                        _state.update { it.copy(notice = notice(res = if (saved) R.string.reader_saved else R.string.reader_save_failed)) }
                    }

                    else -> _state.update {
                        it.copy(
                            fileAction = FileAction(
                                ++sequence,
                                file,
                                attachment.contentType,
                                share =
                                delivery == Delivery.Share,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                _state.update { it.copy(notice = notice(error = e)) }
            } finally {
                _state.update { it.copy(downloading = it.downloading - key) }
            }
        }
    }

    private fun notice(res: Int? = null, args: List<Any> = emptyList(), text: String? = null, error: Throwable? = null) =
        Notice(++sequence, res, args, text, error)

    private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

    companion object {
        private const val NOT_FOUND = 404
        private const val LIVE_DEBOUNCE_MILLIS = 400L
        private const val MILLIS_PER_SECOND = 1000L
        const val REANALYZE_TIMEOUT_MILLIS = 90_000L
        const val MAX_EXPAND_ALL = 20
    }
}
