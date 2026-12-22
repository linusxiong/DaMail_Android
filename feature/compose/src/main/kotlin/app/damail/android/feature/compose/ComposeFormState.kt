package app.damail.android.feature.compose

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.damail.android.core.model.Address

/**
 * What is typed into one recipient field and is not a chip yet. Typing a separator, a paste, the keyboard's
 * action key, leaving the field and sending turn text into chips; text that is not an address stays in the
 * field (in the error color) instead of being lost or poisoning the save.
 */
@Stable
internal class RecipientInput(val text: TextFieldState) {
    val focus = FocusRequester()

    var invalid by mutableStateOf(false)
        private set

    /** The unfinished text already is an address, so the mail has a recipient. */
    val hasAddress: Boolean by derivedStateOf { Recipients.parse(text.text.toString()).addresses.isNotEmpty() }

    /** The text this class wrote itself; its echo through the text state is not something the user typed. */
    private var ownWrite: String? = null

    /** An edit put a whole address (or a list) in at once: a paste, or the keyboard filling one in. */
    private var pasted = false

    /**
     * Sees every single edit. The text's own flow does not: characters typed within one frame arrive there together,
     * and half an address that was typed quickly must not be taken for a pasted one.
     */
    val watch = InputTransformation { onEdit(originalText, asCharSequence()) }

    fun onEdit(before: CharSequence, after: CharSequence) {
        val added = after.length - before.length
        if (added <= 1) return
        val start = after.commonPrefixWith(before).length
        if ('@' in after.subSequence(start, minOf(start + added, after.length))) pasted = true
    }

    /** Called with every new text of the field. The new list of recipients, or null when it did not change. */
    fun onTyped(next: String, current: List<Address>): List<Address>? {
        if (next == ownWrite) {
            ownWrite = null
            return null
        }
        val parsed = if (pasted) Recipients.parse(next) else null
        pasted = false
        val split = Recipients.split(next)
        return when {
            parsed != null && parsed.addresses.isNotEmpty() -> take(current, parsed, "")

            split != null -> take(current, Recipients.parse(split.committed), split.rest)

            else -> {
                invalid = false
                null
            }
        }
    }

    /** Everything typed so far becomes chips. The new list of recipients, or null when it did not change. */
    fun commit(current: List<Address>): List<Address>? {
        val typed = text.text.toString()
        return if (typed.isBlank()) null else take(current, Recipients.parse(typed), "")
    }

    fun clear() {
        write("")
        invalid = false
    }

    /** Tokens that are not addresses and the unfinished [rest] stay in the field. */
    private fun take(current: List<Address>, parsed: Recipients.Parsed, rest: String): List<Address>? {
        write((parsed.rejected + rest.trim()).filter { it.isNotEmpty() }.joinToString(", "))
        invalid = parsed.rejected.isNotEmpty()
        return Recipients.merge(current, parsed.addresses).takeIf { it !== current }
    }

    private fun write(value: String) {
        ownWrite = value.takeIf { it != text.text.toString() }
        text.setTextAndPlaceCursorAtEnd(value)
    }
}

/**
 * The editors of one open copy of a draft, shared by the top bar (send, close), the form and the toolbar. The text
 * fields own their text while typing (ADR 0016); this class reports it to the view model.
 */
@Stable
internal class ComposeFormState(
    private val vm: ComposeViewModel,
    val body: BodyEditor,
    val subject: TextFieldState,
    private val inputs: Map<RecipientField, RecipientInput>,
) {
    val subjectFocus = FocusRequester()

    var bodyFocused by mutableStateOf(false)

    /** The format buttons are unfolded next to the tools. */
    var formatOpen by mutableStateOf(false)
    var showLink by mutableStateOf(false)

    fun input(field: RecipientField): RecipientInput = inputs.getValue(field)

    /** Something can go out: a chip, or an address that is typed but not finished with a comma. */
    fun canSend(ready: ComposeUiState.Ready): Boolean = ready.editable && !ready.uploading &&
        (RecipientField.entries.any { ready.recipients(it).isNotEmpty() } || inputs.values.any { it.hasAddress })

    /** Reports what the fields show right now, for when the mail is about to be sent or the page is left. */
    fun commit() {
        inputs.forEach { (field, input) ->
            val ready = vm.state.value as? ComposeUiState.Ready ?: return
            input.commit(ready.recipients(field))?.let { vm.setRecipients(field, it) }
        }
        pushText()
    }

    /** Subject and body as they are now; the recipient the user is still typing is left alone. */
    fun pushText() {
        val ready = vm.state.value as? ComposeUiState.Ready ?: return
        vm.onSubject(subject.text.toString())
        body.push(ready.sourceView)
    }
}

@Composable
internal fun rememberComposeFormState(ready: ComposeUiState.Ready, vm: ComposeViewModel): ComposeFormState {
    val body = rememberBodyEditor(ready, vm)
    val subject = rememberTextFieldState(ready.initialSubject)
    val to = rememberTextFieldState()
    val cc = rememberTextFieldState()
    val bcc = rememberTextFieldState()
    val form = remember(vm, body, subject, to, cc, bcc) {
        ComposeFormState(
            vm,
            body,
            subject,
            mapOf(
                RecipientField.To to RecipientInput(to),
                RecipientField.Cc to RecipientInput(cc),
                RecipientField.Bcc to RecipientInput(bcc),
            ),
        )
    }
    LaunchedEffect(subject) { snapshotFlow { subject.text.toString() }.collect(vm::onSubject) }

    // Whatever was typed since the last pause is reported when the app goes to the background and when the
    // screen is left, so a quick back press or a killed process does not lose the last words.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        form.pushText()
        vm.flushNow()
    }
    DisposableEffect(form) {
        onDispose {
            // A rebuilt form (server copy reloaded) must not push its stale text over the new copy.
            if ((vm.state.value as? ComposeUiState.Ready)?.generation == ready.generation) {
                form.commit()
                vm.flushNow()
            }
        }
    }
    return form
}
