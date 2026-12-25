@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said
import kotlinx.coroutines.delay

@Composable
fun Said.text() = text(LocalContext.current)

/**
 * A usual page with a title and a way back.
 *
 * @param heading instead of the title, if it's more than a text
 */
@Composable
fun Page(
    title: String,
    back: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    button: @Composable () -> Unit = {},
    bottom: @Composable () -> Unit = {},
    heading: @Composable () -> Unit = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    content: @Composable (PaddingValues) -> Unit,
) = Scaffold(
    topBar = {
        TopAppBar(
            title = heading,
            navigationIcon = { if (back != null) BackButton(back) },
            actions = actions,
        )
    },
    floatingActionButton = button,
    bottomBar = bottom,
    content = content,
)

@Composable
fun BackButton(back: () -> Unit) = IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }

/**
 * Three dots with a menu. The items get a function to close it.
 *
 * @param keepKeyboard if the keyboard should stay open, on a page where somebody types
 */
@Composable
fun More(modifier: Modifier = Modifier, keepKeyboard: Boolean = false, items: @Composable ColumnScope.(() -> Unit) -> Unit) = Box(modifier) {
    var open by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(0L) }
    val close = {
        open = false
        closed = SystemClock.uptimeMillis()
    }
    // If it's open, a tap on the dots has closed it already
    IconButton({ if (SystemClock.uptimeMillis() - closed > 300) open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more)) }
    BackHandler(open && keepKeyboard, close)
    DropdownMenu(open, close, properties = PopupProperties(focusable = !keepKeyboard)) { items(close) }
}

@Composable
fun Item(text: String, icon: ImageVector? = null, enabled: Boolean = true, click: () -> Unit) = DropdownMenuItem(
    text = { Text(text) },
    onClick = click,
    enabled = enabled,
    leadingIcon = icon?.let { { Icon(it, null) } },
)

/** The cursor is there without a tap, and so is the keyboard. Older phones forget about that one while the window is still new */
@Composable
fun BeginHere(focus: FocusRequester) {
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focus) {
        focus.requestFocus()
        delay(200)
        keyboard?.show()
    }
}

/** Where the title usually is: what somebody is looking for */
@Composable
fun SearchField(value: String, change: (String) -> Unit, hint: String, done: () -> Unit) {
    val focus = remember { FocusRequester() }
    val none = Color.Transparent
    TextField(
        value, change, Modifier.fillMaxWidth().focusRequester(focus),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = if (value.isEmpty()) null else { { IconButton({ change("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) } } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions { done() },
        colors = TextFieldDefaults.colors(focusedContainerColor = none, unfocusedContainerColor = none, focusedIndicatorColor = none, unfocusedIndicatorColor = none),
    )
    BeginHere(focus)
}

/** What to do on a page that's still empty */
@Composable
fun Nothing(title: String, more: String?, modifier: Modifier = Modifier, icon: ImageVector? = null) = Box(modifier, Alignment.Center) {
    Column(Modifier.padding(32.dp).widthIn(max = 360.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (more != null) Text(more, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun Ask(title: String, text: String, yes: String, no: () -> Unit, danger: Boolean = false, click: () -> Unit) = AlertDialog(
    onDismissRequest = no,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton({
            no()
            click()
        }) { Text(yes, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
    },
    dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
)

/** One with several fields. It gets smaller when the keyboard is there, so its buttons can always be seen */
@Composable
fun FormDialog(title: String, no: () -> Unit, yes: @Composable () -> Unit, form: @Composable ColumnScope.() -> Unit) = AlertDialog(
    onDismissRequest = no,
    modifier = Modifier.imePadding(),
    properties = DialogProperties(decorFitsSystemWindows = false),
    title = { Text(title) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = form) },
    confirmButton = yes,
    dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
)

/** Asks for a name. The part before the ending is selected, as that's what mostly changes */
@Composable
fun AskName(title: String, label: String, before: String, no: () -> Unit, allowed: (String) -> Boolean = { it.isNotBlank() }, done: (String) -> Unit) {
    val dot = before.lastIndexOf('.').takeIf { it > 0 } ?: before.length
    var value by remember { mutableStateOf(TextFieldValue(before, TextRange(0, dot))) }
    val focus = remember { FocusRequester() }
    val fine = allowed(value.text)
    val finish = {
        if (fine) {
            no()
            done(value.text)
        }
    }
    AlertDialog(
        onDismissRequest = no,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(label) }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { finish() },
            )
            BeginHere(focus)
        },
        confirmButton = { TextButton(finish, enabled = fine) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A field for something secret, with an eye to look at it */
@Composable
fun SecretField(
    value: String,
    change: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    more: String? = null,
    wrong: Boolean = false,
    alwaysShown: Boolean = false,
    done: () -> Unit = {},
) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, change, modifier,
        label = { Text(label) },
        supportingText = more?.let { { Text(it) } },
        isError = wrong,
        singleLine = true,
        visualTransformation = if (shown || alwaysShown) VisualTransformation.None else PasswordVisualTransformation(),
        // Tells the keyboard not to learn it
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { done() },
        trailingIcon = if (alwaysShown) {
            null
        } else {
            { IconButton({ shown = !shown }) { Icon(if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, stringResource(R.string.show_password)) } }
        },
    )
}

/** A line of a list: something on the left, the text, and something on the right */
@Composable
fun Line(title: String, more: String?, modifier: Modifier = Modifier, start: (@Composable () -> Unit)? = null, end: (@Composable () -> Unit)? = null) = Row(
    modifier.fillMaxWidth().padding(start = 16.dp, end = if (end == null) 16.dp else 4.dp, top = 8.dp, bottom = 8.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    start?.invoke()
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (more != null) Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    end?.invoke()
}

/** One of several, in a menu. The one that's chosen is below the title */
@Composable
fun <T> Pick(title: String, all: List<T>, chosen: T, name: @Composable (T) -> String, more: String? = null, sides: Dp = 16.dp, enabled: Boolean = true, change: (T) -> Unit) = Box(Modifier.alpha(if (enabled) 1f else 0.4f)) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(enabled) { open = true }.padding(horizontal = sides, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(name(chosen), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            if (more != null) Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.ArrowDropDown, null)
    }
    DropdownMenu(open, { open = false }) {
        for (one in all) {
            Item(name(one), if (one == chosen) Icons.Filled.Check else null) {
                open = false
                change(one)
            }
        }
    }
}

/** On or off */
@Composable
fun OnOff(title: String, more: String, on: Boolean, sides: Dp = 16.dp, enabled: Boolean = true, change: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).clickable(enabled) { change(!on) }.padding(horizontal = sides, vertical = 8.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        // The whole of it, as somebody has to decide something with that
        Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(on, change, enabled = enabled)
}

/** The terminal opens the keyboard. Where there's nothing to type, it has to go again */
@Composable
fun NoKeyboard() {
    val view = LocalView.current
    LaunchedEffect(view) {
        // The terminal has to be gone first, or it would open it once more
        delay(100)
        view.context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
    }
}
