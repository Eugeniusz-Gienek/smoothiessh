package io.github.eugeniusz_gienek.smoothiessh.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.eugeniusz_gienek.smoothiessh.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.VTermKey

/** Ctrl and Alt above the keyboard. One tap is for the next key only, the second one keeps it until the third */
class Modifiers : ModifierManager {
    enum class State { OFF, ONCE, KEPT }

    var ctrl by mutableStateOf(State.OFF)
    var alt by mutableStateOf(State.OFF)

    /** As the terminal wants it */
    val mask get() = (if (isAltActive()) 2 else 0) or (if (isCtrlActive()) 4 else 0)

    override fun isCtrlActive() = ctrl != State.OFF

    override fun isAltActive() = alt != State.OFF

    override fun isShiftActive() = false

    override fun clearTransients() {
        if (ctrl == State.ONCE) ctrl = State.OFF
        if (alt == State.ONCE) alt = State.OFF
    }

    companion object {
        fun next(state: State) = State.entries[(state.ordinal + 1) % State.entries.size]
    }
}

private val arrows = listOf("←" to VTermKey.LEFT, "↓" to VTermKey.DOWN, "↑" to VTermKey.UP, "→" to VTermKey.RIGHT)
private val far = listOf(
    "Home" to VTermKey.HOME, "End" to VTermKey.END, "PgUp" to VTermKey.PAGEUP, "PgDn" to VTermKey.PAGEDOWN, "Ins" to VTermKey.INS, "Del" to VTermKey.DEL,
) + (1..12).map { "F$it" to VTermKey.FUNCTION_0 + it }
private val codes = (arrows + far).toMap()

private val drawn = mapOf("←" to Icons.AutoMirrored.Filled.ArrowBack, "↓" to Icons.Filled.ArrowDownward, "↑" to Icons.Filled.ArrowUpward, "→" to Icons.AutoMirrored.Filled.ArrowForward)

/** Those that do the same again as long as somebody holds them */
private val again = setOf("←", "↓", "↑", "→", "PgUp", "PgDn", "Del")

/**
 * The keys phone keyboards don't have.
 *
 * @param two in two rows where nothing ever moves, or in one that scrolls
 * @param keyboard brings the keyboard, or takes it away
 */
@Composable
fun KeyRow(emulator: TerminalEmulator, modifiers: Modifiers, two: Boolean, paste: () -> Unit, keyboard: () -> Unit) {
    fun key(code: Int) {
        emulator.dispatchKey(modifiers.mask, code)
        modifiers.clearTransients()
    }

    fun letter(letter: Char) {
        emulator.dispatchCharacter(modifiers.mask, letter.code)
        modifiers.clearTransients()
    }

    fun press(name: String) = when (name) {
        "Esc" -> key(VTermKey.ESCAPE)
        "Tab" -> key(VTermKey.TAB)
        else -> codes[name]?.let(::key) ?: letter(name.single())
    }
    if (two) {
        // The arrows are a cross, with the ones for the ends of a line next to them
        var more by remember { mutableStateOf(false) }

        @Composable
        fun RowScope.Keys(vararg names: String) {
            for (name in names) Knob(name, repeats = name in again) { press(name) }
        }
        Board(
            {
                if (more) {
                    Keys("F1", "F2", "F3", "F4", "F5", "F6", "Ins", "Del")
                } else {
                    Keys("Esc", "/", "|", "-", "Home", "↑", "End", "PgUp")
                }
                Knob("Fn", if (more) Modifiers.State.KEPT else Modifiers.State.OFF) { more = !more }
            },
            {
                if (more) {
                    Keys("F7", "F8", "F9", "F10", "F11", "F12", "~", "\\")
                } else {
                    Keys("Tab")
                    Knob("Ctrl", modifiers.ctrl) { modifiers.ctrl = Modifiers.next(modifiers.ctrl) }
                    Knob("Alt", modifiers.alt) { modifiers.alt = Modifiers.next(modifiers.alt) }
                    Knob(stringResource(R.string.keyboard), icon = Icons.Filled.Keyboard, press = keyboard)
                    Keys("←", "↓", "→", "PgDn")
                }
                // Android shows what was copied on the left, for a few seconds. This one has to be somewhere else
                Knob(stringResource(R.string.paste), icon = Icons.Filled.ContentPaste, press = paste)
            },
        )
        return
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp)) {
            for (name in listOf("Esc", "Tab")) Cap(name) { press(name) }
            Cap("Ctrl", modifiers.ctrl) { modifiers.ctrl = Modifiers.next(modifiers.ctrl) }
            Cap("Alt", modifiers.alt) { modifiers.alt = Modifiers.next(modifiers.alt) }
            for (name in arrows.map { it.first } + "/-|~".map { it.toString() } + far.map { it.first }) Cap(name, repeats = name in again) { press(name) }
        }
        IconButton(paste) { Icon(Icons.Filled.ContentPaste, stringResource(R.string.paste)) }
    }
}

/** Two rows of keys where each one always has the same place. If the screen is wide enough, they're next to each other */
@Composable
fun Board(one: @Composable RowScope.() -> Unit, other: @Composable RowScope.() -> Unit) =
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).oneFinger().padding(2.dp)) {
        if (maxWidth >= 780.dp) {
            Row {
                one()
                other()
            }
        } else {
            Column {
                Row { one() }
                Row { other() }
            }
        }
    }

/**
 * A finger isn't a point. It can touch the glass in two places next to each other, or leave it for a few milliseconds. Only
 * the first place counts then, so nobody presses two keys at once, or the same one twice.
 */
