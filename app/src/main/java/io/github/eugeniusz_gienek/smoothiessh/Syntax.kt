package io.github.eugeniusz_gienek.smoothiessh

/** What a part of a text is, so it can have a colour of its own */
enum class Hue { COMMENT, STRING, NUMBER, WORD, NAME, HEAD }

/**
 * A rough idea of how a kind of file is written: enough to see at a glance what's a comment, a value or a name. It doesn't
 * have to understand it.
 *
 * @property comments what a comment begins with, until the end of the line
 * @property block what a longer one begins and ends with
 * @property quotes what texts are between, on one line
 * @property long the same, but over several lines
 * @property words those with a meaning of their own
 * @property names how names are found
 */
class Syntax private constructor(
    private val comments: List<String> = emptyList(),
    private val block: Pair<String, String>? = null,
    private val quotes: String = "\"'",
    private val long: List<String> = emptyList(),
    private val words: Set<String> = emptySet(),
    private val names: Names = Names.NONE,
    private val dollars: Boolean = false,
) {
    /** What's a name: what's in front of a = or a :, the first word of a line, or what's in front of a : in quotes */
    private enum class Names { NONE, KEY, FIRST, QUOTED, YAML, TAGS, MARKDOWN, DIFF }

    /** Collects them: begin, end and which one it is, over and over */
    private class Found {
        var all = IntArray(1024)
        var size = 0

        fun add(from: Int, to: Int, hue: Hue) {
            if (to <= from) return
            if (size + 3 > all.size) all = all.copyOf(all.size * 2)
            all[size++] = from
            all[size++] = to
            all[size++] = hue.ordinal
        }
    }

    /** All parts that have a colour, in their order: for each the begin, the end and the number of its [Hue] */
    fun read(text: String): IntArray {
        val found = Found()
        when (names) {
            Names.TAGS -> tags(text, found)
            Names.MARKDOWN, Names.DIFF -> lines(text, found)
            else -> usual(text, found)
        }
        return found.all.copyOf(found.size)
    }

    private fun usual(text: String, found: Found) {
        var i = 0
        var begins = true
        while (i < text.length) {
            if (begins) {
                begins = false
                i = head(text, i, found)
                continue
            }
            val c = text[i]
            if (c == '\n') {
                begins = true
                i++
                continue
            }
            val comment = comment(text, i)
            if (comment > i) {
                found.add(i, comment, Hue.COMMENT)
                i = comment
                continue
            }
            val quoted = quoted(text, i)
            when {
                quoted > i -> {
                    val name = names == Names.QUOTED && next(text, quoted) == ':'
                    found.add(i, quoted, if (name) Hue.NAME else Hue.STRING)
                    i = quoted
                }
                dollars && c == '$' -> {
                    val end = variable(text, i)
                    found.add(i, end, Hue.NAME)
                    i = maxOf(end, i + 1)
                }
                c.isDigit() -> {
                    val end = end(text, i) { it.isLetterOrDigit() || it == '_' || it == '.' || it == ':' || it == '%' }
                    // What belongs to a sentence or a line doesn't belong to the number
                    val real = text.trimEnd(i, end, ".:")
                    found.add(i, real, Hue.NUMBER)
                    i = end
                }
                c.isLetter() || c == '_' -> {
                    val end = end(text, i) { it.isLetterOrDigit() || it == '_' || it == '-' && names != Names.NONE }
                    if (text.substring(i, end) in words) found.add(i, end, Hue.WORD)
                    i = end
                }
                else -> i++
            }
        }
    }

    /** The begin of a line: a title in brackets, or the name of something */
    private fun head(text: String, from: Int, found: Found): Int {
        val i = end(text, from) { it == ' ' || it == '\t' }
        if (i >= text.length || names == Names.NONE || names == Names.QUOTED || comment(text, i) > i) return i
        val line = text.indexOf('\n', i).let { if (it < 0) text.length else it }
        if (names != Names.YAML && text[i] == '[') {
            val end = text.indexOf(']', i)
            if (end in i..<line) {
                val whole = if (text.startsWith("]]", end)) end + 2 else end + 1
                found.add(i, whole, Hue.HEAD)
                return whole
            }
        }
        if (names == Names.YAML) {
            val begin = end(text, i) { it == '-' || it == ' ' }
            if (begin >= line || text.startsWith("---", i)) return i
            val quoted = quoted(text, begin)
            val end = if (quoted > begin) quoted else end(text, begin) { it != ':' && it != '\n' && it != '#' && it != '"' && it != '\'' && it != '{' && it != '[' }.let { at ->
                // A : within a word, like in an address, is part of it
                var here = at
                while (here < line && text[here] == ':' && here + 1 < line && !text[here + 1].isWhitespace()) here = end(text, here + 1) { it != ':' && it != '\n' }
                here
            }
            if (end < line && text[end] == ':') {
                found.add(begin, end, Hue.NAME)
                return end + 1
            }
            return begin
        }
        val end = end(text, i) { it.isLetterOrDigit() || it in "_-./@*+" }
        val then = end(text, end) { it == ' ' || it == '\t' }
        val sign = text.getOrNull(then)
        if (end > i && (sign == '=' || sign == ':' && names == Names.FIRST || names == Names.FIRST && !text[i].isDigit())) {
            found.add(i, end, Hue.NAME)
            return end
        }
        return i
    }

    /** Where a comment that begins here ends, or [i] */
    private fun comment(text: String, i: Int): Int {
        if (block != null && text.startsWith(block.first, i)) {
            val end = text.indexOf(block.second, i + block.first.length)
            return if (end < 0) text.length else end + block.second.length
        }
        for (one in comments) {
            if (!text.startsWith(one, i)) continue
            // In a shell, ${x#y} isn't one, and http://… isn't one either
            val before = if (i == 0) '\n' else text[i - 1]
            val fits = when (one) {
                "#" -> before.isWhitespace() || before == ';'
                ";" -> before == '\n'
                "//" -> before != ':'
                else -> true
            }
            if (fits) return text.indexOf('\n', i).let { if (it < 0) text.length else it }
        }
        return i
    }

    /** Where a text in quotes that begins here ends, or [i]. If it isn't closed on the same line, it's no quote */
    private fun quoted(text: String, i: Int): Int {
        for (one in long) {
            if (!text.startsWith(one, i)) continue
            val end = text.indexOf(one, i + one.length)
            return if (end < 0) text.length else end + one.length
        }
        val quote = text[i]
        if (quote !in quotes) return i
        var at = i + 1
        while (at < text.length) {
            when (text[at]) {
                '\n' -> return i
                '\\' -> at++
                quote -> return at + 1
            }
            at++
        }
        return i
    }

    private fun variable(text: String, i: Int): Int = when (text.getOrNull(i + 1)) {
        '{' -> text.indexOf('}', i).let { end -> if (end < 0 || text.indexOf('\n', i).let { it in 0..<end }) i + 1 else end + 1 }
        null -> i + 1
        else -> end(text, i + 1) { it.isLetterOrDigit() || it == '_' }.let { if (it == i + 1 && text[it] in "?!#@*$") it + 1 else it }.let { if (it == i + 1) i else it }
    }

    /** XML and HTML */
    private fun tags(text: String, found: Found) {
        var i = 0
        while (i < text.length) {
            val open = text.indexOf('<', i)
            if (open < 0) return
            if (text.startsWith("<!--", open)) {
                i = text.indexOf("-->", open).let { if (it < 0) text.length else it + 3 }
                found.add(open, i, Hue.COMMENT)
                continue
            }
            var at = end(text, open + 1) { it == '/' || it == '?' || it == '!' }
            val name = end(text, at) { it.isLetterOrDigit() || it in "_-:." }
            if (name == at) {
                i = open + 1
                continue
            }
            found.add(open, name, Hue.WORD)
            at = name
            while (at < text.length && text[at] != '>') {
                val c = text[at]
                val quote = if (c == '"' || c == '\'') text.indexOf(c, at + 1) else -1
                when {
                    quote > 0 -> {
                        found.add(at, quote + 1, Hue.STRING)
                        at = quote + 1
                    }
                    c.isLetter() || c == '_' -> {
                        val end = end(text, at) { it.isLetterOrDigit() || it in "_-:." }
                        found.add(at, end, Hue.NAME)
                        at = end
                    }
                    else -> at++
                }
            }
            // Not if the file ends in the middle of it
            if (at < text.length) found.add(if (at > name && text[at - 1] in "/?") at - 1 else at, ++at, Hue.WORD)
            i = at
        }
    }

    /** Those where the begin of a line says what the whole line is */
    private fun lines(text: String, found: Found) {
        var from = 0
        var code = false
        while (from < text.length) {
            val end = text.indexOf('\n', from).let { if (it < 0) text.length else it }
            fun begins(vararg with: String) = with.any { text.startsWith(it, from) }
            if (names == Names.DIFF) {
                when {
                    begins("@@") -> found.add(from, end, Hue.NAME)
                    begins("diff ", "index ", "+++", "---") -> found.add(from, end, Hue.HEAD)
                    begins("+") -> found.add(from, end, Hue.STRING)
                    begins("-") -> found.add(from, end, Hue.WORD)
                }
            } else if (begins("```", "~~~")) {
                code = !code
                found.add(from, end, Hue.COMMENT)
            } else if (code) {
                found.add(from, end, Hue.STRING)
            } else if (begins("#")) {
                found.add(from, end, Hue.HEAD)
            } else {
                var i = end(text, from) { it == ' ' }
                val sign = text.getOrNull(i)
                if (sign == '>' || (sign == '-' || sign == '*' || sign == '+') && text.getOrNull(i + 1) == ' ') found.add(i, ++i, Hue.WORD)
                while (i < end) {
                    val close = if (text[i] == '`') text.indexOf('`', i + 1) else -1
                    if (close in i..<end) {
                        found.add(i, close + 1, Hue.STRING)
                        i = close
                    }
                    i++
                }
            }
            from = end + 1
        }
    }

    private inline fun end(text: String, from: Int, fits: (Char) -> Boolean): Int {
        var i = from
        while (i < text.length && fits(text[i])) i++
        return i
    }

    private fun String.trimEnd(from: Int, to: Int, what: String): Int {
        var end = to
        while (end > from + 1 && this[end - 1] in what) end--
        return end
    }

    /** What comes next that isn't a space */
    private fun next(text: String, from: Int) = text.getOrNull(end(text, from) { it == ' ' || it == '\t' })

    companion object {
        private fun words(all: String) = all.split(' ').toSet()

        private val SWITCHES = words("true false yes no on off null none True False None Yes No On Off")
        private val SHELL = Syntax(
            listOf("#"), quotes = "\"'`", names = Names.KEY, dollars = true,
            words = words("if then else elif fi for while until do done case esac in function return exit local export readonly set unset shift break continue source alias echo cd eval exec trap test true false FROM RUN COPY ADD ENV ARG CMD ENTRYPOINT WORKDIR EXPOSE VOLUME USER LABEL"),
        )
        private val CONF = Syntax(listOf("#", ";"), names = Names.FIRST, dollars = true, words = SWITCHES)
        private val INI = Syntax(listOf("#", ";"), names = Names.KEY, dollars = true, words = SWITCHES, long = listOf("\"\"\"", "'''"))
        private val YAML = Syntax(listOf("#"), names = Names.YAML, words = SWITCHES)
        private val JSON = Syntax(listOf("//"), "/*" to "*/", names = Names.QUOTED, words = words("true false null"), quotes = "\"")
        private val XML = Syntax(names = Names.TAGS)
        private val CODE = Syntax(
            listOf("//"), "/*" to "*/", quotes = "\"'", long = listOf("\"\"\"", "`"),
            words = words(
                "if else for while do switch case default break continue return goto try catch finally throw throws new delete this super self class struct enum interface trait impl object extends implements " +
                    "public private protected internal static final const let var val fun func fn function def void int long short char float double bool boolean byte string String unsigned signed auto import package use mod pub mut " +
                    "namespace using include define typedef template typename virtual override abstract async await yield in is as of when where match type export from null nil undefined true false True False echo require " +
                    "go defer chan select range map union extern inline sizeof typeof instanceof",
            ),
        )
        private val SCRIPT = Syntax(
            listOf("#"), long = listOf("\"\"\"", "'''"),
            words = words(
                "if elif else unless for foreach while until do end def class module begin rescue ensure try except finally raise return yield import from as with pass break continue lambda and or not in is None True False nil true false self " +
                    "global nonlocal assert del async await print require use my our sub package local next last puts then case when",
            ),
        )
        private val DASHES = Syntax(
            listOf("--"), "/*" to "*/",
            words = words(
                "select insert update delete from where and or not null into values set create table index view drop alter add primary key foreign references unique default join left right inner outer on group by order having limit offset as distinct union all case when then else end begin commit rollback if exists " +
                    "local function return for while do repeat until in nil true false elseif require",
            ).let { all -> all + all.map(String::uppercase) },
        )
        private val MARKDOWN = Syntax(names = Names.MARKDOWN)
        private val DIFF = Syntax(names = Names.DIFF)

        private val ENDINGS: Map<String, Syntax> = buildMap {
            fun these(syntax: Syntax, endings: String) = endings.split(' ').forEach { put(it, syntax) }
            these(SHELL, "sh bash zsh ksh ash fish profile bashrc zshrc bash_profile bash_aliases bash_logout zprofile env mk ebuild eclass")
            these(CONF, "conf cnf cfg config rules list allow deny vhost htaccess nanorc vimrc screenrc")
            these(INI, "ini toml properties service socket timer mount target network netdev link desktop repo gitconfig editorconfig npmrc inf reg container")
            these(YAML, "yml yaml")
            these(JSON, "json json5 jsonc webmanifest har")
            these(XML, "xml html htm xhtml svg plist xsl xsd rss atom kml csproj")
            these(CODE, "c h cc cpp cxx hpp java kt kts js mjs cjs ts tsx jsx go rs php css scss less swift cs scala groovy gradle dart zig proto glsl v")
            these(SCRIPT, "py pyw rb pl pm r jl tcl ex exs nim cr")
            these(DASHES, "sql lua hs elm")
            these(MARKDOWN, "md markdown")
            these(DIFF, "diff patch")
        }
        private val NAMES: Map<String, Syntax> = mapOf(
            "dockerfile" to SHELL, "containerfile" to SHELL, "makefile" to SHELL, "crontab" to CONF, "fstab" to CONF, "hosts" to CONF, "caddyfile" to CONF,
            "sshd_config" to CONF, "ssh_config" to CONF, "authorized_keys" to CONF, "known_hosts" to CONF, "sudoers" to CONF, "vagrantfile" to SCRIPT, "gemfile" to SCRIPT,
        )

        /** null if there's nothing to be seen in it, like in a letter or a log */
        fun of(path: String, text: String): Syntax? {
            val name = Paths.name(path).lowercase()
            NAMES[name]?.let { return it }
            ENDINGS[name.substringAfterLast('.', "")]?.let { return it }
            val first = text.lineSequence().first().take(200)
            return when {
                first.startsWith("#!") -> when {
                    Regex("python|perl|ruby").containsMatchIn(first) -> SCRIPT
                    Regex("node|deno|bun|php").containsMatchIn(first) -> CODE
                    else -> SHELL
                }
                first.startsWith("<?xml") || first.startsWith("<!DOCTYPE", true) || first.startsWith("<html", true) -> XML
                first.startsWith("<?php") -> CODE
                first.startsWith("--- ") || first.startsWith("diff ") -> DIFF
                '.' !in name.drop(1) && path.startsWith("/etc/") -> CONF
                else -> null
            }
        }
    }
}
