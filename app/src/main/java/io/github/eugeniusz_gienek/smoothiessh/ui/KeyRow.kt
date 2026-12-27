package io.github.eugeniusz_gienek.smoothiessh.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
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

private val special = listOf(
    "←" to VTermKey.LEFT, "↓" to VTermKey.DOWN, "↑" to VTermKey.UP, "→" to VTermKey.RIGHT,
)
private val far = listOf(
    "Home" to VTermKey.HOME, "End" to VTermKey.END, "PgUp" to VTermKey.PAGEUP, "PgDn" to VTermKey.PAGEDOWN, "Ins" to VTermKey.INS, "Del" to VTermKey.DEL,
) + (1..12).map { "F$it" to VTermKey.FUNCTION_0 + it }

/** The keys phone keyboards don't have */
@Composable
fun KeyRow(emulator: TerminalEmulator, modifiers: Modifiers, paste: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer),
    verticalAlignment = Alignment.CenterVertically,
) {
    fun key(code: Int) {
        emulator.dispatchKey(modifiers.mask, code)
        modifiers.clearTransients()
    }

    fun letter(letter: Char) {
        emulator.dispatchCharacter(modifiers.mask, letter.code)
        modifiers.clearTransients()
    }
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp)) {
        Cap("Esc") { key(VTermKey.ESCAPE) }
        Cap("Tab") { key(VTermKey.TAB) }
        Cap("Ctrl", modifiers.ctrl) { modifiers.ctrl = Modifiers.next(modifiers.ctrl) }
        Cap("Alt", modifiers.alt) { modifiers.alt = Modifiers.next(modifiers.alt) }
        for ((name, code) in special) Cap(name, repeats = true) { key(code) }
        for (one in "/-|~") Cap(one.toString()) { letter(one) }
        for ((name, code) in far) Cap(name, repeats = name.startsWith("Pg") || name == "Del") { key(code) }
    }
    IconButton(paste) { Icon(Icons.Filled.ContentPaste, stringResource(R.string.paste)) }
}

/** One key */
@Composable
fun Cap(name: String, state: Modifiers.State = Modifiers.State.OFF, repeats: Boolean = false, press: () -> Unit) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(press)
    val on = state != Modifiers.State.OFF
    Box(
        Modifier.height(40.dp).defaultMinSize(minWidth = 38.dp).clip(RoundedCornerShape(8.dp))
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
            .semantics {
                role = Role.Button
                onClick { now(); true }
            }
            .pointerInput(repeats) {
                awaitEachGesture {
                    awaitFirstDown()
                    // On a key that repeats, it does it at once. The others wait, as one could also be moving the row
                    val repeating = if (repeats) {
                        scope.launch {
                            delay(60)
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            now()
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
                    val up = waitForUpOrCancellation()
                    repeating?.cancel()
                    if (up != null && (!repeats || System.currentTimeMillis() - begin < 60)) {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        now()
                    }
                }
            }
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
