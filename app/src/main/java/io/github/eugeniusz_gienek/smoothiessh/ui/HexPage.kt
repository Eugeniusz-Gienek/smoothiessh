package io.github.eugeniusz_gienek.smoothiessh.ui

import android.graphics.Paint
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.eugeniusz_gienek.smoothiessh.Font
import io.github.eugeniusz_gienek.smoothiessh.Hex
import io.github.eugeniusz_gienek.smoothiessh.Hue
import io.github.eugeniusz_gienek.smoothiessh.Paper
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where somebody is in a file that's shown byte by byte */
class Eye(val paper: Paper, val hex: Hex) {
    /** The byte with the cursor, and if its first half was written already */
    var cursor by mutableLongStateOf(0L)
        private set
    var half by mutableStateOf(false)
        private set

    /** Where the selection began, if there's one. It ends at the cursor */
    var mark by mutableStateOf<Long?>(null)

    /** What's selected was found. It isn't something somebody wants to have more of */
    private var found = false

    /** If new bytes come between the others and don't replace them */
    var inserting by mutableStateOf(false)
    val list = LazyListState()

    /** How many bytes are in one row, and how many rows are on the screen */
    var width = 8
    val rows get() = max(1, list.layoutInfo.visibleItemsInfo.size - 2)
    val top get() = list.firstVisibleItemIndex.toLong() * width

    /** From 0 to 1 */
    val part: Float
        get() {
            val all = list.layoutInfo.totalItemsCount - rows
            return if (all <= 0) 0f else (list.firstVisibleItemIndex.toFloat() / all).coerceIn(0f, 1f)
        }

    /** What's selected: the first one, and the first one behind it */
    val range: LongRange? get() = mark?.let { min(it, cursor)..min(max(it, cursor), hex.length - 1) }

    fun put(at: Long, selecting: Boolean = false) {
        cursor = at.coerceIn(0, max(0, if (paper.locked || selecting) hex.length - 1 else hex.length))
        half = false
    }

    fun tap(at: Long) {
        if (found) mark = null
        found = false
        put(at, mark != null)
    }

    /** From here on, more can be selected */
    fun begin(at: Long) {
        found = false
        put(at, true)
        mark = cursor
    }

    suspend fun show(at: Long, count: Int) {
        mark = at
        put(at + count - 1, true)
        found = true
        scrollTo(at)
    }

    /** Not to the very top, there's something before it */
    suspend fun scrollTo(at: Long) {
        val row = (at / width).toInt()
        if (row !in list.firstVisibleItemIndex + 1 until list.firstVisibleItemIndex + rows) list.scrollToItem(max(0, row - rows / 3))
    }

    fun go(by: Long) {
        // Never to somewhere else than right above or below
        if (cursor + by in 0..hex.length) put(cursor + by, mark != null)
    }

    /** A digit was typed */
    fun type(digit: Int) {
        if (half) {
            val before = hex.look(cursor, 1).firstOrNull() ?: return
            if (before == Hex.UNKNOWN) return
            if (paper.bytes { it.put(cursor, before and 0xf0 or digit) } == true) put(cursor + 1)
            return
        }
        val now = hex.look(cursor, 1).firstOrNull()
        val fine = when {
            now == Hex.UNKNOWN -> false
            inserting || now == null -> paper.bytes { it.insert(cursor, byteArrayOf((digit shl 4).toByte())) } != null
            else -> paper.bytes { it.put(cursor, digit shl 4 or (now and 0x0f)) } == true
        }
        if (fine) half = true
    }

    /** Takes away what's selected, or the byte with the cursor */
    fun delete() {
        val range = range ?: cursor..cursor
        if (range.first >= hex.length || range.last - range.first >= MOST) return
        mark = null
        paper.bytesLater {
            it.remove(range.first, range.last + 1)
            put(range.first)
        }
    }

    companion object {
        /** Nobody needs more than that in the clipboard, and Android doesn't take it */
        const val MOST = 100_000
    }
}

/** How it's drawn: which columns there are, and which colours */
private class Plan(val size: Int, val digits: Int, val letter: Float, val line: Float, val base: Float, val paint: Paint) {
    /** Two digits for each byte, and a bit more room in the middle */
    fun digits(i: Int) = (digits + 1 + i * 3 + i / 8 + 0.5f) * letter
    fun letters(i: Int) = digits(size) + (i + 0.5f) * letter

    /** Which byte of the row is there */
    fun at(x: Float): Int {
        if (x >= letters(0) - letter / 2) return ((x - letters(0)) / letter).toInt().coerceIn(0, size - 1)
        return (0 until size).minBy { kotlin.math.abs(digits(it) + letter - x) }
    }

