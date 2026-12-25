@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Key
import io.github.eugeniusz_gienek.smoothiessh.Keys
import io.github.eugeniusz_gienek.smoothiessh.Problem
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said
import io.github.eugeniusz_gienek.smoothiessh.nameAndSize
import io.github.eugeniusz_gienek.smoothiessh.said
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A key that's just being imported: what's in the file, and what it's called */
private class Import(val name: String, val text: String)

@Composable
fun KeysPage(app: App, go: Navigation) {
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val newName = stringResource(R.string.key_name_new)
    var problem by remember { mutableStateOf<Said?>(null) }
    var delete by remember { mutableStateOf<Key?>(null) }
    var naming by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf<Import?>(null) }
    var wrong by remember { mutableStateOf(false) }

    fun work(what: suspend () -> Unit) {
        scope.launch {
            problem = null
            try {
                what()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.said()
            }
        }
    }

    fun read(import: Import, passphrase: String? = null, keep: Boolean = false) = work {
        try {
            app.store.put(Keys.read(app, import.name, import.text, passphrase, keep))
            locked = null
        } catch (_: Keys.Locked) {
            wrong = passphrase != null
            locked = import
        }
    }

    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            work {
                val import = withContext(Dispatchers.IO) {
                    // Nobody has a key this big. It's probably a photo
                    val data = context.contentResolver.openInputStream(uri)?.use { it.readNBytesUpTo(100_000) } ?: throw Problem(R.string.problem_phone_file)
                    Import(context.nameAndSize(uri).first, String(data))
                }
                read(import)
            }
        }
    }

    Page(
        stringResource(R.string.keys), go::back,
        actions = {
            More { close ->
                Item(stringResource(R.string.create_key), Icons.Filled.Add) { close(); naming = true }
                Item(stringResource(R.string.import_file), Icons.Filled.FileOpen) { close(); file.launch(arrayOf("*/*")) }
                Item(stringResource(R.string.import_clipboard), Icons.Filled.ContentPaste) {
                    close()
                    val text = context.clipboard()
                    if (text == null) problem = Said(R.string.clipboard_empty) else read(Import(newName, text))
                }
            }
        },
    ) { inside ->
        val keys = saved?.keys.orEmpty()
        Column(Modifier.padding(inside).fillMaxSize()) {
            problem?.let { Note(it.text()) { TextButton({ problem = null }) { Text(stringResource(R.string.ok)) } } }
            if (keys.isEmpty()) {
                Nothing(stringResource(R.string.no_keys), stringResource(R.string.no_keys_more), Modifier.weight(1f).fillMaxWidth(), Icons.Filled.Key)
                Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                    TextButton({ file.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.import_file)) }
                    TextButton({ naming = true }) { Text(stringResource(R.string.create_key)) }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(keys, { it.id }) { key ->
                        Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                            Line(
                                key.name, key.type + " …" + key.public.trimEnd('=').takeLast(8),
                                start = { Icon(Icons.Filled.Key, null) },
                                end = {
                                    More { close ->
                                        Item(stringResource(R.string.copy_public), Icons.Filled.ContentCopy) {
                                            close()
                                            context.copy(key.line)
                                            Toast.makeText(context, R.string.copied_public, Toast.LENGTH_LONG).show()
                                        }
                                        Item(stringResource(R.string.share_public), Icons.Filled.Share) {
                                            close()
                                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, key.line)
                                            context.startActivity(Intent.createChooser(send, null))
                                        }
                                        Item(stringResource(R.string.delete), Icons.Filled.Delete) { close(); delete = key }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    if (naming) {
        AskName(stringResource(R.string.create_key), stringResource(R.string.key_name), newName, { naming = false }) { name ->
            work { app.store.put(Keys.create(app, name.trim())) }
        }
    }
    locked?.let { import ->
        var passphrase by remember(import) { mutableStateOf("") }
        var keep by remember(import) { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { locked = null },
            title = { Text(stringResource(R.string.passphrase_wanted)) },
            text = {
                Column {
                    SecretField(
                        passphrase, { passphrase = it; wrong = false }, stringResource(R.string.passphrase), Modifier.fillMaxWidth(),
                        if (wrong) stringResource(R.string.key_wrong_passphrase) else null, wrong,
                    ) { read(import, passphrase, keep) }
                    Row(Modifier.fillMaxWidth().clickable { keep = !keep }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keep, { keep = it })
                        Text(stringResource(R.string.remember))
                    }
                }
            },
            confirmButton = { TextButton({ read(import, passphrase, keep) }, enabled = passphrase.isNotEmpty()) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton({ locked = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    delete?.let { key ->
        Ask(stringResource(R.string.delete_key, key.name), stringResource(R.string.delete_key_more), stringResource(R.string.delete), { delete = null }, danger = true) {
            app.store.remove(key)
        }
    }
}

private fun java.io.InputStream.readNBytesUpTo(size: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val part = ByteArray(8192)
    while (out.size() < size) {
        val n = read(part)
        if (n < 0) break
        out.write(part, 0, n)
    }
    return out.toByteArray()
}
