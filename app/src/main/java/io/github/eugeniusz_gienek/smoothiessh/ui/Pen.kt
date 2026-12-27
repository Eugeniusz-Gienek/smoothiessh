package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.magnifier
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.eugeniusz_gienek.smoothiessh.Grab
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Span
import io.github.eugeniusz_gienek.smoothiessh.Spot
import io.github.eugeniusz_gienek.smoothiessh.Tab
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.connectbot.terminal.SelectionController

/**
 * For selecting something in the terminal, like with a pen for marking text: nothing is selected before somebody draws over
 * it or taps on it. The terminal stands still until the pen is put away.
 */
class Pen(private val tab: Tab) {
    private var grip by mutableStateOf<Grip?>(null)

    /** If the terminal tells enough for it */
    val works get() = grip != null

    /** What's selected, or null */
    val span: Span? get() = grip?.range()?.let { (row, column, toRow, toColumn) -> Span(Spot(row, column), Spot(toRow, toColumn)) }
    val cellWidth get() = grip!!.cellWidth()
    val cellHeight get() = grip!!.cellHeight()
    val top get() = grip!!.top()
    val shown get() = grip!!.shown()
    val cursor get() = grip!!.cursor()

    fun take(controller: SelectionController) {
        grip = Grip.of(controller)
    }

    fun begin() = tab.hold(true)

    fun end() {
        grip?.clear()
        tab.hold(false)
    }

    /** Below a finger */
    fun spot(at: Offset): Spot {
        val grip = grip!!
        val row = (at.y / grip.cellHeight()).toInt().coerceIn(0, grip.shown() - 1)
        return Spot((grip.top() + row).coerceIn(0, grip.rows - 1), (at.x / grip.cellWidth()).toInt().coerceIn(0, grip.columns() - 1))
    }

    private fun mark(span: Span) = grip!!.mark(span.from.row, span.from.column, span.to.row, span.to.column)

    fun put(span: Span?) {
        if (span == null) grip!!.clear() else mark(span)
    }

    fun between(one: Spot, other: Spot) = if (one <= other) Span(one, other) else Span(other, one)

    fun draw(from: Spot, to: Spot) {
        val now = between(from, to)
        if (now != span) mark(now)
    }

    /**
     * What's written there, or next to it: a finger covers several letters and hardly ever hits the one it wants.
     *
     * @param reach how far away it may be
     */
    private fun near(at: Offset, reach: Float): Spot? {
        val grip = grip!!
        val here = spot(at)
        var best: Spot? = null
        var least = reach
        for (row in here.row - 2..here.row + 2) {
            if (row < maxOf(0, top) || row >= minOf(grip.rows, top + shown)) continue
            val text = grip.text(row)
            val up = (row - top) * cellHeight
            val high = maxOf(up - at.y, at.y - up - cellHeight, 0f)
            for (column in text.indices) {
                if (text[column].isWhitespace() || text[column] == '\u0000') continue
                val left = column * cellWidth
                val wide = maxOf(left - at.x, at.x - left - cellWidth, 0f)
                val far = hypot(wide, high)
                if (far < least || far == 0f) {
                    least = far
                    best = Spot(row, column)
                }
            }
        }
        return best
    }

    /** What's there, or more of it. Returns if there's something at all */
    fun tap(at: Offset, reach: Float): Boolean {
        mark(Grab(grip!!).next(near(at, reach) ?: return false, span) ?: return false)
        return true
    }

    /** Only what's there, while somebody still looks for it */
    fun aim(at: Offset, reach: Float) {
        val new = near(at, reach)?.let { Grab(grip!!).thing(it) } ?: return
        if (new != span) mark(new)
    }

    fun line() {
        val now = span ?: return
        val grab = Grab(grip!!)
        val from = grab.line(now.from)?.from ?: Spot(now.from.row, 0)
        val to = grab.line(now.to)?.to ?: now.to
        mark(Span(from, to))
    }

    fun all() {
        val grip = grip!!
        // Not what's empty below it
        for (row in grip.rows - 1 downTo 0) {
            val end = grip.text(row).indexOfLast { !it.isWhitespace() && it != '\u0000' }
            if (end >= 0) return mark(Span(Spot(0, 0), Spot(row, end)))
        }
    }

