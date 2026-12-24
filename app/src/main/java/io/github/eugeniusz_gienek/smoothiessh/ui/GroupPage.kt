@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Group
import io.github.eugeniusz_gienek.smoothiessh.R

/** The name of a group and its servers, picked from all there are */
@Composable
fun GroupPage(app: App, go: Navigation, id: String) {
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val old = remember(id) { app.store.saved.value?.groups?.find { it.id == id } }
    var name by rememberSaveable(id) { mutableStateOf(old?.name.orEmpty()) }
    var chosen by rememberSaveable(id) { mutableStateOf(old?.hosts.orEmpty().toList()) }
    val taken = saved?.groups.orEmpty().any { it.id != old?.id && it.name.equals(name.trim(), ignoreCase = true) }

    Page(
        stringResource(if (old == null) R.string.new_group else R.string.edit_group), go::back,
        bottom = {
            Button(
                {
                    val group = (old ?: Group(name = "")).copy(name = name.trim(), hosts = chosen.toSet())
                    app.store.put(group)
                    app.settings.group = group.id
                    go.back()
                },
                Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(16.dp), enabled = name.isNotBlank() && !taken,
            ) { Text(stringResource(R.string.save)) }
        },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                label = { Text(stringResource(R.string.group_name)) }, singleLine = true, isError = taken,
                supportingText = if (taken) { { Text(stringResource(R.string.group_taken)) } } else null,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            )
            Text(stringResource(R.string.group_servers), Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            LazyColumn(Modifier.weight(1f)) {
                items(saved?.hosts.orEmpty(), { it.id }) { host ->
                    val on = host.id in chosen
                    val toggle = { chosen = if (on) chosen - host.id else chosen + host.id }
                    Line(host.title, host.subtitle, Modifier.clickable(onClick = toggle), start = { Checkbox(on, { toggle() }) })
                }
            }
        }
    }
}
