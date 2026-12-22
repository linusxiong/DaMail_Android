package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.LocalDarkTheme
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * A text field inside an [AppAlert]. In the dark theme miuix gives its field exactly the color of the alert, so it needs
 * its own. With [autoFocus] the keyboard comes up together with the alert, as on iOS, the cursor behind the text.
 */
@Composable
fun AlertTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    autoFocus: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = MiuixTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (autoFocus) focus.requestFocus() }
    // A plain String field starts with the cursor in front of the text.
    var typed by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    TextField(
        value = if (typed.text == value) typed else TextFieldValue(value, TextRange(value.length)),
        onValueChange = {
            typed = it
            if (it.text != value) onValueChange(it.text)
        },
        label = placeholder,
        useLabelAsPlaceholder = true,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        colors =
        TextFieldDefaults.textFieldColors(
            backgroundColor = if (LocalDarkTheme.current) colors.surfaceContainer else colors.secondaryContainer,
        ),
        modifier = modifier.fillMaxWidth().padding(top = 16.dp).focusRequester(focus),
    )
}