    /** Moves the beginning or the end by one letter */
    fun nudge(end: Boolean, by: Int) {
        val now = span ?: return
        val grab = Grab(grip!!)
        val new = if (end) now.copy(to = grab.move(now.to, by)) else now.copy(from = grab.move(now.from, by))
        if (new.from > new.to) return
        mark(new)
        val moved = if (end) new.to.row else new.from.row
        if (moved < top) scroll(top - moved) else if (moved >= top + shown) scroll(top + shown - 1 - moved)
    }

    fun scroll(rows: Int) = grip!!.scroll(rows)

    fun page(back: Boolean) = scroll(if (back) shown - 1 else 1 - shown)

    fun text(): String = grip?.copy().orEmpty()
}

private enum class Doing { NOTHING, DRAWING, AIMING, SCROLLING }

/** How long somebody holds something to see what it is, in milliseconds */
private const val HOLD = 300L

/** Nobody is as fast as that with two taps */
private const val BOUNCE = 45L

/** What changes so shortly before the finger is gone isn't meant, if it was somewhere else for so long before that */
private const val ROLL = 80L
private const val REST = 200L

/** Lies over the terminal as long as somebody selects something */
@Composable
fun PenLayer(pen: Pen, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    val color = MaterialTheme.colorScheme.primary
    val reach = with(LocalDensity.current) { 26.dp.toPx() }
    val edge = with(LocalDensity.current) { 36.dp.toPx() }
    // A finger that only taps isn't still. On a phone, it needs more than what's usual for that
    val slop = with(LocalDensity.current) { 12.dp.toPx() }
    val still = with(LocalDensity.current) { 4.dp.toPx() }
    val near = with(LocalDensity.current) { 24.dp.toPx() }
    val another = with(LocalDensity.current) { 64.dp.toPx() }
    // Where somebody draws at the moment
    var finger by remember(pen) { mutableStateOf<Offset?>(null) }

    // A line begins where the screen does, and from there Android goes back. It only does without that in a small part of the
    // edge, so that's where somebody was the last time, or where the last command is
    var last by remember(pen) { mutableStateOf<Offset?>(null) }
    var touched by remember(pen) { mutableLongStateOf(0L) }
    var wide by remember { mutableIntStateOf(0) }
    val edges = with(LocalDensity.current) { 32.dp.toPx() }
    val part = with(LocalDensity.current) { 100.dp.toPx() }

    /** Where the handles are: one below the first letter, one below the last. They can be somewhere outside the screen */
    fun handles(): Pair<Offset, Offset>? = pen.span?.let { (from, to) ->
        Offset(from.column * pen.cellWidth, (from.row - pen.top + 1) * pen.cellHeight) to Offset((to.column + 1) * pen.cellWidth, (to.row - pen.top + 1) * pen.cellHeight)
    }
    BackHandler {
        val drawing = last?.let { it.x < edges || it.x > wide - edges } == true && SystemClock.uptimeMillis() - touched < 1_500
        if (!drawing) pen.end()
    }
    Box(
        modifier.fillMaxSize().testTag("pen").onSizeChanged { wide = it.width }
            .magnifier(
                // The middle of the letter, not of the finger
                sourceCenter = { finger?.let { Offset(it.x, ((it.y / pen.cellHeight).toInt() + 0.5f) * pen.cellHeight) } ?: Offset.Unspecified },
                magnifierCenter = { finger?.let { it - Offset(0f, 76.dp.toPx()) } ?: Offset.Unspecified },
                zoom = 1.6f, size = DpSize(150.dp, 48.dp), cornerRadius = 24.dp,
            )
            .pointerInput(pen) {
                var gone = 0L
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    last = down.position
                    touched = SystemClock.uptimeMillis()
                    // The finger hasn't really been away
                    if (down.uptimeMillis - gone < BOUNCE) {
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        return@awaitEachGesture
                    }
                    // Whoever wants to move one of the ends touches it
                    val before = pen.span
                    fun far(handle: Offset) = (handle + Offset(0f, reach / 4) - down.position).getDistance()
                    val held = handles()?.let { (from, to) -> listOf(from, to).minBy(::far).takeIf { far(it) < reach } }
                    var anchor = pen.spot(down.position)
                    var shift = Offset.Zero
                    if (held != null && before != null) {
                        val first = held == handles()!!.first
                        anchor = if (first) before.to else before.from
                        // In the letter itself, not next to it
                        shift = held + Offset(pen.cellWidth * if (first) 0.5f else -0.5f, -pen.cellHeight / 2) - down.position
                    }
                    var place = down.position
                    var doing = Doing.NOTHING
                    var rest = 0f
                    // Where it was, on average, and how it looked a moment ago
                    var sum = down.position
                    var count = 1
                    // If it was so far away that it can't be a tap any more
                    var left = false
                    val past = ArrayDeque<Pair<Long, Span?>>()

                    fun note(time: Long, span: Span?) {
                        if (past.lastOrNull()?.second != span) past += maxOf(time, past.lastOrNull()?.first ?: 0L) to span
                        if (past.size > 50) past.removeFirst()
                    }

                    fun follow(time: Long) {
                        val old = pen.span
                        if (doing == Doing.AIMING) pen.aim(place, near) else pen.draw(anchor, pen.spot(place + shift))
                        if (pen.span != old) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finger = place + shift
                        note(time, pen.span)
                    }
                    // At the edges of the screen, it goes on. A finger is never really still, so that can't wait for a moment without news
                    var moved = 0L

                    fun edge(time: Long) {
                        if (time - moved < 50) return
                        moved = time
                        val y = place.y + shift.y
                        // Whoever only marks something in the first line doesn't want to go there
                        val way = place.y - down.position.y
                        val rows = when {
                            y < edge && (y < 0 || way < -pen.cellHeight) -> 1 + ((edge - y) / edge * 3).toInt()
                            y > size.height - edge && (y > size.height || way > pen.cellHeight) -> -1 - ((y - size.height + edge) / edge * 3).toInt()
                            else -> 0
                        }
                        if (rows == 0) return
                        pen.scroll(rows.coerceIn(-4, 4))
                        follow(time)
                    }
                    try {
                        while (true) {
                            // Something happens at the edges of the screen, or after a moment, even if the finger rests
                            val event = when (doing) {
                                Doing.NOTHING -> withTimeoutOrNull(maxOf(1L, down.uptimeMillis + HOLD - SystemClock.uptimeMillis())) { awaitPointerEvent() }
                                Doing.DRAWING -> withTimeoutOrNull(50) { awaitPointerEvent() }
                                else -> awaitPointerEvent()
                            }
                            // When the finger was there. A busy phone notices it later, and that doesn't mean the finger has waited
                            val time = event?.changes?.maxOf { it.uptimeMillis } ?: SystemClock.uptimeMillis()
                            if (event == null) {
                                if (doing == Doing.NOTHING) {
                                    // Whoever draws slowly has already moved a bit
                                    doing = if (held == null && (place - down.position).getDistance() < still) Doing.AIMING else Doing.DRAWING
                                    follow(time)
                                    continue
                                }
                                edge(time)
                                continue
                            }
                            event.changes.forEach { it.consume() }
                            val there = event.changes.filter { it.pressed }
                            // Another finger, and not the same one with a second place where it touches the glass
                            if (doing == Doing.NOTHING && there.any { it.id != down.id && (it.position - place).getDistance() > another }) doing = Doing.SCROLLING
                            if (doing == Doing.SCROLLING) {
                                if (there.isEmpty()) break
                                // Two fingers move the paper below the pen
                                rest += there.map { it.position.y - it.previousPosition.y }.average().toFloat()
                                val rows = (rest / pen.cellHeight).toInt()
                                rest -= rows * pen.cellHeight
                                if (rows != 0) pen.scroll(rows)
                                continue
                            }
                            val one = event.changes.firstOrNull { it.id == down.id }
                            if (one == null || !one.pressed) {
                                // If the phone is busy, it can seem that somebody has waited, and it was only a tap
                                if (doing != Doing.NOTHING && !left && one != null && one.uptimeMillis - down.uptimeMillis < HOLD && (one.position - down.position).getDistance() < slop) {
                                    pen.put(before)
                                    doing = Doing.NOTHING
                                }
                                if (doing == Doing.NOTHING) {
                                    if (held == null || far(held) > reach / 2) {
                                        pen.tap(sum / count.toFloat(), near)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                } else {
                                    // A finger rolls a bit when it leaves. If it was somewhere for a while before that, that's meant
                                    val i = past.indexOfLast { time - it.first >= ROLL }
                                    if (i in 0 until past.lastIndex && past[i + 1].first - past[i].first > REST) past[i].second?.let { pen.draw(it.from, it.to) }
                                }
                                break
                            }
                            place = one.position
                            sum += place
                            count++
                            // Where it was since the last news. If the phone was busy, that's a long way
                            val way = one.historical.map { it.uptimeMillis to it.position }
                            fun off(at: Offset) = (at - down.position).getDistance()
                            if (off(place) > slop || way.any { off(it.second) > slop }) left = true
                            val early = (way + (time to place)).lastOrNull { it.first - down.uptimeMillis < HOLD }
                            if (doing == Doing.AIMING && early != null && off(early.second) > still) {
                                // It only seemed to wait there
                                pen.put(before)
                                past.clear()
                                doing = Doing.DRAWING
                            }
                            if (doing == Doing.NOTHING && left) doing = Doing.DRAWING
                            if (doing == Doing.DRAWING) for ((then, at) in way) note(then, pen.between(anchor, pen.spot(at + shift)))
                            if (doing != Doing.NOTHING) follow(time)
                            if (doing == Doing.DRAWING) edge(time)
                        }
                    } finally {
                        gone = SystemClock.uptimeMillis()
                        touched = gone
                        finger = null
                    }
                }
            }
            .drawBehind {
                val (from, to) = handles() ?: return@drawBehind
                val radius = 8.dp.toPx()
                val line = 2.dp.toPx()
                for ((i, handle) in listOf(from, to).withIndex()) {
                    if (handle.y < 1 || handle.y > size.height + 1) continue
                    drawLine(color, handle - Offset(0f, pen.cellHeight), handle, line)
                    // Towards the outside, so what's selected stays free
                    drawCircle(color, radius, handle + Offset(if (i == 0) -radius * 0.7f else radius * 0.7f, radius * 0.7f))
                }
            },
    ) {
        Box(
            Modifier.offset { IntOffset(0, ((last?.y ?: ((pen.cursor - pen.top) * pen.cellHeight - part / 2)) - part).roundToInt()) }
                .fillMaxWidth().height(200.dp).systemGestureExclusion(),
        )
    }
}

