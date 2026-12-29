package io.github.eugeniusz_gienek.smoothiessh.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.Selection
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.TabStopSpan
import android.text.style.UpdateAppearance
import android.util.TypedValue
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.OverScroller
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.eugeniusz_gienek.smoothiessh.Paper
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Rows
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The colours of the editor. [hues] has one for each [io.github.eugeniusz_gienek.smoothiessh.Hue] */
data class Ink(val text: Int, val background: Int, val pale: Int, val accent: Int, val hues: List<Int>)

/**
 * The text of the editor. It's Android's own text field: so every keyboard works with it, and selecting, copying and so on
 * is as everywhere else. What that one doesn't have are line numbers, colours, and moving through a long text with one
 * swipe.
 */
// LineBreaker is newer than Android 8, but that's only a number
@SuppressLint("ViewConstructor", "AppCompatCustomView", "InlinedApi")
class Pad(context: Context, private val paper: Paper) : EditText(context, null, 0, R.style.Pad), Paper.Screen {
    /** The cursor is somewhere else */
    var moved: (row: Int, column: Int) -> Unit = { _, _ -> }

    /** Somebody makes the text bigger with two fingers */
    var zoomed: (Float) -> Unit = {}

    /** A letter that this file can't have */
    var refused: (String) -> Unit = {}

    /** Ctrl and a letter on a real keyboard. Returns if that means something */
    var shortcut: (Int) -> Boolean = { false }

    // Android's part of it calls some of what's below before there's anything of ours
    private var ready = false
    private val rows = Rows()
    private val density = context.resources.displayMetrics.density
    private var ink: Ink? = null
    private var face: Typeface? = null
    private var numbers = true
    private var size = 0f
    private var locked = false
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val bandPaint = Paint()
    private var gutter = 0

