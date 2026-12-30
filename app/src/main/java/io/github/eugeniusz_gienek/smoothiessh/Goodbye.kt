package io.github.eugeniusz_gienek.smoothiessh

import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Ends connections and terminals because somebody wants that. If there's a reason to, it asks before, see [Asking] */
class Goodbye(private val app: App) {
    /**
     * What's about to end.
     *
     * @property tab if it's only this terminal, and not all of the connection
     * @property guests if the connections other apps have here end, too, see [Door]
     * @property ending what ends with it, null as long as it's still looking
     * @property asking if somebody has to answer. Otherwise it's still finding out if that's necessary
     */
    data class Plan(
        val connections: List<Connection>,
        val tab: Tab? = null,
        val guests: Boolean = false,
        val ending: List<Ending>? = null,
        val asking: Boolean = false,
    )

    /** Something that's still going on */
    sealed interface Ending {
        val connection: Connection

        /**
         * @property terminal its number, null if there's only one
         * @property title null if the server only tells that there's something
         * @property stays if it goes on without us
         */
        data class Program(override val connection: Connection, val terminal: Int?, val title: String?, val stays: Boolean) : Ending

        /** The server doesn't tell */
        data class Unknown(override val connection: Connection) : Ending

        /** Files are on their way */
        data class Copying(override val connection: Connection) : Ending
    }

    private val state = MutableStateFlow<Plan?>(null)
    val plan: StateFlow<Plan?> = state
    private var work: Job? = null

    /** So only our own notification can end something, and not every app that can open ours */
    val secret = UUID.randomUUID().toString()

    /** What counts for this server at the moment */
    fun asking(connection: Connection): Asking {
        val own = if (connection.host.kind == Kind.PHONE) app.settings.phoneAsking else app.store.host(connection.host.id)?.asking
        return own ?: app.settings.asking
    }

    /** If there could be a question. One that isn't connected only stops trying */
    fun mayAsk(connection: Connection) = connection.there && asking(connection) != Asking.NEVER

    fun end(connection: Connection) = begin(Plan(listOf(connection)))

    /** A terminal that only shows a prompt isn't worth a question, the others are still there */
    fun end(connection: Connection, tab: Tab) = begin(Plan(listOf(connection), tab))

    fun endAll() = begin(Plan(app.connections.recent, guests = true))

    private fun begin(plan: Plan) {
        no()
        val careful = plan.connections.filter(::mayAsk)
        if (careful.isEmpty()) return finish(plan)
        val always = plan.tab == null && careful.any { asking(it) == Asking.ALWAYS }
        state.value = plan.copy(asking = always)
        work = app.scope.launch {
            launch { untilGone(plan) }
            val all = plan.connections.map { async { ending(it, plan.tab) } }.awaitAll().flatten()
            val worth = all.any { it.connection in careful && (it as? Ending.Program)?.stays != true }
            if (always || worth) state.value = plan.copy(ending = all, asking = true) else finish(plan)
        }
    }

    /** It can also end by itself while somebody thinks about it. Then there's nothing left to decide */
    private suspend fun untilGone(plan: Plan) {
        val there = plan.tab?.let { tab -> plan.connections.single().tabs.map { tab in it } } ?: app.connections.list.map { all -> plan.connections.any { it in all } }
        there.first { !it }
        no()
    }

    private suspend fun ending(connection: Connection, tab: Tab?): List<Ending> {
        val several = connection.tabs.value.size > 1
        val programs = connection.busy(tab?.let(::listOf) ?: connection.tabs.value).mapNotNull { (one, answer) ->
            when (answer) {
                is Busy.Answer.Nothing -> null
                is Busy.Answer.Unknown -> Ending.Unknown(connection)
                is Busy.Answer.Something -> Ending.Program(connection, one.number.takeIf { several }, answer.process?.title, answer.process?.stays == true)
            }
        }.distinct()
        val copying = tab == null && connection.transfers.list.value.any { !it.state.value.finished }
        return if (copying) programs + Ending.Copying(connection) else programs
    }

    /** @param never if nobody wants to be asked about these servers again */
    fun yes(never: Boolean) {
        val plan = state.value ?: return
        if (never) plan.connections.filter { asking(it) != Asking.NEVER }.forEach(::neverAgain)
        finish(plan)
    }

    fun no() {
        state.value = null
        work?.cancel()
        work = null
    }

    private fun neverAgain(connection: Connection) {
        if (connection.host.kind == Kind.PHONE) {
            app.settings.phoneAsking = Asking.NEVER
        } else {
            app.store.host(connection.host.id)?.let { app.store.put(it.copy(asking = Asking.NEVER)) }
        }
    }

    private fun finish(plan: Plan) {
        no()
        if (plan.tab != null) {
            plan.connections.single().close(plan.tab)
            return
        }
        for (one in plan.connections) if (one in app.connections.list.value) app.connections.close(one)
        if (plan.guests) app.door.guests.value.forEach(app.door::leave)
    }
}