/** What's in the place of the keys in the meantime */
@Composable
fun PenRow(pen: Pen, two: Boolean) {
    val context = LocalContext.current
    val marked by remember(pen) { derivedStateOf { pen.span != null } }
    val said = listOf(R.string.begin_back, R.string.begin_on, R.string.end_back, R.string.end_on).map { stringResource(it) }

    fun copy() {
        if (!marked) return
        context.copy(pen.text())
        // Since Android 13 it says that itself
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
        pen.end()
    }

    @Composable
    fun RowScope.Ends(weight: Float) {
        for ((i, name) in listOf("[←", "[→", "←]", "→]").withIndex()) {
            Knob(name, repeats = true, weight = weight, said = said[i]) { pen.nudge(i > 1, if (i % 2 == 0) -1 else 1) }
        }
    }

    // As long as nothing is selected, there's room for what to do
    @Composable
    fun RowScope.Hint(weight: Float) = Box(Modifier.weight(weight).height(43.dp).padding(horizontal = 8.dp), Alignment.CenterStart) {
        Text(stringResource(R.string.pen_hint), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 2)
    }

    @Composable
    fun RowScope.Copy(weight: Float) =
        Knob(stringResource(R.string.copy), if (marked) Modifiers.State.ONCE else Modifiers.State.OFF, icon = Icons.Filled.ContentCopy, weight = weight, enabled = marked, press = ::copy)

    val close = stringResource(R.string.cancel)
    if (!two) {
        Box(Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surfaceContainer), Alignment.Center) {
            Row(Modifier.padding(horizontal = 2.dp)) {
                Knob(close, icon = Icons.Filled.Close, press = pen::end)
                if (marked) {
                    Ends(1f)
                    Knob(stringResource(R.string.pen_line), weight = 1.4f, press = pen::line)
                } else {
                    Hint(5.4f)
                }
                Knob(stringResource(R.string.pen_all), weight = 1.4f, press = pen::all)
                Copy(1.4f)
            }
        }
        return
    }
    Board(
        {
            if (marked) Ends(2f) else Hint(8f)
            Knob("PgUp", repeats = true) { pen.page(true) }
        },
        {
            Knob(close, icon = Icons.Filled.Close, press = pen::end)
            Knob(stringResource(R.string.pen_line), weight = 1.75f, enabled = marked, press = pen::line)
            Knob(stringResource(R.string.pen_all), weight = 1.5f, press = pen::all)
            Knob(stringResource(R.string.send), icon = Icons.Filled.Share, enabled = marked) { context.sendText(pen.text()) }
            Copy(2.75f)
            Knob("PgDn", repeats = true) { pen.page(false) }
        },
    )
}

private fun Context.sendText(text: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { startActivity(Intent.createChooser(intent, null)) }
}
