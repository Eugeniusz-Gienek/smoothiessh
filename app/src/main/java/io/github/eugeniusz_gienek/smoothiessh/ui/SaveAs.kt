package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.eugeniusz_gienek.smoothiessh.Paper
import io.github.eugeniusz_gienek.smoothiessh.Paths
import io.github.eugeniusz_gienek.smoothiessh.Phone
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.RemoteFile
import io.github.eugeniusz_gienek.smoothiessh.Said
import io.github.eugeniusz_gienek.smoothiessh.app
import io.github.eugeniusz_gienek.smoothiessh.said
import kotlinx.coroutines.CancellationException

/** What a file may be called */
fun isFileName(name: String) = name.isNotBlank() && '/' !in name && name != "." && name != ".."

/** Another name or another folder for a text, on the same server */
@Composable
fun SaveAs(paper: Paper, no: () -> Unit, yes: (String) -> Unit) {
    val app = LocalContext.current.app
    var folder by remember { mutableStateOf(Paths.parent(paper.path) ?: "/") }
    val dot = paper.name.lastIndexOf('.').takeIf { it > 0 } ?: paper.name.length
    var name by remember { mutableStateOf(TextFieldValue(paper.name, TextRange(0, dot))) }
    var files by remember { mutableStateOf<List<RemoteFile>?>(null) }
    var problem by remember { mutableStateOf<Said?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val fine = isFileName(name.text)
    val finish = { if (fine) yes(Paths.join(folder, name.text)) }

    LaunchedEffect(folder, attempt) {
        files = null
        problem = null
        try {
            files = paper.look(folder).sortedWith(compareByDescending(RemoteFile::folder).thenBy(String.CASE_INSENSITIVE_ORDER, RemoteFile::name))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.said()
        }
    }
    BackHandler(onBack = no)
    Page(stringResource(R.string.save_as), no) { inside ->
        Column(Modifier.padding(inside).fillMaxSize().imePadding()) {
            Steps(folder, app.phone.home.path.takeIf { paper.server == Phone.ID }) { folder = it }
            problem?.let { Note(it.text()) { TextButton({ attempt++ }) { Text(stringResource(R.string.try_again)) } } }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val all = files
                if (all == null && problem == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                val list = remember(folder) { LazyListState() }
                LazyColumn(Modifier.fillMaxSize(), list) {
                    items(all.orEmpty().filter { app.settings.hiddenFiles || !it.hidden }, { it.path }) { file ->
                        Line(
                            file.name, null,
                            // The name of another file is a good begin for this one
                            Modifier.clickable { if (file.folder) folder = file.path else name = TextFieldValue(file.name, TextRange(file.name.length)) },
                            start = {
                                if (file.folder) {
                                    Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.tertiary)
                                } else {
                                    Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    name, { name = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.file_called)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { finish() },
                )
                Button(finish, enabled = fine) { Text(stringResource(R.string.save)) }
            }
        }
    }
}