    init {
        isSaveEnabled = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        if (Build.VERSION.SDK_INT >= 30) importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO
        // Nothing should "correct" a config
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        // What a long text doesn't need, and what takes time
        breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        textDirection = TEXT_DIRECTION_LTR
        // Every line has the same height, whatever letters are in it
        if (Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = false
        setLineSpacing(0f, 1.15f)
        filters = arrayOf(InputFilter { source, from, to, there, start, end -> typed(source, from, to, there, start, end) })
        setEditableFactory(object : Editable.Factory() {
            // Not a copy of it: the text belongs to the paper, and stays there when this field is gone
            override fun newEditable(source: CharSequence): Editable = source as? Editable ?: super.newEditable(source)
        })
    }

    /** After everything is set up, so the text is only measured once */
    private fun begin() {
        if (ready) return
        rows.reset(paper.text)
        if (rows.longest(paper.text.length) > ENDLESS) {
            endless = true
            setHorizontallyScrolling(true)
        }
        tabs()
        margins()
        // It would begin at the top again
        val (from, to) = Selection.getSelectionStart(paper.text) to Selection.getSelectionEnd(paper.text)
        setText(paper.text, BufferType.EDITABLE)
        if (from >= 0 && to >= 0) Selection.setSelection(paper.text, from, to)
        ready = true
        // As long as nobody touches it, it's only to be read
        still = true
        restore = paper.top
        paper.screen = this
        // It would only know about the part that's here
        isVerticalScrollBarEnabled = paper.glass == null
        tell()
    }

    fun look(ink: Ink, face: Typeface, size: Float, wrap: Boolean, numbers: Boolean, locked: Boolean) {
        wanted = wrap
        dress(ink, face, size, wrap && !endless, numbers, locked)
    }

    /** If somebody wants to have long lines wrapped, and if there's one that's too long for that */
    private var wanted = true
    private var endless = false

    private fun dress(ink: Ink, face: Typeface, size: Float, wrap: Boolean, numbers: Boolean, locked: Boolean) {
        if (ink != this.ink) {
            this.ink = ink
            setTextColor(ink.text)
            setBackgroundColor(ink.background)
            highlightColor = ink.accent and 0xffffff or 0x55000000
            if (Build.VERSION.SDK_INT >= 29) {
                fun Drawable?.painted() = this?.mutate()?.apply { setTint(ink.accent) }
                textCursorDrawable.painted()?.let(::setTextCursorDrawable)
                textSelectHandle.painted()?.let(::setTextSelectHandle)
                textSelectHandleLeft.painted()?.let(::setTextSelectHandleLeft)
                textSelectHandleRight.painted()?.let(::setTextSelectHandleRight)
            }
            numberPaint.color = ink.pale
            bandPaint.color = ink.accent and 0xffffff or 0x18000000
            painted = null
            repaint()
        }
        val other = face != this.face || size != this.size || numbers != this.numbers
        if (other || wrap == nowrap) {
            val top = if (ready) top() else 0
            if (other) {
                this.face = face
                this.size = size
                this.numbers = numbers
                typeface = face
                numberPaint.typeface = face
                if (ready) tabs()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
                numberPaint.textSize = textSize * 0.8f
                margins()
            }
            setHorizontallyScrolling(!wrap)
            if (wrap) scrollTo(0, scrollY)
            widest = 0
            if (ready) {
                still = true
                restore = top
            }
        }
        if (locked != this.locked) {
            this.locked = locked
            showSoftInputOnFocus = !locked
            isCursorVisible = !locked
        }
        begin()
    }

    private var nowrap = false

    override fun setHorizontallyScrolling(whether: Boolean) {
        super.setHorizontallyScrolling(whether)
        nowrap = whether
    }

    // What's typed

    /** Returns what should be there instead, or null if it's fine */
    private fun typed(source: CharSequence, from: Int, to: Int, there: Spanned, start: Int, end: Int): CharSequence? {
        // Android also asks about what's there from the beginning
        if (!ready) return null
        if (paper.locked || paper.part != null || paper.busy || paper.unsure) return there.subSequence(start, end)
        paper.glass?.code?.missing(source.subSequence(from, to))?.let {
            refused(it)
            return there.subSequence(start, end)
        }
        // The next line begins below this one
        if (to - from == 1 && source[from] == '\n') {
            var line = start
            while (line > 0 && there[line - 1] != '\n') line--
            var text = line
            while (text < start && (there[text] == ' ' || there[text] == '\t')) text++
            return if (text > line) "\n" + there.substring(line, text) else null
        }
        for (i in from until to) if (source[i] == '\r') return source.substring(from, to).replace("\r\n", "\n").replace('\r', '\n')
        return null
    }

    private fun CharSequence.substring(from: Int, to: Int) = subSequence(from, to).toString()

    /** As if it had been typed, in place of what's selected */
    fun write(what: String) {
        val text = text ?: return
        BaseInputConnection.removeComposingSpans(text)
        val (from, to) = selection()
        text.replace(from, to, what)
    }

    /** Moves the lines that are selected to the right, or begins a bit further to the right */
    fun tab() {
        val (from, to) = selection()
        if (rows.rowAt(from) == rows.rowAt(to)) write(paper.indent) else shift { paper.indent + it }
    }

    /** And back to the left */
    fun untab() = shift { line ->
        val spaces = if (paper.indent == "\t") 4 else paper.indent.length
        if (line.startsWith('\t')) line.drop(1) else line.drop(line.takeWhile { it == ' ' }.length.coerceAtMost(spaces))
    }

    private fun shift(how: (String) -> String) {
        val text = text ?: return
        val (from, to) = selection()
        val first = rows.start(rows.rowAt(from))
        // If the selection ends at the very beginning of a line, that one doesn't belong to it
        val last = rows.rowAt(if (to > from && text[to - 1] == '\n') to - 1 else to).let { if (it + 1 < rows.size) rows.start(it + 1) - 1 else text.length }
        val before = text.substring(first, last)
        val lines = before.split('\n')
        val after = lines.joinToString("\n") { if (it.isEmpty() && lines.size > 1) it else how(it) }
        if (after == before) return
        BaseInputConnection.removeComposingSpans(text)
        text.replace(first, last, after)
        if (from == to) setSelection((from + after.length - before.length).coerceIn(first, first + after.length)) else setSelection(first, first + after.length)
    }

    fun press(key: Int, meta: Int = 0) {
        requestFocus()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) dispatchKeyEvent(KeyEvent(0, 0, action, key, 0, meta))
    }