    companion object {
        /** How many letters a row needs */
        fun needs(size: Int, digits: Int) = digits + 1 + size * 3 + size / 8 + 1.5f + size
    }
}

/** The bytes, and next to them what could be read there */
@Composable
fun HexPad(eye: Eye, settings: Settings, table: CharArray?, modifier: Modifier) {
    val (paper, hex) = eye.paper to eye.hex
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val ink = ink(settings)
    val chosen = Color(ink.accent).copy(alpha = 0.3f)
    val font = settings.editorFont
    val length = hex.length.also { paper.version }
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().background(Color(ink.background)).testTag("hex")) {
        val digits = max(4, java.lang.Long.toHexString(max(0, length - 1)).length)
        val plan = remember(settings.editorSize, font, digits, maxWidth, density) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                // The columns are only below each other if all letters have the same width
                typeface = (if (font == Font.SANS || font == Font.SERIF) Font.PHONE else font).typeface(context)
                textSize = with(density) { settings.editorSize.sp.toPx() }
            }
            val letter = paint.measureText("0")
            val room = with(density) { (maxWidth - 12.dp).toPx() } / letter
            val size = listOf(32, 16, 8).firstOrNull { Plan.needs(it, digits) <= room } ?: 4
            val metrics = paint.fontMetrics
            val height = ceil((metrics.descent - metrics.ascent) * 1.25f)
            Plan(size, digits, letter, height, (height - metrics.descent - metrics.ascent) / 2, paint)
        }
        val size = plan.size
        val count = ((length + (if (paper.locked) 0 else 1) + size - 1) / size).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        // Another size of the letters, or another side of the phone up: it's still the same place
        LaunchedEffect(size) {
            if (eye.width != size) {
                val top = eye.top
                eye.width = size
                eye.list.scrollToItem((top / size).toInt())
            }
        }
        LaunchedEffect(paper.wanted, size) {
            val at = paper.wanted ?: return@LaunchedEffect
            eye.mark = null
            eye.put(at)
            eye.width = size
            eye.scrollTo(at)
            paper.wanted = null
        }
        // The cursor stays where it can be seen
        LaunchedEffect(eye.cursor, size) {
            val row = (eye.cursor / size).toInt()
            val first = eye.list.firstVisibleItemIndex
            if (row < first && row >= first - 3) eye.list.scrollToItem(row) else if (row > first + eye.rows && row <= first + eye.rows + 3) eye.list.scrollToItem(max(0, row - eye.rows))
        }
        // Only what's on the screen, and a bit more. If somebody has scrolled on in the meantime, only that counts
        LaunchedEffect(hex, size, paper.version) {
            snapshotFlow { eye.list.firstVisibleItemIndex to eye.list.layoutInfo.visibleItemsInfo.size }.collect { (first, rows) ->
                paper.spot = first.toLong() * size
                val from = max(0, first - rows / 2).toLong() * size
                while (!paper.need(from, (max(rows, 20) * 2 + 2) * size) && !paper.replaced) delay(2_000)
            }
        }
        fun at(place: Offset): Long? {
            val row = eye.list.layoutInfo.visibleItemsInfo.firstOrNull { place.y < it.offset + it.size } ?: return null
            return row.index.toLong() * size + plan.at(place.x - with(density) { 6.dp.toPx() })
        }
        LazyColumn(
            Modifier.fillMaxSize().testTag("bytes")
                .pointerInput(plan) {
                    awaitEachGesture {
                        val moving = eye.list.isScrollInProgress
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        // True for a tap, false if somebody scrolls, and null for a long press
                        val tapped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val one = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()
                                if (one == null || (one.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
                                if (!one.pressed) return@withTimeoutOrNull true
                            }
                            @Suppress("UNREACHABLE_CODE")
                            false
                        }
                        // One that only stops the list isn't meant for anything else
                        if (tapped == true && !moving) at(down.position)?.let(eye::tap)
                        if (tapped != null) return@awaitEachGesture
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        at(down.position)?.let(eye::begin)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                            event.changes.firstOrNull { it.id == down.id }?.let { one -> at(one.position)?.let { eye.put(it, true) } }
                        } while (event.changes.any { it.pressed })
                    }
                },
            eye.list,
        ) {
            items(count) { row ->
                val begin = row.toLong() * size
                paper.version
                // A letter can begin in the row before, and end in the next one
                val before = min(begin, 3).toInt()
                val data = hex.look(begin - before, before + size + 3)
                val here = max(0, min(size, data.size - before))
                val letters = Hex.letters(data, before, before + here, table)
                val offset = java.lang.Long.toHexString(begin).padStart(digits, '0')
                val cursor = (eye.cursor - begin).takeIf { it in 0 until size }?.toInt()
                val range = eye.range
                Box(
                    Modifier.fillMaxWidth().height(with(density) { plan.line.toDp() }).semantics {
                        text = AnnotatedString("$offset  ${(0 until here).joinToString(" ") { if (data[before + it] == Hex.UNKNOWN) ".." else "%02x".format(data[before + it] and 0xff) }}  $letters")
                    }.padding(horizontal = 6.dp).drawBehind {
                        fun box(i: Int, color: Color) {
                            // Over the room between two of them, too, if both are selected
                            val wide = if (range != null && begin + i + 1 in range && i < size - 1) plan.digits(i + 1) - plan.digits(i) else 2 * plan.letter
                            drawRect(color, Offset(plan.digits(i), 0f), Size(wide, this.size.height))
                            drawRect(color, Offset(plan.letters(i), 0f), Size(plan.letter, this.size.height))
                        }
                        if (range != null) for (i in 0 until here) if (begin + i in range) box(i, chosen)
                        if (cursor != null && range == null) {
                            box(cursor, chosen)
                            if (!paper.locked) {
                                val x = plan.digits(cursor) + if (eye.half) plan.letter else 0f
                                drawRect(Color(ink.accent), Offset(x, this.size.height - 2.dp.toPx()), Size(plan.letter, 2.dp.toPx()))
                            }
                        }
                        row(plan, ink, offset, data, before, here, letters)
                    },
                )
            }
        }
        if (eye.list.canScrollForward || eye.list.canScrollBackward) Elevator({ eye.part }, Modifier.align(Alignment.TopEnd)) { part ->
            paper.wanted = if (part >= 1) max(0, hex.length - 1) else (hex.length * part.toDouble()).toLong()
        }
    }
}

