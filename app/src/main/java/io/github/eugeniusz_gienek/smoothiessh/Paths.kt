package io.github.eugeniusz_gienek.smoothiessh

/** Paths on the server, which always have slashes */
object Paths {
    fun join(folder: String, name: String) = if (folder.endsWith('/')) folder + name else "$folder/$name"

    /** null for the root */
    fun parent(path: String): String? {
        val clean = path.trimEnd('/')
        if (clean.isEmpty()) return null
        return clean.substringBeforeLast('/').ifEmpty { "/" }
    }

    fun name(path: String) = path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }

    /**
     * The folders on the way to this one, from the root on, with their paths.
     *
     * @param home if it's somewhere in there, it begins with that one
     */
    fun steps(path: String, home: String? = null): List<Pair<String, String>> {
        if (home != null && (path == home || path.startsWith("$home/"))) {
            return listOf("~" to home) + steps(path.removePrefix(home)).drop(1).map { (name, to) -> name to home + to }
        }
        val names = path.split('/').filter { it.isNotEmpty() }
        return listOf("/" to "/") + names.mapIndexed { i, name -> name to "/" + names.take(i + 1).joinToString("/") }
    }

    /** "photo.jpg" becomes "photo (1).jpg", or the next number that's free */
    fun free(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        // Only one dot at the beginning is a hidden file, not an ending
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val (begin, end) = name.substring(0, dot) to name.substring(dot)
        return generateSequence(1) { it + 1 }.map { "$begin ($it)$end" }.first { it !in taken }
    }

    /** "rwxr-xr-x", as ls has it */
    fun rights(mode: Int) = (8 downTo 0).joinToString("") { if (mode shr it and 1 == 1) "xwr"[it % 3].toString() else "-" }
}
