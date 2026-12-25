package io.github.eugeniusz_gienek.smoothiessh

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import io.github.eugeniusz_gienek.smoothiessh.ui.plainColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** What's on the home screen: servers that are only one tap away */
class Widgets(private val app: App) {
    private val file = app.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** Not every phone has them */
    private val manager: AppWidgetManager? get() = AppWidgetManager.getInstance(app)

    /** @property snippet the id of what's run there, null for nothing */
    data class Choice(val server: String, val snippet: String?)

    fun choice(widget: Int): Choice? = file.getString("server $widget", null)?.let { Choice(it, file.getString("snippet $widget", null)) }

    fun choose(widget: Int, choice: Choice) {
        file.edit { putString("server $widget", choice.server).putString("snippet $widget", choice.snippet) }
        update(widget)
    }

    /** The group of servers a list shows, null for all */
    fun group(widget: Int): String? = file.getString("group $widget", null)

    fun choose(widget: Int, group: String?) {
        file.edit { putString("group $widget", group) }
        update(widget)
    }

    fun forget(widgets: IntArray) = file.edit { for (widget in widgets) for (what in listOf("server", "snippet", "group")) remove("$what $widget") }

    private fun all(kind: Class<out AppWidgetProvider>): IntArray = manager?.getAppWidgetIds(ComponentName(app, kind)) ?: IntArray(0)

    /** Whenever something changes that can be seen there */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    fun watch(scope: CoroutineScope) {
        val settings = app.settings
        val open = app.connections.list.flatMapLatest { all ->
            if (all.isEmpty()) flowOf(emptySet()) else combine(all.map { one -> combine(one.state, one.apart) { state, apart -> one.host.id.takeIf { apart || state is Connection.State.Connected } } }) { it.filterNotNull().toSet() }
        }
        scope.launch {
            combine(app.store.saved, open, snapshotFlow { listOf(settings.look, settings.night, settings.black) }) { saved, now, look -> Triple(saved?.let { it.hosts to it.groups }, now, look) }
                .distinctUntilChanged().debounce(300).collect { update() }
        }
    }

    fun update() {
        for (kind in listOf(ServerWidget::class.java, ServersWidget::class.java)) all(kind).forEach(::update)
    }

    fun update(widget: Int) {
        val manager = manager ?: return
        val kind = manager.getAppWidgetInfo(widget)?.provider?.className ?: return
        if (kind == ServerWidget::class.java.name) {
            manager.updateAppWidget(widget, one(widget))
        } else {
            manager.updateAppWidget(widget, list(widget))
            @Suppress("DEPRECATION")
            manager.notifyAppWidgetViewDataChanged(widget, R.id.widget_list)
        }
    }

