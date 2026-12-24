@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Authorize
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Handover
import io.github.eugeniusz_gienek.smoothiessh.JuiceSsh
import io.github.eugeniusz_gienek.smoothiessh.Key
import io.github.eugeniusz_gienek.smoothiessh.Keys
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said

/** JuiceSSH logs in to all these servers, and a key of SmoothieSSH stays there. First of all it says what's going to happen */
@Composable
fun HandoverPage(app: App, go: Navigation) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val work = app.handover
    val all by work.all.collectAsStateWithLifecycle()
    val running by work.running.collectAsStateWithLifecycle()
    val opening by work.opening.collectAsStateWithLifecycle()
    val problem by work.problem.collectAsStateWithLifecycle()
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val keys = saved?.keys.orEmpty()
    val newName = stringResource(R.string.key_name_new)
    var refused by remember { mutableStateOf(false) }
    // A new one is only made here, and kept when it's used
    var new by remember { mutableStateOf<Key?>(null) }
    var chosen by remember { mutableStateOf<String?>(null) }
    val key = keys.find { it.id == chosen } ?: new

    LaunchedEffect(Unit) {
        // Android ended the app in the meantime. What was done is saved, the rest has to be chosen again
        if (all.isEmpty()) go.back()
        chosen = app.store.ready().keys.lastOrNull { it.name == newName }?.id
        new = Keys.create(app, newName)
    }

    val page = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { work.opening.value?.result?.complete(it.data.takeIf { _ -> it.resultCode == Activity.RESULT_OK }) }
    LaunchedEffect(opening) {
        val now = opening ?: return@LaunchedEffect
        // Android doesn't open anything for an app that isn't on the screen
        owner.lifecycle.withResumed {
            if (now.take()) {
                try {
                    page.launch(now.intent)
                } catch (e: ActivityNotFoundException) {
                    Log.w(Connection.TAG, "JuiceSSH has no page for this", e)
                    now.result.complete(null)
                }
            }
        }
    }

    fun start() {
        refused = false
        // From now on it's one of the others
        key?.let {
            work.start(it)
            chosen = it.id
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) start() else refused = true }
    val back = {
        work.stop()
        go.back()
    }
    // Leaving means that nothing more should happen
    BackHandler(onBack = back)

    val done = all.count { it.step is Handover.Step.Done }
    val open = all.size - done
    val begun = all.any { it.step != Handover.Step.Waiting }
    val list = rememberLazyListState()
    LaunchedEffect(all) {
        // The one it's about has to be on the screen
        val now = all.indexOfFirst { it.step is Handover.Step.Working }
        if (now >= 0 && list.layoutInfo.visibleItemsInfo.none { it.key == all[now].server.id }) list.animateScrollToItem(now)
    }

    NoKeyboard()
    Page(
        stringResource(R.string.handover), back,
        bottom = {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                when {
                    running -> OutlinedButton(work::stop, Modifier.weight(1f)) { Text(stringResource(R.string.handover_stop)) }
                    open == 0 -> Button({ go.home() }, Modifier.weight(1f)) { Text(stringResource(R.string.handover_finish)) }
                    else -> {
                        if (done > 0) TextButton({ go.home() }) { Text(stringResource(R.string.handover_finish)) }
                        Button(
                            {
                                if (context.checkSelfPermission(JuiceSsh.LOGIN) == PackageManager.PERMISSION_GRANTED) start() else permission.launch(JuiceSsh.LOGIN)
                            },
                            Modifier.weight(1f), enabled = key != null,
                        ) { Text(pluralStringResource(R.plurals.handover_start, open, open)) }
                    }
                }
            }
        },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            val note = if (refused) Said(R.string.juicessh_not_allowed_login) else problem
            note?.let { Note(it.text()) }
            LazyColumn(Modifier.weight(1f), list) {
                if (!begun) {
                    item {
                        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(R.string.handover_how), style = MaterialTheme.typography.bodyMedium)
                            Heading(stringResource(R.string.handover_line))
                            key?.let { SelectionContainer { Code(Authorize.line(it)) } }
                        }
                    }
                    if (keys.isNotEmpty()) {
                        item {
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                Heading(stringResource(R.string.handover_key))
                                Choice(stringResource(R.string.handover_new_key), chosen == null) { chosen = null }
                                for (one in keys) Choice(one.name, chosen == one.id) { chosen = one.id }
                            }
                        }
                    }
                    item { Heading(stringResource(R.string.handover_servers), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) }
                } else {
                    item {
                        Text(pluralStringResource(R.plurals.handover_count, all.size, done, all.size), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
                items(all, { it.server.id }) { one -> OneServer(one, begun) }
            }
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

@Composable
private fun OneServer(one: Handover.One, begun: Boolean) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    val step = one.step
    if (begun) {
        Box(Modifier.size(24.dp), Alignment.Center) {
            when (step) {
                Handover.Step.Waiting -> Icon(Icons.Filled.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
                is Handover.Step.Working -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                is Handover.Step.Done ->
                    if (step.but == null) {
                        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                    } else {
                        Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.tertiary)
                    }
                is Handover.Step.Failed -> Icon(Icons.Filled.Error, null, tint = MaterialTheme.colorScheme.error)
            }
        }
    }
    Column(Modifier.weight(1f)) {
        Text(one.server.name, style = MaterialTheme.typography.bodyLarge)
        val more = when (step) {
            Handover.Step.Waiting -> about(one.server)
            is Handover.Step.Working -> step.what.text()
            is Handover.Step.Done -> step.but?.let { stringResource(R.string.handover_but, it.text()) } ?: stringResource(R.string.handover_done)
            is Handover.Step.Failed -> step.why.text()
        }
        // Not cut off, as it may be the reason why it doesn't work
        Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