private val DIGITS = "0123456789abcdef".toCharArray()

private fun DrawScope.row(plan: Plan, ink: Ink, offset: String, data: IntArray, before: Int, here: Int, letters: String) = drawIntoCanvas { canvas ->
    val paint = plan.paint
    val to = canvas.nativeCanvas
    paint.color = ink.pale
    to.drawText(offset, 0f, plan.base, paint)
    val two = CharArray(2)
    for (i in 0 until here) {
        val one = data[before + i]
        val value = one and 0xff
        paint.color = when {
            one == Hex.UNKNOWN -> ink.pale
            one and Hex.NEW != 0 -> ink.accent
            // There are lots of them, and they mean nothing
            value == 0 -> ink.pale
            letters[i] != Hex.NONE -> ink.text
            else -> ink.hues[Hue.NUMBER.ordinal]
        }
        two[0] = if (one == Hex.UNKNOWN) Hex.NONE else DIGITS[value shr 4]
        two[1] = if (one == Hex.UNKNOWN) Hex.NONE else DIGITS[value and 15]
        to.drawText(two, 0, 1, plan.digits(i), plan.base, paint)
        to.drawText(two, 1, 1, plan.digits(i) + plan.letter, plan.base, paint)
        if (letters[i] == Hex.NONE) paint.color = ink.pale
        if (one != Hex.UNKNOWN) to.drawText(letters, i, i + 1, plan.letters(i), plan.base, paint)
    }
}

private val TIME = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)

/** What the byte with the cursor could mean */
@Composable
fun HexStatus(eye: Eye) = Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 6.dp)) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val hex = eye.hex
    eye.paper.version
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("0x%X".format(eye.cursor) + " · " + "%,d".format(eye.cursor), Modifier.weight(1f), color, style = style, maxLines = 1)
        val percent by remember(eye) { derivedStateOf { (eye.part * 100).toInt() } }
        Text("$percent % · ${Formatter.formatShortFileSize(LocalContext.current, hex.length)}", color = color, style = style, maxLines = 1)
        if (eye.paper.locked) Text(stringResource(R.string.read_only), color = color, style = style, maxLines = 1)
    }
    val data = hex.look(eye.cursor, 4)
    val said = if (data.isEmpty() || data.any { it == Hex.UNKNOWN }) {
        ""
    } else {
        // The way nearly all computers write a number: the smallest part of it first
        fun number(size: Int) = (size - 1 downTo 0).fold(0L) { all, i -> all shl 8 or (data[i] and 0xff).toLong() }
        val bits = Integer.toBinaryString(data[0] and 0xff).padStart(8, '0')
        listOfNotNull(
            "%d".format(number(1)), "${bits.take(4)} ${bits.drop(4)}",
            if (data.size >= 2) "16: %d".format(number(2)) else null,
            if (data.size >= 4) "32: %d".format(number(4)) else null,
            // Seconds since 1970, if that's a time somebody could have written down
            if (data.size >= 4 && number(4) in 946_684_800L..2_208_988_800L) TIME.format(Date(number(4) * 1000)) else null,
        ).joinToString(" · ")
    }
    Text(said, color = color, style = style, maxLines = 1)
}