fun Modifier.oneFinger() = pointerInput(Unit) {
    val near = 60.dp.toPx()
    // Where they are, and since when
    val down = mutableMapOf<PointerId, Pair<Long, Offset>>()
    val nothing = mutableSetOf<PointerId>()
    var last: Pair<Long, Offset>? = null
    awaitPointerEventScope {
        while (true) {
            for (one in awaitPointerEvent(PointerEventPass.Initial).changes) {
                if (one.changedToDownIgnoreConsumed()) {
                    val now = one.uptimeMillis to one.position
                    fun same(before: Pair<Long, Offset>, time: Int) = now.first - before.first < time && (now.second - before.second).getDistance() < near
                    if (down.values.any { same(it, 150) } || last?.let { same(it, 40) } == true) nothing += one.id else down[one.id] = now
                }
                if (one.id in nothing) one.consume()
                if (one.changedToUpIgnoreConsumed()) {
                    if (!nothing.remove(one.id)) last = one.uptimeMillis to one.position
                    down -= one.id
                }
            }
        }
    }
}

/**
 * One key that's part of a [Board]. There's nothing between it and the next one, so a finger can't be next to it.
 *
 * @param said for those who hear it, if they can't know it from the name
 */
@Composable
fun RowScope.Knob(
    name: String, state: Modifiers.State = Modifiers.State.OFF, repeats: Boolean = false, icon: ImageVector? = null, weight: Float = 1f,
    said: String? = name.takeIf { icon != null }, enabled: Boolean = true, press: () -> Unit,
) {
    val on = state != Modifiers.State.OFF
    // As letters, arrows are tiny
    val arrow = drawn[name]
    val picture = icon ?: arrow
    val ink = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.weight(weight).height(43.dp).touch(said ?: name.takeIf { arrow != null }, repeats, wait = false, enabled, press).alpha(if (enabled) 1f else 0.4f).padding(1.5.dp).clip(RoundedCornerShape(6.dp))
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
            .fillMaxWidth().fillMaxHeight(),
        Alignment.Center,
    ) {
        if (picture != null) {
            Icon(picture, null, Modifier.size(20.dp), ink)
        } else if (name.length > 1 && name.any { "$it" in drawn }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (one in name) {
                    val part = drawn["$one"]
                    if (part != null) Icon(part, null, Modifier.size(20.dp), ink) else Text("$one", color = ink, style = MaterialTheme.typography.titleMedium)
                }
            }
        } else {
            Text(
                name, Modifier.padding(horizontal = 1.dp).shrink(), color = ink, fontSize = if (name.length == 1) 17.sp else 14.sp, softWrap = false, maxLines = 1,
                style = MaterialTheme.typography.labelLarge, textDecoration = if (state == Modifiers.State.KEPT) TextDecoration.Underline else null,
            )
        }
    }
}

/** Smaller if there isn't enough room, but never cut off */
private fun Modifier.shrink() = layout { text, room ->
    val all = text.measure(Constraints())
    val part = if (all.width > room.maxWidth) room.maxWidth.toFloat() / all.width else 1f
    val width = minOf(all.width, room.maxWidth)
    layout(width, all.height) {
        all.placeWithLayer((width - all.width) / 2, 0) {
            scaleX = part
            scaleY = part
        }
    }
}

/** One key in a row that scrolls */
@Composable
fun Cap(name: String, state: Modifiers.State = Modifiers.State.OFF, repeats: Boolean = false, press: () -> Unit) {
    val on = state != Modifiers.State.OFF
    Box(
        Modifier.height(40.dp).defaultMinSize(minWidth = 38.dp).clip(RoundedCornerShape(8.dp))
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
            .touch(null, repeats, wait = true, enabled = true, press)
            .padding(horizontal = 8.dp),
        Alignment.Center,
    ) {
        Text(
            name, style = MaterialTheme.typography.labelLarge,
            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (state == Modifiers.State.KEPT) TextDecoration.Underline else null,
        )
    }
}

/** Until the finger is gone. It may move a bit in the meantime, also over the edge of the key. Returns null if it's far away */
private suspend fun AwaitPointerEventScope.stay(from: Offset): PointerInputChange? {
    while (true) {
        val one = awaitPointerEvent().changes.firstOrNull { !it.isConsumed } ?: return null
        one.consume()
        if ((one.position - from).getDistance() > 32.dp.toPx()) return null
        if (!one.pressed) return one
    }
}

/**
 * What happens when somebody touches a key.
 *
 * @param name what it's called, if that isn't written on it
 * @param wait if it could also be somebody who moves the whole row
 */
@Composable
private fun Modifier.touch(name: String?, repeats: Boolean, wait: Boolean, enabled: Boolean, press: () -> Unit): Modifier {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(press)
    val moment = if (wait) 60L else 0L
    return semantics(mergeDescendants = true) {
        role = Role.Button
        if (name != null) contentDescription = name
        if (enabled) onClick { now(); true } else disabled()
    }.pointerInput(repeats, enabled) {
        if (enabled) awaitEachGesture {
            val down = awaitFirstDown()
            // On a key that repeats, it does it at once. The others wait, as one could also have touched the wrong one
            if (repeats && !wait) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                now()
            }
            val repeating = if (repeats) {
                scope.launch {
                    if (wait) {
                        delay(moment)
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        now()
                    }
                    delay(400)
                    while (true) {
                        now()
                        delay(50)
                    }
                }
            } else {
                null
            }
            val begin = System.currentTimeMillis()
            val up = if (wait) waitForUpOrCancellation() else stay(down.position)
            repeating?.cancel()
            if (up != null && (!repeats || System.currentTimeMillis() - begin < moment)) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                now()
            }
        }
    }
}