    fun selection(): Pair<Int, Int> = maxOf(0, minOf(selectionStart, selectionEnd)) to maxOf(0, maxOf(selectionStart, selectionEnd))

    /** Selects it, and shows it if it's somewhere else */
    override fun show(from: Int, to: Int) {
        val text = text ?: return
        setSelection(from.coerceIn(0, text.length), to.coerceIn(0, text.length))
        // It would only be at the very edge otherwise
        val layout = layout ?: return
        val line = layout.getLineForOffset(from.coerceIn(0, text.length))
        val (top, bottom) = layout.getLineTop(line) to layout.getLineBottom(line)
        val room = height
        val y = if (top < scrollY || bottom > scrollY + room) (top - room / 3).coerceIn(0, lowest()) else scrollY
        var x = scrollX
        if (nowrap) {
            val here = layout.getPrimaryHorizontal(to.coerceIn(0, text.length)).toInt()
            val wide = width - paddingLeft - paddingRight
            if (here < x || here > x + wide) x = maxOf(0, here - wide / 2)
        }
        scroller.forceFinished(true)
        scrollTo(x, y)
        still = true
    }

    fun rowOf(place: Int) = rows.rowAt(place)

    override val rowCount get() = rows.size

    fun showRow(row: Int) = rows.start(row.coerceIn(0, rows.size - 1)).let { show(it, it) }

    private val afresh = Runnable { context.getSystemService(InputMethodManager::class.java).restartInput(this) }

    override fun onTextChanged(text: CharSequence, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        if (!ready) return
        val digits = digits()
        rows.change(text, start, lengthBefore, lengthAfter)
        still = false
        // The keyboard doesn't know that, and could go on with a word that's gone
        if (paper.ours) {
            removeCallbacks(afresh)
            post(afresh)
        }
        if (digits != digits()) margins()
        if (!endless && lengthAfter > 1) {
            val row = rows.rowAt(start)
            if ((if (row + 1 < rows.size) rows.start(row + 1) else text.length) - rows.start(row) > ENDLESS) {
                endless = true
                post { setHorizontallyScrolling(true) }
            }
        }
        if (!tabbed && (start until start + lengthAfter).any { text[it] == '\t' }) {
            // Not in the middle of a change
            post {
                tabs()
                setLineSpacing(if (lineSpacingExtra == 0f) 0.01f else 0f, 1.15f)
            }
        }
    }

    override fun onSelectionChanged(from: Int, to: Int) {
        super.onSelectionChanged(from, to)
        if (!ready) return
        still = false
        tell()
        // The band behind the line
        invalidate()
    }

    private fun tell() {
        val at = maxOf(0, selectionEnd)
        val row = rows.rowAt(at)
        moved(row + 1, at - rows.start(row) + 1)
    }

