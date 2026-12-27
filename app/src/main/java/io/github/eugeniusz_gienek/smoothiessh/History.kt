package io.github.eugeniusz_gienek.smoothiessh

/** What was done to a text, to undo it and to do it again */
class History(private val clock: () -> Long = System::currentTimeMillis) {
    /** Where the text began, if it was only a part of a big one: the place in there, and how many lines were before it */
    data class Base(val at: Long = 0, val line: Long? = 0)

    /** From [at] on, [before] became [after] */
    data class Step(val at: Int, val before: String, val after: String, val base: Base = Base()) {
        val back get() = Step(at, after, before, base)
    }

    private val steps = ArrayList<Step>()

    /** How many of them are done. Those behind it were undone */
    private var place = 0

    /** Where it was the same as the file, or -1 if there's no way back to that */
    private var saved = 0

    /** The same for the text that's being saved at the moment */
    private var asked = 0

    /** What comes next is something new, even if it's right behind the last one */
    private var closed = true
    private var last = 0L
    private var weight = 0

    val canUndo get() = place > 0
    val canRedo get() = place < steps.size

    /** If the text is another one than in the file */
    val changed get() = place != saved

    fun add(at: Int, before: String, after: String, base: Base = Base()) {
        // Keyboards replace whole words, even if it's only one more letter
        val same = before.commonPrefixWith(after).length
        val tail = minOf(before.length, after.length) - same
        val end = before.commonSuffixWith(after).length.coerceAtMost(tail)
        val step = Step(at + same, before.substring(same, before.length - end), after.substring(same, after.length - end), base)
        if (step.before.isEmpty() && step.after.isEmpty()) return
        while (steps.size > place) weight -= steps.removeAt(steps.lastIndex).weight
        if (saved > place) saved = -1
        if (asked > place) asked = -1
        val now = clock()
        val together = if (closed || now - last > PAUSE || saved == place) null else steps.lastOrNull()?.with(step)
        if (together != null) {
            weight += together.weight - steps.last().weight
            steps[steps.lastIndex] = together
        } else {
            steps += step
            weight += step.weight
            place++
        }
        last = now
        closed = false
        while (steps.size > 1 && (weight > HEAVIEST || steps.size > MOST)) {
            weight -= steps.removeAt(0).weight
            place--
            if (saved >= 0) saved--
            if (asked >= 0) asked--
        }
    }

    /** It's another part of the text now. What comes next has nothing to do with the last step */
    fun cut() {
        closed = true
    }

    /** What [undo] would return, or [redo] */
    fun next(back: Boolean): Step? = if (back) steps.getOrNull(place - 1)?.back else steps.getOrNull(place)

    /** What to do to the text to undo the last step */
    fun undo(): Step? {
        if (!canUndo) return null
        closed = true
        return steps[--place].back
    }

    fun redo(): Step? {
        if (!canRedo) return null
        closed = true
        return steps[place++]
    }

    /** This is the text that's going to be saved. Somebody may write on in the meantime */
    fun saving() {
        closed = true
        asked = place
    }

    /** That one is in the file now */
    fun saved() {
        saved = asked
    }

    /** Another text altogether. It's the one of the file */
    fun clear() {
        steps.clear()
        weight = 0
        place = 0
        saved = 0
        asked = 0
        closed = true
    }

    /** Nobody can undo any of it from now on */
    fun forget() {
        val before = changed
        clear()
        if (before) different()
    }

    /** The text isn't the one of the file, and there's no way to get there by undoing something */
    fun different() {
        saved = -1
        asked = -1
    }

    private val Step.weight get() = before.length + after.length

    /** Typing a word, or deleting it letter by letter, is one step */
    private fun Step.with(next: Step): Step? = when {
        '\n' in next.after || '\n' in next.before -> null
        next.before.isEmpty() && before.isEmpty() && next.at == at + after.length && !(next.after.first().isWhitespace() && !after.last().isWhitespace()) -> copy(after = after + next.after)
        // Backspace, and delete
        next.after.isEmpty() && after.isEmpty() && next.at + next.before.length == at -> Step(next.at, next.before + before, "", base)
        next.after.isEmpty() && after.isEmpty() && next.at == at -> copy(before = before + next.before)
        else -> null
    }

    private companion object {
        const val PAUSE = 3_000L
        const val MOST = 1_000
        const val HEAVIEST = 4_000_000
    }
}
