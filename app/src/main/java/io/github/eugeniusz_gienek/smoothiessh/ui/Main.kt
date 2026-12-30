package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Host
import io.github.eugeniusz_gienek.smoothiessh.MainActivity
import io.github.eugeniusz_gienek.smoothiessh.Phone
import io.github.eugeniusz_gienek.smoothiessh.Snippet

/** The pages of the app, as text so they survive when Android ends the app in the background */
object Page {
    const val SERVERS = "servers"
    const val KEYS = "keys"
    const val SNIPPETS = "snippets"
    const val LICENCES = "licences"
    const val SETTINGS = "settings"
    const val IMPORT = "import"
    const val HANDOVER = "handover"
    const val GUESTS = "guests"
    const val BACKUP = "backup"
    const val RESTORE = "restore"
    const val GROUP = "group "
    const val SERVER = "server "
    const val SESSION = "session "
    const val EDITOR = "editor "
}

class Navigation(private val pages: SnapshotStateList<String>) {
    val now get() = pages.last()
    val deep get() = pages.size > 1

    /** If one gets there by going back */
    fun over(page: String) = page in pages.dropLast(1)

    fun go(page: String) {
        pages += page
    }

    fun back() {
        if (deep) pages.removeAt(pages.lastIndex)
    }

    fun home() {
        while (deep) pages.removeAt(pages.lastIndex)
    }
}

@Composable
fun Main(app: App) {
    val pages = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>({ it.toList() }, { mutableStateListOf<String>().apply { addAll(it) } })) {
        mutableStateListOf(Page.SERVERS)
    }
    val go = remember(pages) { Navigation(pages) }
    val activity = LocalActivity.current as? MainActivity
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val incoming by app.incoming.collectAsStateWithLifecycle()
    LaunchedEffect(incoming) {
        // They need a server first. If there's a connection on the screen already, it's the one
        if (incoming.isNotEmpty() && !go.now.startsWith(Page.SESSION)) go.home()
    }

    fun connect(host: Host, snippet: Snippet? = null) {
        if (host.kind.ssh && host.user.isEmpty()) {
            // From JuiceSSH, and not complete yet
            go.go(Page.SERVER + host.id)
            return
        }
        app.connections.open(host, snippet)
        activity?.askForNotifications()
        go.home()
        go.go(Page.SESSION + host.id)
    }

    val wanted by app.wanted.collectAsStateWithLifecycle()
    LaunchedEffect(wanted) {
        val now = wanted ?: return@LaunchedEffect
        val host = if (now.server == Phone.ID) app.phone.host() else app.store.ready().hosts.find { it.id == now.server }
        val snippet = now.snippet?.let { id -> app.store.ready().snippets.find { it.id == id } }
        val open = app.connections.find(now.server)
        if (now.bell) {
            open?.browser?.visible = false
            open?.rang?.let { if (it in open.tabs.value) open.tab.value = it }
        }
        when {
            now.server == Page.GUESTS -> if (go.now != Page.GUESTS) {
                go.home()
                go.go(Page.GUESTS)
            }
            // It may be gone in the meantime
            open == null && (host == null || !now.connect) -> Unit
            // One of its files is in the editor. That's where somebody has left off
            !now.connect && !now.bell && go.now.startsWith(Page.EDITOR) && go.over(Page.SESSION + now.server) -> Unit
            now.connect && host != null && (snippet != null || open == null || open.state.value !is Connection.State.Connected) -> connect(host, snippet)
            go.now != Page.SESSION + now.server -> {
                go.home()
                go.go(Page.SESSION + now.server)
            }
        }
        app.wanted.value = null
    }

    BackHandler(go.deep) { go.back() }
    Surface(color = MaterialTheme.colorScheme.background) {
        val page = go.now
        when {
            page == Page.KEYS -> KeysPage(app, go)
            page == Page.LICENCES -> LicencesPage(app, go)
            page == Page.SNIPPETS -> SnippetsPage(app, go)
            page == Page.SETTINGS -> SettingsPage(app, go)
            page == Page.IMPORT -> ImportPage(app, go)
            page == Page.HANDOVER -> HandoverPage(app, go)
            page == Page.GUESTS -> GuestsPage(app, go)
            page == Page.BACKUP -> BackupPage(app, go)
            page == Page.RESTORE -> RestorePage(app, go)
            page.startsWith(Page.GROUP) -> GroupPage(app, go, page.removePrefix(Page.GROUP))
            page.startsWith(Page.EDITOR) -> EditorPage(app, go, page.removePrefix(Page.EDITOR))
            page.startsWith(Page.SERVER) -> ServerPage(app, go, page.removePrefix(Page.SERVER)) { connect(it) }
            page.startsWith(Page.SESSION) -> {
                val connection = connections.find { it.host.id == page.removePrefix(Page.SESSION) }
                if (connection != null) SessionPage(app, go, connection) else LaunchedEffect(page) { go.home() }
            }
            else -> ServersPage(app, go) { connect(it) }
        }
    }
    GoodbyeQuestion(app)
}