    override fun onTextContextMenuItem(id: Int): Boolean = when (id) {
        // Android's own way back doesn't know everything that happens here
        android.R.id.undo -> paper.undo()
        android.R.id.redo -> paper.redo()
        android.R.id.paste -> super.onTextContextMenuItem(android.R.id.pasteAsPlainText)
        else -> super.onTextContextMenuItem(id)
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isCtrlPressed && !event.isAltPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_Z -> return (if (event.isShiftPressed) paper.redo() else paper.undo()) || true
                KeyEvent.KEYCODE_Y -> return paper.redo() || true
            }
            if (shortcut(keyCode)) return true
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_TAB && !event.isCtrlPressed && !event.isAltPressed && !locked) {
            if (event.isShiftPressed) untab() else tab()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // Tabs

    /** Android would make them only a few points wide. This is for those that begin a line, mostly */
    private class Stop(at: Int) : TabStopSpan.Standard(at)

    private var tabbed = false

    private fun tabs() {
        val text = paper.text
        text.getSpans(0, text.length, Stop::class.java).forEach(text::removeSpan)
        // They cost time in a long text, and many have none
        tabbed = text.contains('\t')
        if (!tabbed) return
        val wide = TextPaint(paint).apply {
            typeface = face
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)
        }.measureText("    ")
        for (i in 1..16) text.setSpan(Stop((i * wide).roundToInt()), 0, text.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    }

    // Line numbers

    private var most = 2

    /** In a big file, nobody knows how many there will be. More of them would move everything while somebody is reading */
    private fun digits(): Int {
        val glass = paper.glass ?: return maxOf(2, rows.size.toString().length)
        val lines = maxOf((glass.before ?: 0) + rows.size, glass.pieces.length / maxOf(1, paper.text.length) * rows.size)
        most = maxOf(most, lines.toString().length)
        return most
    }

    private fun margins() {
        gutter = if (numbers) (numberPaint.measureText("0".repeat(digits())) + 14 * density).roundToInt() else 0
        val side = (8 * density).roundToInt()
        setPadding(gutter + side, 0, side, 0)
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (layout == null || !ready) {
            super.onDraw(canvas)
            return
        }
        val text = layout.text
        val focus = rows.rowAt(maxOf(0, selectionEnd))
        if (!locked && isFocused && selectionStart == selectionEnd) {
            val from = layout.getLineForOffset(rows.start(focus))
            val to = layout.getLineForOffset(if (focus + 1 < rows.size) rows.start(focus + 1) - 1 else text.length)
            canvas.drawRect(scrollX.toFloat(), layout.getLineTop(from).toFloat(), (scrollX + width).toFloat(), layout.getLineBottom(to).toFloat(), bandPaint)
        }
        super.onDraw(canvas)
        val before = above
        if (!numbers || before == null) return
        val right = scrollX + gutter - 6 * density
        val first = layout.getLineForVertical(scrollY)
        val last = layout.getLineForVertical(scrollY + height)
        for (line in first..last) {
            val start = layout.getLineStart(line)
            // Only where a line begins, not where a long one goes on
            if (start > 0 && text[start - 1] != '\n') continue
            val row = rows.rowAt(start)
            numberPaint.alpha = if (row == focus && isFocused) 255 else 170
            canvas.drawText((before + row + 1).toString(), right, layout.getLineBaseline(line).toFloat(), numberPaint)
        }
    }

    // Colours, only for what's on the screen and around it

    private class Tint(val color: Int, val back: Boolean) : CharacterStyle(), UpdateAppearance {
        override fun updateDrawState(paint: TextPaint) {
            if (back) paint.bgColor = color else paint.color = color
        }
    }

    private var parts = IntArray(0)
    private var spots = IntArray(0)
    private var spotLength = 0
    private var spotNow = -1

    /** For which version of the text these are right */
    private var partsOf = -1
    private var spotsOf = -1

    /** What's done already, from the top to the bottom */
    private var painted: IntRange? = null

    /** What [io.github.eugeniusz_gienek.smoothiessh.Syntax] has found */
    fun parts(all: IntArray, version: Int) {
        parts = all
        partsOf = version
        painted = null
        repaint()
    }

    /** What somebody is looking for, and which one of them it is right now */
    fun spots(all: IntArray, length: Int, now: Int, version: Int) {
        spotNow = now
        spots = all
        spotLength = length
        spotsOf = version
        painted = null
        repaint()
    }

    private val paintNow = Runnable { paintAround() }

    private fun repaint() {
        removeCallbacks(paintNow)
        post(paintNow)
    }

    private fun paintAround() {
        val layout = layout ?: return
        val ink = ink ?: return
        val text = text ?: return
        val version = paper.version
        // Something has changed since then. New ones are on their way
        if ((partsOf != version && parts.isNotEmpty()) || (spotsOf != version && spots.isNotEmpty())) return
        val range = scrollY - height..scrollY + 2 * height
        painted = range
        val from = layout.getLineStart(layout.getLineForVertical(range.first))
        val to = layout.getLineEnd(layout.getLineForVertical(range.last))
        val before = HashMap<Triple<Int, Int, Int>, Tint>()
        for (one in text.getSpans(0, text.length, Tint::class.java)) {
            before.put(Triple(text.getSpanStart(one), text.getSpanEnd(one), one.color), one)?.let(text::removeSpan)
        }

        fun tint(start: Int, end: Int, color: Int, back: Boolean) {
            if (before.remove(Triple(start, end, color)) == null) text.setSpan(Tint(color, back), start, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        }
        // The first one that isn't completely before it
        var low = 0
        var high = parts.size / 3
        while (low < high) {
            val middle = (low + high) / 2
            if (parts[middle * 3 + 1] <= from) low = middle + 1 else high = middle
        }
        var i = low * 3
        var count = 0
        while (i < parts.size && parts[i] < to && count++ < MOST) {
            tint(parts[i], parts[i + 1], ink.hues[parts[i + 2]], false)
            i += 3
        }
        var spot = spots.binarySearch(maxOf(0, from - spotLength)).let { if (it >= 0) it else -it - 1 }
        count = 0
        while (spot < spots.size && spots[spot] < to && count++ < MOST) {
            tint(spots[spot], spots[spot] + spotLength, ink.accent and 0xffffff or if (spot == spotNow) 0x77000000 else 0x33000000, true)
            spot++
        }
        before.values.forEach(text::removeSpan)
    }

    override fun onScrollChanged(x: Int, y: Int, oldX: Int, oldY: Int) {
        super.onScrollChanged(x, y, oldX, oldY)
        if (!ready) return
        near()
        val painted = painted ?: return
        if (y < painted.first.coerceAtLeast(0) || y + height > painted.last && painted.last < (layout?.height ?: 0)) repaint()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (ready) {
            painted = null
            repaint()
        }
    }

    // Moving

    /** It shows what somebody wants to see. Otherwise Android goes back to the cursor whenever something changes its size */
    private var still = false

    /** Android is with the cursor for a moment. Nobody sees that */
    private var visiting = false

    /** What should be at the top as soon as it's known where that is, or -1 */
    private var restore = -1

    /** The widest line so far, if they aren't wrapped */
    private var widest = 0

    /** What's at the top now, to find it again when everything looks different */
    override fun top(): Int = layout?.let { it.getLineStart(it.getLineForVertical(scrollY)) } ?: maxOf(0, restore)

    override fun onPreDraw(): Boolean {
        // Without a width, Android would put each letter on a line of its own, which takes seconds. It asks again
        if (width == 0) return true
        val (x, y) = scrollX to scrollY
        visiting = still
        val result = super.onPreDraw()
        if (still && (x != scrollX || y != scrollY)) scrollTo(x, y)
        if (visiting) {
            visiting = false
            if (scrollY != y) near()
        }
        return result
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val layout = layout ?: return
        if (restore >= 0 && ready) {
            scrollTo(scrollX, layout.getLineTop(layout.getLineForOffset(restore.coerceAtMost(length()))).coerceIn(0, lowest()))
            restore = -1
        } else if (still && scrollY > lowest()) {
            scrollTo(scrollX, lowest())
        }
        near()
    }

    // A big file, of which only a part is here

    private val again = Runnable { near() }

    override fun near() {
        if (paper.glass == null || !ready || height == 0 || visiting) return
        val layout = layout ?: return
        part = measure()
        if (layout.height - scrollY - height < NEAR * height) paper.feed(true)
        // Not both at once. The other one comes next
        if (scrollY < NEAR * height) paper.feed(false)
    }

    /** How far away from the finger it is now, because lines came or went above it */
    private var slid = 0

    override fun slide(change: () -> Int) {
        val before = layout
        val line = before?.getLineForVertical(scrollY) ?: 0
        val at = before?.getLineStart(line) ?: 0
        val rest = scrollY - (before?.getLineTop(line) ?: 0)
        val more = change()
        val layout = layout ?: return
        val y = layout.getLineTop(layout.getLineForOffset((at + more).coerceIn(0, length()))) + rest
        slid += y - scrollY
        if (restore >= 0) restore = maxOf(0, restore + more)
        still = true
        painted = null
        if (y != scrollY) scrollTo(scrollX, y)
        repaint()
        removeCallbacks(again)
        post(again)
    }

    override fun far(below: Boolean): Int {
        val layout = layout ?: return -1
        val y = if (below) scrollY + height + FAR * height else scrollY - FAR * height
        if (y <= 0 || y >= layout.height) return -1
        return rows.start(rows.rowAt(layout.getLineStart(layout.getLineForVertical(y))))
    }

    override fun edge(bottom: Boolean) {
        scroller.forceFinished(true)
        clearFocus()
        val text = text ?: return
        Selection.setSelection(text, if (bottom) text.length else 0)
        scrollTo(0, if (bottom) lowest() else 0)
        still = true
        painted = null
        repaint()
    }

    override fun leave() {
        val at = selectionEnd.coerceIn(0, length())
        removeCallbacks(ask)
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        clearFocus()
        text?.let { Selection.setSelection(it, at) }
    }

    /** How much of a big file is above the screen: 0 at the beginning, and 1 at the end */
    var part by mutableFloatStateOf(0f)
        private set

    /** How many lines there are before these, for their numbers. null if nobody knows */
    var above: Long? = 0
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    private fun measure(): Float {
        val glass = paper.glass ?: return 0f
        val length = glass.pieces.length
        val layout = layout ?: return 0f
        if (length == 0L) return 0f
        if (glass.atEnd && scrollY >= lowest()) return 1f
        val here = (length - glass.from - glass.behind).toDouble()
        return ((glass.from + here * scrollY / maxOf(1, layout.height)) / length).toFloat().coerceIn(0f, 1f)
    }

    /** How far it goes down. The last line doesn't have to be at the very edge */
    private fun lowest(): Int = (layout?.height ?: 0).let { if (it > height) it - height + (48 * density).toInt() else 0 }

    private fun rightmost(): Int {
        if (!nowrap) return 0
        val layout = layout ?: return 0
        for (line in layout.getLineForVertical(scrollY)..layout.getLineForVertical(scrollY + height)) widest = maxOf(widest, layout.getLineMax(line).toInt())
        return maxOf(0, widest + (24 * density).toInt() - (width - paddingLeft - paddingRight))
    }

    private val scroller = OverScroller(context)
    private var speed: VelocityTracker? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val slowest = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val fastest = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
    private var beginX = 0f
    private var beginY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastTap = 0L

    /** Who the finger belongs to: nobody knows yet, us, or Android's text field */
    private enum class Touch { OPEN, OURS, THEIRS }

    private var touch = Touch.OPEN
    private var stopped = false
    private var straight = false

    private val zoom = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                // Not with every pixel, a long text takes a moment
                if (abs(detector.scaleFactor - 1) < 0.05f) return false
                zoomed(detector.scaleFactor)
                return true
            }
        },
    ).apply { isQuickScaleEnabled = false }

    override fun performLongClick(): Boolean {
        // From now on, it's about selecting something
        if (touch == Touch.OPEN) touch = Touch.THEIRS
        return super.performLongClick()
    }

    override fun performLongClick(x: Float, y: Float): Boolean {
        if (touch == Touch.OPEN) touch = Touch.THEIRS
        return super.performLongClick(x, y)
    }

    private fun take(event: MotionEvent) {
        if (touch == Touch.OURS) return
        touch = Touch.OURS
        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        super.onTouchEvent(cancel)
        cancel.recycle()
    }

    private var looked = 0

    /**
     * Android's text field asks for the keyboard once, and that can get lost if the keyboard has just been thrown out of the
     * memory. Sometimes it isn't started again until somebody begins to type anew, and sometimes Android thinks it's there
     * already, and has to be told to put it away before that. Once it was there, that's it: somebody may have closed it
     */
    private val ask = object : Runnable {
        override fun run() {
            val there = ViewCompat.getRootWindowInsets(this@Pad)?.isVisible(WindowInsetsCompat.Type.ime()) != false
            if (there || locked || !isFocused || !hasWindowFocus() || ++looked > 3 * AWAY + 1) return
            val keyboard = context.getSystemService(InputMethodManager::class.java)
            if (looked % AWAY == 0) {
                keyboard.hideSoftInputFromWindow(windowToken, 0)
            } else if (looked % 4 == 0 || looked % AWAY == 1 && looked > AWAY) {
                keyboard.restartInput(this@Pad)
                keyboard.showSoftInput(this@Pad, 0)
            }
            postDelayed(this, 250)
        }
    }

    // A tap is still one, as Android's text field gets it
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return super.onTouchEvent(event)
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            stopped = !scroller.isFinished
            scroller.forceFinished(true)
            touch = Touch.OPEN
            straight = false
            beginX = event.x
            beginY = event.y
            lastX = event.x
            lastY = event.y
            speed?.recycle()
            speed = VelocityTracker.obtain()
            // The second tap selects a word, and whoever moves then selects more
            if (event.eventTime - lastTap < ViewConfiguration.getDoubleTapTimeout()) touch = Touch.THEIRS
        }
        speed?.addMovement(event)
        if (touch != Touch.THEIRS || event.pointerCount > 1) zoom.onTouchEvent(event)
        if (event.pointerCount > 1 && touch != Touch.THEIRS) take(event)
        if (touch == Touch.OPEN && action == MotionEvent.ACTION_MOVE && hypot(event.x - beginX, event.y - beginY) > slop) {
            take(event)
            lastX = event.x
            lastY = event.y
            straight = abs(event.y - beginY) > 2 * abs(event.x - beginX)
        }
        if (touch != Touch.OURS) {
            if (action == MotionEvent.ACTION_UP) {
                lastTap = event.eventTime
                // The keyboard may come up, and what's written has to be above it
                still = false
                // It was only to stop it
                if (stopped) {
                    take(event)
                    return true
                }
                // Whoever holds it longer wants to select something
                if (event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                    looked = 0
                    removeCallbacks(ask)
                    postDelayed(ask, 250)
                }
            }
            return super.onTouchEvent(event)
        }
        when (action) {
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1 && !zoom.isInProgress) {
                    val x = if (straight) scrollX else (scrollX + lastX - event.x).roundToInt().coerceIn(0, rightmost())
                    val y = (scrollY + lastY - event.y).roundToInt().coerceIn(0, lowest())
                    still = true
                    if (x != scrollX || y != scrollY) scrollTo(x, y)
                }
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // The one that stays goes on from where it is
                val other = if (event.actionIndex == 0) 1 else 0
                lastX = event.getX(other)
                lastY = event.getY(other)
                speed?.clear()
            }
            MotionEvent.ACTION_UP -> {
                speed?.computeCurrentVelocity(1000, fastest)
                val x = if (straight) 0 else -(speed?.xVelocity ?: 0f).toInt()
                val y = -(speed?.yVelocity ?: 0f).toInt()
                if (abs(x) > slowest || abs(y) > slowest) {
                    slid = 0
                    // There may be more by the time it gets there
                    if (paper.glass == null) scroller.fling(scrollX, scrollY, x, y, 0, rightmost(), 0, lowest()) else scroller.fling(scrollX, scrollY, x, y, 0, rightmost(), Int.MIN_VALUE / 2, Int.MAX_VALUE / 2)
                    postInvalidateOnAnimation()
                }
            }
        }
        return true
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            val y = scroller.currY + slid
            val fine = y.coerceIn(0, lowest())
            // It waits at the edge until there's more
            slid += fine - y
            val glass = paper.glass
            if (y != fine && (glass == null || if (y < 0) glass.atBegin else glass.atEnd)) scroller.forceFinished(true)
            scrollTo(scroller.currX, fine)
            postInvalidateOnAnimation()
        } else {
            super.computeScroll()
        }
    }

    override fun canScrollVertically(direction: Int) = if (direction < 0) scrollY > 0 else scrollY < lowest()

    override fun onDetachedFromWindow() {
        paper.top = top()
        if (paper.screen === this) paper.screen = null
        removeCallbacks(paintNow)
        removeCallbacks(again)
        removeCallbacks(ask)
        // The next one brings its own
        val text = paper.text
        text.getSpans(0, text.length, Tint::class.java).forEach(text::removeSpan)
        super.onDetachedFromWindow()
    }

    private companion object {
        /** Quarters of a second until the keyboard is told to go away before it's asked again */
        const val AWAY = 16

        /** One line can be endless */
        const val MOST = 3_000

        /** Wrapping such a line would take seconds, after each letter */
        const val ENDLESS = 20_000

        /** So many screens before the end, the next lines are asked for. And those that are so far away aren't needed */
        const val NEAR = 6
        const val FAR = 10
    }
}
