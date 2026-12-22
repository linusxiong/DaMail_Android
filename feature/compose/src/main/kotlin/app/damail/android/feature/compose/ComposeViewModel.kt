package app.damail.android.feature.compose

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.drafts.DraftRepository
import app.damail.android.core.data.drafts.UploadSource
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Address
import app.damail.android.core.model.BodyFormat
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftCreateRequest
import app.damail.android.core.model.DraftFields
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Subject and body as last reported by the text fields. */
private data class EditorText(val subject: String = "", val body: String = "", val bodyHtml: String? = null)

/**
 * One open draft. Edits are saved after a pause ([AutoSaver]) and always when the screen is left or the
 * app goes to the background; sending flushes first and passes the server's `revision` back, so a draft
 * an agent changed meanwhile is refused instead of sent unseen. Network work runs in [appScope]: a save,
 * upload or send already started must not be cancelled by leaving the screen.
 */
internal class ComposeViewModel(
    private val repo: DraftRepository,
    private val args: ComposeArgs,
    private val appScope: CoroutineScope,
    debounceMs: Long = AUTOSAVE_DEBOUNCE_MS,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val addressBook: suspend (String) -> List<Address> = { emptyList() },
) : ViewModel() {
    private val _state = MutableStateFlow<ComposeUiState>(ComposeUiState.Loading)
    val state: StateFlow<ComposeUiState> = _state.asStateFlow()

    /** The draft this screen works on; known once created, so the route can remember it across process death. */
    private val _draftId = MutableStateFlow(args.draftId)
    val draftId: StateFlow<Long?> = _draftId.asStateFlow()

    private val editor = MutableStateFlow(EditorText())
    private var baselineBodyHtml: String? = null
    private var hasBaseline = false
    private var bodyEdited = false
    private var touched = false
    private var created = false

    /** The draft was created by this screen, as opposed to an existing one opened from the outbox. */
    val startedHere: Boolean get() = created
    private var generation = 0
    private var lastSaveError: Throwable? = null

    @Volatile private var cleared = false
    private var uploadSeq = 0L
    private val attachmentLock = Mutex()

    private val saver = AutoSaver(
        scope = appScope,
        debounceMs = debounceMs,
        snapshot = { fields() },
        save = { fields -> applyServer(repo.update(requireDraftId(), fields)) },
        onState = { s ->
            if (s is SaveState.Failed) lastSaveError = s.cause
            updateReady { copy(save = s) }
        },
    )

    init {
        load()
    }

    // ---- loading ----

    fun load() {
        _state.value = ComposeUiState.Loading
        // App scope: a create request already on the wire must finish, so a draft made for a screen that was
        // closed meanwhile can still be cleaned up below.
        appScope.launch {
            try {
                val ready = open()
                if (cleared) {
                    discardIfCreated()
                } else {
                    _state.value = ready
                    refreshSideData()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!cleared) _state.value = ComposeUiState.Failed(e)
            }
        }
    }

    private suspend fun discardIfCreated() {
        val id = _draftId.value
        if (created && id != null) {
            try {
                repo.delete(id)
            } catch (_: Exception) {
                // Nothing to do: it stays in the outbox as an empty draft.
            }
        }
    }

    private suspend fun open(): ComposeUiState.Ready {
        val cached = repo.cachedAccounts().orEmpty()
        val existing = _draftId.value
        val draft = if (existing != null) {
            repo.draft(existing)
        } else {
            val accounts = cached.ifEmpty { repo.accounts() }
            val request = DraftCreateRequest(
                mode = args.mode,
                sourceMessageId = args.sourceMessageId.takeIf { args.mode != ComposeMode.New },
                accountId = if (args.mode == ComposeMode.New) defaultAccount(accounts)?.id else null,
                to = initialRecipients(args.to),
                cc = initialRecipients(args.cc),
                bcc = initialRecipients(args.bcc),
                // Only a new mail takes link text; a reply or forward starts from the server's quote and subject.
                subject = args.subject?.takeIf { args.mode == ComposeMode.New },
                body = args.body?.takeIf { args.mode == ComposeMode.New },
            )
            repo.create(request).also {
                created = true
                _draftId.value = it.id
            }
        }
        return buildReady(draft, cached, emptyMap())
    }

    private fun buildReady(draft: Draft, accounts: List<AccountSummary>, signatures: Map<Long, String>): ComposeUiState.Ready {
        val html = draft.bodyHtml
        val format = BodyFormat.fromWire(draft.bodyFormat)
        editor.value = EditorText(draft.subject, draft.body, html)
        baselineBodyHtml = null
        hasBaseline = false
        bodyEdited = false
        return ComposeUiState.Ready(
            draftId = draft.id,
            generation = ++generation,
            status = draft.status,
            mode = draft.mode,
            source = draft.source,
            note = draft.note,
            failure = draft.error,
            accounts = accounts,
            accountId = draft.accountId,
            fromAddress = draft.fromAddress,
            to = draft.to,
            cc = draft.cc,
            bcc = draft.bcc,
            initialSubject = draft.subject,
            initialBodyHtml = html?.takeIf { it.isNotBlank() } ?: HtmlText.fromPlain(draft.body),
            bodyFormat = format,
            sourceView = format == BodyFormat.Html || HtmlText.needsSourceView(html),
            includeSignature = draft.includeSignature,
            signatures = signatures,
            includeQuote = draft.includeQuote,
            quoteText = draft.quoteText,
            attachments = draft.attachments,
            uploads = emptyList(),
            followUpDays = draft.followUpDays,
            threadId = draft.threadId,
            revision = draft.revision,
            sendAt = draft.sendAt,
            sentAt = draft.sentAt,
            sendDelaySec = draft.sendDelaySec ?: DEFAULT_SEND_DELAY_SEC,
            save = SaveState.Idle,
            send = SendPhase.Idle,
            message = null,
        )
    }

    /** Fills in what is not needed to show the form: fresh mailboxes, their signatures, the server's undo window. */
    private fun refreshSideData() {
        viewModelScope.launch {
            val accounts = async { runCatching { repo.accounts() }.getOrNull() }
            val signatures = async { runCatching { repo.signatures() }.getOrNull() }
            val delay = async { if (created) runCatching { repo.draft(requireDraftId()).sendDelaySec }.getOrNull() else null }
            accounts.await()?.let { list -> updateReady { copy(accounts = list) } }
            signatures.await()?.let { map -> updateReady { copy(signatures = map) } }
            delay.await()?.let { sec -> updateReady { copy(sendDelaySec = sec) } }
        }
    }

    /** Loads the server copy again and rebuilds the editors from it. */
    private suspend fun reload(message: ComposeMessage? = null, send: SendPhase = SendPhase.Idle) {
        val current = ready() ?: return
        val draft = repo.draft(current.draftId)
        _state.value = buildReady(draft, current.accounts, current.signatures).copy(message = message, send = send)
    }

    // ---- edits reported by the text fields ----

    fun onSubject(value: String) {
        if (ready()?.editable != true || editor.value.subject == value) return
        editor.update { it.copy(subject = value) }
        edited()
    }

    /** The editor's own normalised HTML of the untouched body; not an edit, so an unread draft is never rewritten. */
    fun setBodyBaseline(html: String?) {
        baselineBodyHtml = html
        hasBaseline = true
    }

    /** [html] null means an empty body. Plain [text] is the text/plain alternative sent along. */
    fun onBody(text: String, html: String?) {
        if (ready()?.editable != true) return
        val current = editor.value
        // First report of an editor showing the loaded body: its own HTML formatting, not an edit by the user.
        // The rich editor reformats HTML, so it is compared with its own baseline; the source editor shows the original.
        if (!bodyEdited && html == (if (hasBaseline) baselineBodyHtml else current.bodyHtml)) return
        if (current.bodyHtml == html && current.body == text) return
        bodyEdited = true
        editor.update { it.copy(body = text, bodyHtml = html) }
        edited()
    }

    // ---- edits to the rest of the form ----

    fun setRecipients(field: RecipientField, list: List<Address>) = edit {
        when (field) {
            RecipientField.To -> copy(to = list)
            RecipientField.Cc -> copy(cc = list)
            RecipientField.Bcc -> copy(bcc = list)
        }
    }

    fun setFrom(accountId: Long, fromAddress: String?) = edit { copy(accountId = accountId, fromAddress = fromAddress) }

    fun setIncludeSignature(value: Boolean) = edit { copy(includeSignature = value) }

    fun setIncludeQuote(value: Boolean) = edit { copy(includeQuote = value) }

    fun setFollowUp(days: Int?) = edit { copy(followUpDays = days) }

    /** Switches between the rich and the HTML source editor; the screen then reports the converted body. */
    fun setSourceView(source: Boolean) = edit { copy(sourceView = source, bodyFormat = if (source) BodyFormat.Html else BodyFormat.Rich) }

    fun dismissMessage() = updateReady { copy(message = null) }

    /** Contact suggestions for the recipient fields. */
    suspend fun contacts(query: String): List<Address> = repo.contacts(query)

    /** The address book for the contact picker: matches for [query], or the most frequent contacts when it is blank. */
    suspend fun addressBook(query: String): List<Address> = addressBook.invoke(query.trim())

    fun retrySave() {
        saver.markDirty()
    }

    // ---- attachments ----

    fun attach(sources: List<UploadSource>) {
        sources.forEach { source ->
            val id = ++uploadSeq
            updateReady { copy(uploads = uploads + UploadItem(id, source.name, source.size)) }
            touched = true
            appScope.launch { upload(id, source) }
        }
    }

    private suspend fun upload(id: Long, source: UploadSource) {
        var lastReport = 0L
        try {
            val draft = repo.upload(requireDraftId(), source) { sent, total ->
                val t = System.nanoTime()
                if (sent >= total || t - lastReport > PROGRESS_INTERVAL_NS) {
                    lastReport = t
                    updateReady { copy(uploads = uploads.map { if (it.id == id) it.copy(sent = sent) else it }) }
                }
            }
            applyServer(draft)
            updateReady { copy(uploads = uploads.filterNot { it.id == id }) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateReady { copy(uploads = uploads.map { if (it.id == id) it.copy(error = e) else it }) }
        }
    }

    fun dismissUpload(id: Long) = updateReady { copy(uploads = uploads.filterNot { it.id == id }) }

    fun removeAttachment(path: String) {
        appScope.launch {
            attachmentLock.withLock {
                // The index is looked up now, not when the button was pressed: earlier removals shift it.
                val index = ready()?.attachments?.indexOfFirst { it.path == path } ?: -1
                if (index < 0) return@withLock
                try {
                    applyServer(repo.deleteAttachment(requireDraftId(), index))
                    touched = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    updateReady { copy(message = ComposeMessage.Error(e)) }
                }
            }
        }
    }

    // ---- sending ----

    /**
     * What to ask before [send]: something the mail seems to miss, or whether an agent's mail may go out. Null: nothing. A
     * mail that would be refused is not asked about, nor is a failed one: it went through this the first time.
     */
    fun questionBeforeSending(): SendQuestion? {
        val s = ready() ?: return null
        if (!s.editable || s.uploading || s.status == DraftStatus.Failed || refusal(s) != null) return null
        val noSubject = editor.value.subject.isBlank()
        val noAttachment = s.attachments.isEmpty() && AttachmentMention.isIn(editor.value.body)
        return when {
            noSubject && noAttachment -> SendQuestion.NoSubjectNorAttachment
            noSubject -> SendQuestion.NoSubject
            noAttachment -> SendQuestion.NoAttachment
            s.status == DraftStatus.Pending -> SendQuestion.Approve
            else -> null
        }
    }

    private fun refusal(s: ComposeUiState.Ready): ComposeMessage? {
        val text = editor.value
        return when {
            s.to.isEmpty() && s.cc.isEmpty() && s.bcc.isEmpty() -> ComposeMessage.NeedRecipients
            text.subject.isBlank() && text.body.isBlank() && s.attachments.isEmpty() -> ComposeMessage.EmptyMail
            else -> null
        }
    }

    /** Queues the mail; [scheduledAt] null sends after the server's undo window. */
    fun send(scheduledAt: Instant? = null) {
        val s = ready() ?: return
        if (!s.editable || s.uploading) return
        refusal(s)?.let { return updateReady { copy(message = it) } }
        updateReady { copy(send = SendPhase.Sending, message = null) }
        appScope.launch {
            try {
                if (!saver.flush()) throw lastSaveError ?: IllegalStateException("save failed")
                val revision = ready()?.revision
                val sendAt = scheduledAt?.let(DateTimeFormatter.ISO_INSTANT::format)
                val draft = repo.send(requireDraftId(), revision, sendAt)
                val scheduled = scheduledAt != null && SchedulePresets.isScheduled(scheduledAt.atZone(zone()), now().atZone(zone()))
                val phase = SendPhase.Queued(scheduled, draft.sendAt, ready()?.sendDelaySec ?: DEFAULT_SEND_DELAY_SEC)
                try {
                    reload(send = phase)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Queued all the same; showing the undo bar matters more than the refreshed copy.
                    updateReady { copy(status = draft.status, sendAt = draft.sendAt, send = phase) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException.Http) {
                if (e.status == 409) {
                    reloadAfterConflict(e)
                } else {
                    updateReady { copy(send = SendPhase.Idle, message = ComposeMessage.Error(e)) }
                }
            } catch (e: Exception) {
                updateReady { copy(send = SendPhase.Idle, message = ComposeMessage.Error(e)) }
            }
        }
    }

    private suspend fun reloadAfterConflict(cause: DamailException.Http) {
        try {
            reload(message = ComposeMessage.DraftChanged)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateReady { copy(send = SendPhase.Idle, message = ComposeMessage.Error(cause)) }
        }
    }

    /** Undo during the delay window, or cancel a schedule: the mail goes back to a draft and can be edited. */
    fun cancelQueued() {
        appScope.launch {
            try {
                repo.cancel(requireDraftId())
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateReady { copy(message = ComposeMessage.Error(e)) }
            }
        }
    }

    /** The window has passed or the user is done looking: close the screen. */
    fun finish() {
        _state.value = ComposeUiState.Done
    }

    // ---- leaving ----

    /** The user wrote something here: closing asks whether to keep it. Everything is saved either way until then. */
    val asksOnClose: Boolean
        get() = ready()?.let { it.editable && it.status == DraftStatus.Draft && touched && !isEmpty(it) } == true

    fun delete() {
        val id = _draftId.value ?: return
        saver.discard()
        appScope.launch {
            try {
                repo.delete(id)
                _state.value = ComposeUiState.Done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateReady { copy(message = ComposeMessage.Error(e)) }
            }
        }
    }

    fun reject(reason: String?) {
        appScope.launch {
            try {
                repo.reject(requireDraftId(), reason)
                _state.value = ComposeUiState.Done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateReady { copy(message = ComposeMessage.Error(e)) }
            }
        }
    }

    /** Called when the app goes to the background and when the screen is left. */
    fun flushNow() {
        if (saver.isDirty) appScope.launch { saver.flush() }
    }

    override fun onCleared() {
        cleared = true
        val s = ready() ?: return
        if (!s.editable) return
        appScope.launch {
            if (created && (!touched || isEmpty(s))) {
                // A draft opened and left untouched (or emptied) is not kept.
                saver.discard()
                discardIfCreated()
            } else {
                saver.flush()
            }
        }
    }

    // ---- internals ----

    private fun isEmpty(s: ComposeUiState.Ready): Boolean {
        val text = editor.value
        return s.to.isEmpty() && s.cc.isEmpty() && s.bcc.isEmpty() && text.subject.isBlank() && text.body.isBlank() &&
            s.attachments.isEmpty()
    }

    private fun ready(): ComposeUiState.Ready? = _state.value as? ComposeUiState.Ready

    private fun requireDraftId(): Long = _draftId.value ?: error("draft not created")

    private fun updateReady(block: ComposeUiState.Ready.() -> ComposeUiState.Ready) {
        _state.update { if (it is ComposeUiState.Ready) it.block() else it }
    }

    private fun edit(block: ComposeUiState.Ready.() -> ComposeUiState.Ready) {
        if (ready()?.editable != true) return
        updateReady { block().copy(message = null) }
        edited()
    }

    private fun edited() {
        val ready = ready()
        if (ready?.editable != true) return
        // Writing something answers "subject and body are empty". Other messages stay: typing says nothing about them.
        if (ready.message == ComposeMessage.EmptyMail && refusal(ready) == null) dismissMessage()
        touched = true
        saver.markDirty()
    }

    private fun fields(): DraftFields {
        val s = ready() ?: error("not loaded")
        val text = editor.value
        return DraftFields(
            accountId = s.accountId,
            fromAddress = s.fromAddress,
            to = s.to,
            cc = s.cc,
            bcc = s.bcc,
            subject = text.subject,
            body = text.body,
            bodyHtml = text.bodyHtml,
            bodyFormat = s.bodyFormat,
            includeSignature = s.includeSignature,
            includeQuote = s.includeQuote,
            followUpDays = s.followUpDays,
        )
    }

    /**
     * Takes what the server answered. Responses of saves, uploads and removals can arrive in any order, but
     * every change raises `revision`, so only the highest one is shown.
     */
    private fun applyServer(draft: Draft) {
        updateReady {
            if (draft.revision < revision) {
                this
            } else {
                copy(
                    revision = draft.revision,
                    attachments = draft.attachments,
                    status = draft.status,
                    failure = draft.error,
                    sendAt = draft.sendAt,
                )
            }
        }
    }

    /** The `to` of a `mailto:` link is untrusted text; one bad address would make the server refuse the new draft. */
    private fun initialRecipients(text: String?): String? = text
        ?.let { Recipients.parse(it).addresses.take(MAX_LINK_RECIPIENTS).joinToString(", ", transform = Recipients::display) }
        ?.takeIf { it.isNotEmpty() }

    private fun defaultAccount(accounts: List<AccountSummary>): AccountSummary? =
        accounts.firstOrNull { it.enabled && it.status != AccountStatus.Disabled } ?: accounts.firstOrNull()

    companion object {
        const val AUTOSAVE_DEBOUNCE_MS = 1_000L
        const val DEFAULT_SEND_DELAY_SEC = 10
        private const val MAX_LINK_RECIPIENTS = 50
        private const val PROGRESS_INTERVAL_NS = 100_000_000L
    }
}
