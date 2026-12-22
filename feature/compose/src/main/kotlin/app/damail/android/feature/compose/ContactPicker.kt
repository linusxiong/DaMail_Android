package app.damail.android.feature.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.Address
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/** The address book behind the blue plus of a recipient line; a tap adds or removes, the sheet stays open for the next one. */
@Composable
internal fun ContactPicker(
    show: Boolean,
    recipients: List<Address>,
    load: suspend (String) -> List<Address>,
    onChange: (List<Address>) -> Unit,
    onDismiss: () -> Unit,
) {
    AppBottomSheet(
        show = show,
        title = stringResource(R.string.compose_contacts),
        onDismissRequest = onDismiss,
        endAction = {
            IconButton(onClick = onDismiss) {
                Icon(DamailIcons.Check, stringResource(CoreR.string.common_done), tint = MiuixTheme.colorScheme.primary)
            }
        },
    ) {
        ContactList(recipients, load, onChange)
    }
}

@Composable
private fun ContactList(recipients: List<Address>, load: suspend (String) -> List<Address>, onChange: (List<Address>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var contacts by remember { mutableStateOf<List<Address>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(query, attempt) {
        if (query.isNotEmpty()) delay(SEARCH_DELAY_MS)
        try {
            contacts = load(query)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
    }
    Column {
        TextField(
            value = query,
            onValueChange = { query = it },
            label = stringResource(CoreR.string.common_search),
            useLabelAsPlaceholder = true,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = 8.dp),
        )
        // A fixed height: the sheet must not jump while results come and go.
        Box(Modifier.fillMaxWidth().height(LIST_HEIGHT.dp)) {
            val list = contacts
            val failure = error
            when {
                failure != null -> ErrorState(failure.userMessage(), onRetry = { attempt++ })

                list == null -> LoadingState()

                list.isEmpty() -> EmptyState(stringResource(CoreR.string.common_empty))

                else -> LazyColumn {
                    items(list, key = { it.address.orEmpty() }) { contact ->
                        val added = recipients.any { it.address.equals(contact.address, ignoreCase = true) }
                        ContactLine(
                            contact,
                            onClick = {
                                if (added) {
                                    onChange(recipients.filterNot { it.address.equals(contact.address, ignoreCase = true) })
                                } else {
                                    Recipients.fromContact(contact)?.let { onChange(Recipients.merge(recipients, listOf(it))) }
                                }
                            },
                            trailing = {
                                if (added) Icon(DamailIcons.Check, null, Modifier.size(24.dp), MiuixTheme.colorScheme.primary)
                            },
                        )
                    }
                }
            }
        }
    }
}

private const val SEARCH_DELAY_MS = 250L
private const val LIST_HEIGHT = 380
