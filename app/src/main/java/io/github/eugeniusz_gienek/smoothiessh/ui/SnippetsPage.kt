@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.JuiceSsh
import io.github.eugeniusz_gienek.smoothiessh.Problem
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said
import io.github.eugeniusz_gienek.smoothiessh.Snippet
import io.github.eugeniusz_gienek.smoothiessh.Tab
import io.github.eugeniusz_gienek.smoothiessh.with
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** All the commands somebody saved */
@Composable
fun SnippetsPage(app: App, go: Navigation) {
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val juiceSsh = remember { JuiceSsh.isThere(context) }
    var problem by remember { mutableStateOf<Said?>(null) }
    var add by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Snippet?>(null) }
    var delete by remember { mutableStateOf<Snippet?>(null) }
    val all = saved?.snippets.orEmpty()

    fun bring() {
        scope.launch {
            try {
                val theirs = JuiceSsh.snippets(context)
                val before = app.store.ready().snippets
                val new = before.with(theirs).size - before.size
                app.store.add(theirs)
                problem = if (theirs.isEmpty()) Said(R.string.snippets_none_there) else Said(R.string.snippets_brought, new, theirs.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "JuiceSSH's snippets", e)
                problem = (e as? Problem)?.said ?: Said(R.string.juicessh_silent_why, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) bring() else problem = Said(R.string.snippets_not_allowed) }
    val ask = { if (context.checkSelfPermission(JuiceSsh.SNIPPETS) == PackageManager.PERMISSION_GRANTED) bring() else permission.launch(JuiceSsh.SNIPPETS) }

    NoKeyboard()
    Page(
        stringResource(R.string.snippets), go::back,
        actions = { if (juiceSsh) More { close -> Item(stringResource(R.string.snippets_bring), Icons.Filled.MoveToInbox) { close(); ask() } } },
        button = {
            ExtendedFloatingActionButton({ add = true }) {
                Icon(Icons.Filled.Add, null)
                Text(stringResource(R.string.snippet_add), Modifier.padding(start = 12.dp))
            }
        },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            problem?.let { Note(it.text()) { TextButton({ problem = null }) { Text(stringResource(R.string.ok)) } } }
            if (all.isEmpty()) {
                Nothing(stringResource(R.string.no_snippets), stringResource(R.string.no_snippets_more), Modifier.weight(1f).fillMaxWidth(), Icons.Filled.Code)
                if (juiceSsh) TextButton(ask, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 96.dp)) { Text(stringResource(R.string.snippets_bring)) }
            } else {
                LazyColumn(contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(all, { it.id }) { snippet ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                            SnippetLine(snippet, { edit = snippet }) {
                                More { close ->
                                    Item(stringResource(R.string.edit), Icons.Filled.Edit) { close(); edit = snippet }
                                    Item(stringResource(R.string.delete), Icons.Filled.Delete) { close(); delete = snippet }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (add) SnippetDialog(null, { add = false }, app.store::put)
    edit?.let { SnippetDialog(it, { edit = null }, app.store::put) }
    delete?.let { snippet ->
        Ask(stringResource(R.string.delete_snippet, snippet.title), snippet.text, stringResource(R.string.delete), { delete = null }, danger = true) { app.store.remove(snippet) }
    }
}

@Composable
private fun SnippetLine(snippet: Snippet, click: () -> Unit, end: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = click).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        if (snippet.name.isNotBlank()) Text(snippet.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(snippet.text.trim(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    end()
}

@Composable
fun SnippetDialog(old: Snippet?, no: () -> Unit, done: (Snippet) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(old?.text.orEmpty()) }
    var enter by rememberSaveable { mutableStateOf(old?.enter != false) }
    FormDialog(
        stringResource(if (old == null) R.string.snippet_add else R.string.snippet_edit), no,
        yes = {
            TextButton({
                no()
                done((old ?: Snippet(text = "")).copy(name = name.trim(), text = text.trim('\n', '\r'), enter = enter))
            }, enabled = text.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
    ) {
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.snippet_name)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.snippet_text)) }, minLines = 2, maxLines = 8,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        )
        OnOff(stringResource(R.string.snippet_enter), stringResource(R.string.snippet_enter_more), enter, sides = 0.dp) { enter = it }
    }
}

/** In a terminal: a tap on one, and it's there */
@Composable
fun SnippetSheet(app: App, go: Navigation, tab: Tab, no: () -> Unit) {
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val all = saved?.snippets.orEmpty()
    var add by remember { mutableStateOf(false) }
    Sheet(no) {
        Text(stringResource(R.string.snippets), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
        if (all.isEmpty()) {
            Text(stringResource(R.string.no_snippets_more), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(all, { it.id }) { snippet ->
                SnippetLine(snippet, {
                    no()
                    tab.enter(snippet)
                }) { if (snippet.enter) Icon(Icons.Filled.PlayArrow, stringResource(R.string.snippet_enter), Modifier.padding(12.dp)) }
            }
        }
        Item(stringResource(R.string.snippet_add), Icons.Filled.Add) { add = true }
        if (all.isNotEmpty()) Item(stringResource(R.string.snippets_manage), Icons.Filled.Edit) { no(); go.go(Page.SNIPPETS) }
    }
    if (add) SnippetDialog(null, { add = false }, app.store::put)
}
