@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.app.Activity
import android.app.KeyguardManager
import android.net.Uri
import android.text.format.DateUtils
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.Age
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Backup
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Problem
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said
import io.github.eugeniusz_gienek.smoothiessh.Saved
import io.github.eugeniusz_gienek.smoothiessh.nameAndSize
import io.github.eugeniusz_gienek.smoothiessh.said
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "3 servers, 1 key", without what there's none of. Null if there's nothing at all */
@Composable
private fun count(servers: Int, keys: Int, groups: Int, snippets: Int): String? = listOfNotNull(
    if (servers > 0) pluralStringResource(R.plurals.count_servers, servers, servers) else null,
    if (keys > 0) pluralStringResource(R.plurals.count_keys, keys, keys) else null,
    if (groups > 0) pluralStringResource(R.plurals.count_groups, groups, groups) else null,
    if (snippets > 0) pluralStringResource(R.plurals.count_snippets, snippets, snippets) else null,
).joinToString().ifEmpty { null }

/** Everything in one file, locked with a password */
@Composable
fun BackupPage(app: App, go: Navigation) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by app.store.saved.collectAsStateWithLifecycle()
    // Not saveable: Android would write them down somewhere
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var data by remember { mutableStateOf<ByteArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<Said?>(null) }
    val fine = password.length >= Backup.SHORTEST && password == again

    fun work(what: suspend () -> Unit) {
        scope.launch {
            busy = true
            problem = null
            try {
                what()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "No backup", e)
                problem = e.said()
            } finally {
                busy = false
            }
        }
    }

    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val file = data
        data = null
        if (uri != null) {
            work {
                // Android may have ended the app in the meantime, and then there's nothing to write any more
                if (file == null) {
                    Backup.forget(context, uri)
                    throw Problem(R.string.backup_again)
                }
                Backup.write(context, uri, file)
                app.settings.lastBackup = System.currentTimeMillis()
                done = context.nameAndSize(uri).first
                password = ""
                again = ""
            }
        }
    }

    fun lock() = work {
        data = Backup.make(app, password)
        place.launch(Backup.name())
    }

    // Whoever holds an unlocked phone for a moment shouldn't be able to take all the keys with them
    val owner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) lock() }
    val title = stringResource(R.string.backup_who)
    val more = stringResource(R.string.backup_who_more)

    fun start() {
        // The newer way to ask is only there from Android 11 on, and this one still works everywhere
        @Suppress("DEPRECATION")
        val ask = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, more)
        if (ask == null) lock() else owner.launch(ask)
    }

    NoKeyboard()
    Page(stringResource(R.string.backup_make), go::back) { inside ->
        val name = done
        if (name != null) {
            Column(Modifier.padding(inside).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Nothing(stringResource(R.string.backup_done), stringResource(R.string.backup_done_more, name), Modifier.fillMaxWidth(), Icons.Filled.CheckCircle)
                Button(go::back) { Text(stringResource(R.string.ok)) }
            }
            return@Page
        }
        Column(Modifier.padding(inside).imePadding().verticalScroll(rememberScrollState())) {
            problem?.let { Note(it.text()) }
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.backup_how), style = MaterialTheme.typography.bodyMedium)
                saved?.let { all -> count(all.hosts.size, all.keys.size, all.groups.size, all.snippets.size)?.let { Text(it, style = MaterialTheme.typography.titleMedium) } }
                Text(stringResource(R.string.backup_password_how), style = MaterialTheme.typography.bodyMedium)
                SecretField(
                    password, { password = it }, stringResource(R.string.backup_password), Modifier.fillMaxWidth(),
                    if (password.length < Backup.SHORTEST) stringResource(R.string.backup_password_short, Backup.SHORTEST) else null,
                )
                val differs = again.isNotEmpty() && !password.startsWith(again)
                SecretField(
                    again, { again = it }, stringResource(R.string.backup_password_again), Modifier.fillMaxWidth(),
                    if (differs) stringResource(R.string.backup_password_differs) else null, differs,
                ) { if (fine && !busy) start() }
                Button(::start, Modifier.fillMaxWidth(), enabled = fine && !busy && data == null) {
                    if (busy) Busy(stringResource(R.string.backup_locking)) else Text(stringResource(R.string.backup_save))
                }
            }
        }
    }
}