/** While something is selected */
@Composable
fun HexRange(eye: Eye, copied: (Boolean) -> Unit) = Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
    val range = eye.range ?: return@Column
    val count = range.last - range.first + 1
    val much = count > Eye.MOST
    Text(
        "%,d B · 0x%X – 0x%X".format(count, range.first, range.last),
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1,
    )
    Row(Modifier.padding(2.dp)) {
        Knob(stringResource(R.string.cancel), icon = Icons.Filled.Close) { eye.mark = null }
        Knob(stringResource(R.string.copy_hex), weight = 3f, enabled = !much) { copied(true) }
        Knob(stringResource(R.string.copy_text), weight = 3f, enabled = !much) { copied(false) }
        if (!eye.paper.locked) Knob(stringResource(R.string.delete), icon = Icons.AutoMirrored.Filled.Backspace, enabled = !much, press = eye::delete)
    }
}

/** For writing bytes: no other keyboard is as big as that */
@Composable
fun HexKeys(eye: Eye) = Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).oneFinger().padding(2.dp)) {
    @Composable
    fun RowScope.Digits(from: Int) {
        for (digit in from until from + 8) Knob(digit.toString(16).uppercase()) { eye.type(digit) }
    }
    Row { Digits(0) }
    Row { Digits(8) }
    Row {
        Knob("←", repeats = true) { eye.go(-1) }
        Knob("↓", repeats = true) { eye.go(eye.width.toLong()) }
        Knob("↑", repeats = true) { eye.go(-eye.width.toLong()) }
        Knob("→", repeats = true) { eye.go(1) }
        Knob("Ins", if (eye.inserting) Modifiers.State.KEPT else Modifiers.State.OFF, weight = 2f) { eye.inserting = !eye.inserting }
        Knob("Del", weight = 2f, press = eye::delete)
    }
}

/** Looks for a text or for bytes, no matter how big the file is */
@Composable
fun HexFind(eye: Eye, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var what by remember { mutableStateOf("") }
    var bytes by remember { mutableStateOf(false) }
    var exactly by remember { mutableStateOf(false) }
    var none by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val data = if (bytes) Hex.bytes(what) else what.takeIf { it.isNotEmpty() }?.let(eye.paper::encode)

    fun look(ahead: Boolean) {
        data ?: return
        job?.cancel()
        job = scope.launch {
            // Not the same one again
            val from = eye.range?.first ?: eye.cursor
            val at = eye.paper.findBytes(data, exactly || bytes, if (ahead && eye.mark != null) from + 1 else from, ahead)
            none = at == -1L
            if (at != null && at >= 0) eye.show(at, data.size)
            job = null
        }
    }
    LaunchedEffect(what, bytes, exactly) { none = false }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 12.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(what, { what = it }, stringResource(R.string.find), Modifier.weight(1f).focusRequester(focus), ImeAction.Search, { look(true) }) {
                if (job != null) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else if (none) {
                    Text("0", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton({ look(false) }, enabled = data != null) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.find_before)) }
            IconButton({ look(true) }, enabled = data != null) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.find_next)) }
            IconButton(close) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            FilterChip(!bytes, { bytes = false }, { Text(stringResource(R.string.find_text)) })
            FilterChip(bytes, { bytes = true }, { Text("Hex: 7F 45 4C") })
            if (!bytes) FilterChip(exactly, { exactly = !exactly }, { Text(stringResource(R.string.exactly)) })
        }
    }
    BeginHere(focus)
}

/** As a number, or as people write addresses in memory */
@Composable
fun GoToByte(last: Long, no: () -> Unit, go: (Long) -> Unit) {
    var value by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val text = value.trim()
    val number = (if (text.startsWith("0x", true)) text.drop(2).toLongOrNull(16) else text.toLongOrNull() ?: text.toLongOrNull(16))?.takeIf { it >= 0 }?.coerceAtMost(last)
    val finish = {
        if (number != null) {
            no()
            go(number)
        }
    }
    AlertDialog(
        onDismissRequest = no,
        title = { Text(stringResource(R.string.go_to_byte)) },
        text = {
            OutlinedTextField(
                value, { value = it.take(20) }, Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(stringResource(R.string.byte_number, "0x%X".format(last))) }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go), keyboardActions = KeyboardActions { finish() },
            )
            BeginHere(focus)
        },
        confirmButton = { TextButton(finish, enabled = number != null) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
    )
}
