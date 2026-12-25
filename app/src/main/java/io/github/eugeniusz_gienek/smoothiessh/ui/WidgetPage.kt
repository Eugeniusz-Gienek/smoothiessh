@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Phone
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Widgets

/** What a widget shows: one server, perhaps with a snippet, or a list of them */
@Composable
fun WidgetPage(app: App, widget: Int, single: Boolean, no: () -> Unit, done: () -> Unit) {
    val saved by app.store.saved.collectAsStateWithLifecycle()
    var server by rememberSaveable { mutableStateOf<String?>(null) }
    val all = saved ?: return
    val host = server
    val back = { if (host != null) server = null else no() }
    BackHandler(host != null) { server = null }

    fun choose(server: String, snippet: String?) {
        app.widgets.choose(widget, Widgets.Choice(server, snippet))
        done()
    }

    Page(stringResource(if (!single) R.string.widget_which_group else if (host == null) R.string.widget_which else R.string.widget_what), back) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize()) {
            when {
                !single -> {
                    item {
                        Line(stringResource(R.string.all_groups), null, Modifier.clickable {
                            app.widgets.choose(widget, null as String?)
                            done()
                        })
                    }
                    items(all.groups, { it.id }) { group ->
                        Line(group.name, all.hosts.filter { it.id in group.hosts }.joinToString { it.title }, Modifier.clickable {
                            app.widgets.choose(widget, group.id)
                            done()
                        })
                    }
                }
                host == null -> {
                    // Without snippets, there's nothing more to ask
                    val next = { id: String -> if (all.snippets.isEmpty()) choose(id, null) else server = id }
                    // With Telnet, one has to log in there first
                    items(all.hosts, { it.id }) { one -> Line(one.title, one.subtitle, Modifier.clickable { if (one.kind.ssh) next(one.id) else choose(one.id, null) }) }
                    item { Line(stringResource(R.string.phone), stringResource(R.string.phone_more), Modifier.clickable { next(Phone.ID) }) }
                }
                else -> {
                    item { Line(stringResource(R.string.widget_only_open), null, Modifier.clickable { choose(host, null) }) }
                    items(all.snippets, { it.id }) { Line(it.title, it.text.trim(), Modifier.clickable { choose(host, it.id) }) }
                }
            }
        }
    }
}