@Composable
private fun Busy(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    Text(text)
}

/** Opens a backup, says what's in there, and only then changes something */
@Composable
fun RestorePage(app: App, go: Navigation) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val here = app.store.saved.collectAsStateWithLifecycle().value ?: return
    var name by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<ByteArray?>(null) }
    var password by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf<Backup?>(null) }
    var problem by remember { mutableStateOf<Said?>(null) }
    var sure by remember { mutableStateOf(false) }

    fun work(what: suspend () -> Unit) {
        scope.launch {
            busy = true
            problem = null
            try {
                what()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Age.WrongPassword) {
                wrong = true
            } catch (e: Exception) {
                Log.w(Connection.TAG, "No backup", e)
                problem = e.said()
            } finally {
                busy = false
            }
        }
    }

    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            work {
                file = null
                backup = null
                password = ""
                file = Backup.read(context, uri)
                name = context.nameAndSize(uri).first
            }
        }
    }

    fun open() = work {
        backup = Backup.open(file ?: return@work, password)
        password = ""
    }

    fun finish() {
        Toast.makeText(context, R.string.backup_brought, Toast.LENGTH_LONG).show()
        go.home()
    }

    fun replace(all: Backup) {
        app.store.replace(all.saved)
        all.settings(app.settings)
        finish()
    }

    Page(stringResource(R.string.backup_restore), go::back) { inside ->
        Column(Modifier.padding(inside).imePadding().verticalScroll(rememberScrollState())) {
            problem?.let { Note(it.text()) }
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
                val opened = backup
                if (file == null) {
                    Text(stringResource(R.string.backup_choose_more), style = MaterialTheme.typography.bodyMedium)
                    Button({ choose.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = !busy) { Text(stringResource(R.string.backup_choose)) }
                } else if (opened == null) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    SecretField(
                        password, { password = it; wrong = false }, stringResource(R.string.backup_password), Modifier.fillMaxWidth(),
                        if (wrong) stringResource(R.string.backup_wrong) else null, wrong,
                    ) { if (password.isNotEmpty() && !busy) open() }
                    Button(::open, Modifier.fillMaxWidth(), enabled = password.isNotEmpty() && !busy) {
                        if (busy) Busy(stringResource(R.string.backup_opening)) else Text(stringResource(R.string.backup_open))
                    }
                } else {
                    val date = DateUtils.formatDateTime(context, opened.made, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)
                    Text(stringResource(R.string.backup_from, date), style = MaterialTheme.typography.titleMedium)
                    val all = opened.saved
                    count(all.hosts.size, all.keys.size, all.groups.size, all.snippets.size)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    if (here.hosts.isEmpty() && here.keys.isEmpty()) {
                        Button({ replace(opened) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_bring)) }
                    } else {
                        Both(here, all, { app.store.add(all); finish() }) { sure = true }
                    }
                }
            }
        }
    }
    val opened = backup
    if (sure && opened != null) {
        Ask(stringResource(R.string.backup_replace_sure), stringResource(R.string.backup_replace_more), stringResource(R.string.replace), { sure = false }, danger = true) { replace(opened) }
    }
}

/** There's something on the phone already */
@Composable
private fun Both(here: Saved, backup: Saved, add: () -> Unit, replace: () -> Unit) {
    val together = remember(here, backup) { here.with(backup) }
    val new = count(together.hosts.size - here.hosts.size, together.keys.size - here.keys.size, together.groups.size - here.groups.size, together.snippets.size - here.snippets.size)
    if (together == here) {
        Text(stringResource(R.string.backup_nothing_new))
    } else {
        Text(stringResource(R.string.backup_add_more, new ?: stringResource(R.string.backup_details)), style = MaterialTheme.typography.bodyMedium)
        Button(add, Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_add)) }
    }
    Text(stringResource(R.string.backup_replace_more), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(replace, Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_replace)) }
}
