package io.github.eugeniusz_gienek.smoothiessh.ui

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.delay

/**
 * A long press, or the right button of a mouse, on something that has its own idea about touches. It gets everything
 * that isn't one of the two, and nothing any more once it is.
 *
 * @param on if nobody else needs all touches at the moment
 * @param busy if this touch is only meant to close something, then nobody gets it
 * @param twice two quick taps. Returns false if they're meant for somebody else
 */
fun Modifier.rightClick(on: () -> Boolean, busy: () -> Boolean, twice: (Offset) -> Boolean, click: (Offset) -> Unit) = composed {
    val isOn by rememberUpdatedState(on)
    val isBusy by rememberUpdatedState(busy)
    val again by rememberUpdatedState(twice)
    val now by rememberUpdatedState(click)
    Modifier.pointerInput(Unit) {
        var lastDown = 0L
        var lastPlace = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!isOn()) return@awaitEachGesture
            if (isBusy()) {
                down.consume()
                swallow()
                return@awaitEachGesture
            }
            if (currentEvent.buttons.isSecondaryPressed) {
                down.consume()
                now(down.position)
                swallow()
                return@awaitEachGesture
            }
            val second = down.uptimeMillis - lastDown < viewConfiguration.doubleTapTimeoutMillis &&
                (down.position - lastPlace).getDistance() < viewConfiguration.touchSlop * 2
            lastDown = down.uptimeMillis
            lastPlace = down.position
            if (second) {
                if (again(down.position)) {
                    down.consume()
                    swallow()
                }
                return@awaitEachGesture
            }
            val other = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val same = event.changes.singleOrNull()
                    if (same == null || !same.pressed || (same.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (other == null) {
                now(down.position)
                swallow()
            }
        }
    }
}

/** Takes the rest of a touch away from everybody else */
private suspend fun AwaitPointerEventScope.swallow() {
    do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

/** What's inside doesn't react to long presses any more, as they belong to somebody else */
@Composable
fun NoLongPress(content: @Composable () -> Unit) {
    val usual = LocalViewConfiguration.current
    val patient = remember(usual) {
        object : ViewConfiguration by usual {
            override val longPressTimeoutMillis = 24 * 60 * 60 * 1000L
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides patient, content)
}

/** Two quick taps, as if somebody had done it. In the terminal that selects the word there */
fun View.doubleTap(place: Offset) {
    val begin = SystemClock.uptimeMillis() - 100
    for ((down, up) in listOf(0 to 10, 60 to 70)) {
        for ((action, time) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to up)) {
            val event = MotionEvent.obtain(begin + down, begin + time, action, place.x, place.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            dispatchTouchEvent(event)
            event.recycle()
        }
    }
}

/**
 * True while something else is in front: a menu, a dialog, the notifications, another app. The keyboard goes away then
 * and comes back afterwards. If the terminal followed every time, everything on it would jump back and forth.
 */
@Composable
fun somethingInFront(): Boolean {
    val focused = LocalWindowInfo.current.isWindowFocused
    var before by remember { mutableStateOf(false) }
    var inFront by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused) {
            before = true
            if (inFront) {
                // Until the keyboard is where it was
                delay(700)
                inFront = false
            }
        } else if (before) {
            inFront = true
        }
    }
    // At once, and not only after the effect: on older phones the keyboard is gone by then
    return inFront || (before && !focused)
}