    private fun one(widget: Int) = RemoteViews(app.packageName, R.layout.widget_server).apply {
        val choice = choice(widget)
        val host = choice?.server?.let(::host)
        val snippet = choice?.snippet?.let { id -> app.store.saved.value?.snippets?.find { it.id == id } }
        color(R.id.widget_back, "setColorFilter") { it.surfaceContainer }
        color(R.id.widget_icon, "setColorFilter") { it.primary }
        color(R.id.widget_name, "setTextColor") { it.onSurface }
        val name = when {
            host == null -> app.getString(R.string.widget_choose)
            snippet != null -> snippet.title
            else -> host.title
        }
        setTextViewText(R.id.widget_name, name)
        setViewVisibility(R.id.widget_dot, if (host != null && isOpen(host)) View.VISIBLE else View.INVISIBLE)
        setInt(R.id.widget_dot, "setColorFilter", OPEN)
        val intent = if (host == null) {
            Intent(app, WidgetActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        } else {
            Intent(app, JumpActivity::class.java).setData(address(host.id, snippet?.id))
        }
        setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(app, widget, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        setContentDescription(android.R.id.background, if (host != null && snippet != null) "${host.title}: $name" else name)
    }

    private fun list(widget: Int) = RemoteViews(app.packageName, R.layout.widget_servers).apply {
        val group = group(widget)?.let { id -> app.store.saved.value?.groups?.find { it.id == id } }
        color(R.id.widget_back, "setColorFilter") { it.surfaceContainer }
        color(R.id.widget_title, "setTextColor") { it.primary }
        color(R.id.widget_empty, "setTextColor") { it.onSurface }
        setTextViewText(R.id.widget_title, group?.name ?: app.getString(R.string.app_name))
        setTextViewText(R.id.widget_empty, app.getString(R.string.no_servers))
        // Android only asks once for everything with the same address
        val lines = Intent(app, WidgetLines::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget).setData(Uri.fromParts("widget", widget.toString(), null))
        @Suppress("DEPRECATION")
        setRemoteAdapter(R.id.widget_list, lines)
        setEmptyView(R.id.widget_list, R.id.widget_empty)
        setOnClickPendingIntent(R.id.widget_title, PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        // Each line adds which server it is. It can only be our own page, and that one belongs to nobody else
        val change = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        setPendingIntentTemplate(R.id.widget_list, PendingIntent.getActivity(app, -1, Intent(app, JumpActivity::class.java), change or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    fun hosts(widget: Int): List<Host> {
        val saved = app.store.saved.value ?: return emptyList()
        val group = group(widget)?.let { id -> saved.groups.find { it.id == id } } ?: return saved.hosts
        return saved.hosts.filter { it.id in group.hosts }
    }

    fun line(host: Host) = RemoteViews(app.packageName, R.layout.widget_line).apply {
        setTextViewText(R.id.widget_name, host.title)
        setTextViewText(R.id.widget_more, (if (host.kind == Kind.SSH) "" else "${host.kind.label} · ") + host.subtitle)
        color(R.id.widget_name, "setTextColor") { it.onSurface }
        color(R.id.widget_more, "setTextColor") { it.onSurfaceVariant }
        if (isOpen(host)) setInt(R.id.widget_dot, "setColorFilter", OPEN) else color(R.id.widget_dot, "setColorFilter") { it.outlineVariant }
        setOnClickFillInIntent(R.id.widget_line, Intent().setData(address(host.id, null)))
    }

    private fun host(id: String): Host? = if (id == Phone.ID) app.phone.host() else app.store.host(id)

    private fun isOpen(host: Host) = app.connections.find(host.id)?.let { it.apart.value || it.state.value is Connection.State.Connected } == true

    /** Newer phones switch between light and dark themselves, the others only when they hear about it from us */
    private fun RemoteViews.color(view: Int, method: String, which: (ColorScheme) -> Color) {
        val settings = app.settings
        fun color(dark: Boolean) = which(plainColors(app, settings.look, dark, settings.black)).toArgb()
        val night = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val fixed = settings.look.dark ?: when (settings.night) {
            Night.PHONE -> null
            Night.LIGHT -> false
            Night.DARK -> true
        }
        if (fixed == null && Build.VERSION.SDK_INT >= 31) setColorInt(view, method, color(false), color(true)) else setInt(view, method, color(fixed ?: night))
    }

    companion object {
        private const val OPEN = 0xff4caf50.toInt()

        /** Which server, and what to do there */
        fun address(server: String, snippet: String?): Uri = Uri.fromParts("server", server, snippet)
    }
}

/** One of them. It has to wait until the app knows its servers */
abstract class OwnWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgets: IntArray) {
        val app = context.app
        val pending = goAsync()
        app.scope.launch {
            withTimeoutOrNull(8_000) { app.store.ready() }
            widgets.forEach(app.widgets::update)
            pending.finish()
        }
    }

    override fun onDeleted(context: Context, widgets: IntArray) = context.app.widgets.forget(widgets)
}

/** A single server */
class ServerWidget : OwnWidget()

/** All servers, or those of a group */
class ServersWidget : OwnWidget()

/** Android fetches the lines of a list one by one */
class WidgetLines : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        private var hosts = emptyList<Host>()

        override fun onCreate() = Unit

        override fun onDataSetChanged() {
            runBlocking { withTimeoutOrNull(8_000) { app.store.ready() } }
            hosts = app.widgets.hosts(widget)
        }

        override fun onDestroy() = Unit

        override fun getCount() = hosts.size

        override fun getViewAt(position: Int): RemoteViews? = hosts.getOrNull(position)?.let(app.widgets::line)

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount() = 1

        override fun getItemId(position: Int) = hosts.getOrNull(position)?.id?.hashCode()?.toLong() ?: 0

        override fun hasStableIds() = true
    }
}

/**
 * Between a widget and the page with the terminal. Only SmoothieSSH itself can open it, so no other app can make it
 * connect somewhere or run something there.
 */
class JumpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val address = intent.data
        val server = address?.schemeSpecificPart
        if (server != null) app.wanted.value = Wanted(server, connect = true, snippet = address.fragment)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
