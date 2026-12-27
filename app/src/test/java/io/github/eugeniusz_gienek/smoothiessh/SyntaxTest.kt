package io.github.eugeniusz_gienek.smoothiessh

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyntaxTest {
    private fun short(hue: Int) = when (Hue.entries[hue]) { Hue.COMMENT -> "C"; Hue.STRING -> "S"; Hue.NUMBER -> "N"; Hue.WORD -> "W"; Hue.NAME -> "K"; Hue.HEAD -> "H" }

    private fun check(path: String, text: String, vararg parts: String) {
        val all = Syntax.of(path, text)!!.read(text)
        assertEquals(parts.toList(), (all.indices step 3).map { short(all[it + 2]) + "|" + text.substring(all[it], all[it + 1]) })
    }

    @Test
    fun configs() {
        check("/etc/ssh/sshd_config", "# it's\nPort 2222\n  UseDNS no # why\n", "C|# it's", "K|Port", "N|2222", "K|UseDNS", "W|no", "C|# why")
        check("nginx.conf", "listen 80;\nroot /srv/it's/here;\n", "K|listen", "N|80", "K|root")
        check("a.conf", "log_format \"\$status #1\" \$host;\n", "K|log_format", "S|\"\$status #1\"", "K|\$host")
        check("/etc/hosts", "127.0.0.1 localhost\n", "N|127.0.0.1")
        check("a.ini", "; old\n[main]\nname = \"x\"\ntime: 10:30.\n", "C|; old", "H|[main]", "K|name", "S|\"x\"", "N|10:30")
        check("Cargo.toml", "[[bin]]\na = '''\nlong\n'''\nb = true\n", "H|[[bin]]", "K|a", "S|'''\nlong\n'''", "K|b", "W|true")
        check("a.service", "[Unit]\nAfter=network.target\n", "H|[Unit]", "K|After")
    }

    @Test
    fun yamlAndJson() {
        check(
            "docker-compose.yml", "services:\n  web: # one\n    - \"80:80\"\n    - url: http://a:1/b\n    on: true\n---\n\"a b\": 'x'\n",
            "K|services", "K|web", "C|# one", "S|\"80:80\"", "K|url", "N|1", "K|on", "W|true", "K|\"a b\"", "S|'x'",
        )
        check("a.json", "{\"a\": \"b\\\"c\", \"n\" : -1.5e3, \"t\":[true,null]}", "K|\"a\"", "S|\"b\\\"c\"", "K|\"n\"", "N|1.5e3", "K|\"t\"", "W|true", "W|null")
    }

    @Test
    fun programs() {
        check("run", "#!/bin/sh\nx=\${1#a}; echo \"\$x\" # done\nif [ -f a ]; then\n", "C|#!/bin/sh", "K|x", "K|\${1#a}", "W|echo", "S|\"\$x\"", "C|# done", "W|if", "W|then")
        check("a.js", "// http://x\nconst a = `long\n1`; /* 2\n3 */ if4\n", "C|// http://x", "W|const", "S|`long\n1`", "C|/* 2\n3 */")
        check("a.py", "def f():\n  '''# no\n  '''\n  return 'it\n", "W|def", "S|'''# no\n  '''", "W|return")
        check("a.sql", "SELECT a -- b\nfrom c", "W|SELECT", "C|-- b", "W|from")
    }

    @Test
    fun tagsAndOthers() {
        check("a.xml", "<?xml version=\"1.0\"?>\n<!-- <a> --><b c='d'>1 < 2</b><e/>", "W|<?xml", "K|version", "S|\"1.0\"", "W|?>", "C|<!-- <a> -->", "W|<b", "K|c", "S|'d'", "W|>", "W|</b", "W|>", "W|<e", "W|/>")
        check("README.md", "# Title\n- a `b`\n```\n# c\n```\nd", "H|# Title", "W|-", "S|`b`", "C|```", "S|# c", "C|```")
        check("a.patch", "--- a\n+++ b\n@@ -1 @@\n-x\n+y\n z", "H|--- a", "H|+++ b", "K|@@ -1 @@", "W|-x", "S|+y")
    }

    @Test
    fun lettersAndLogsStayAsTheyAre() {
        assertNull(Syntax.of("/home/me/letter.txt", "Dear all,\n"))
        assertNull(Syntax.of("/var/log/syslog", "Dec 26 12:00\n"))
        assertNull(Syntax.of("/home/me/notes", ""))
    }

    @Test
    fun whateverIsInThere() {
        val random = Random(5)
        val pieces = listOf("#", "\"", "'", "`", "\\", "\n", " ", "a", "1", "$", "{", "}", "[", "]", ":", "=", "<", ">", "-", "/", "*", "/*", "*/", "'''", "<!--", "-->", ".", "@@", "ż", "---", "\t")
        for (path in listOf("a.sh", "a.conf", "a.ini", "a.yml", "a.json", "a.xml", "a.c", "a.py", "a.sql", "a.md", "a.diff")) {
            repeat(3_000) {
                val text = (0..random.nextInt(30)).joinToString("") { pieces.random(random) }
                val all = Syntax.of(path, text)!!.read(text)
                var last = 0
                for (i in all.indices step 3) {
                    assertTrue("$path: $text", all[i] >= last && all[i + 1] > all[i] && all[i + 1] <= text.length)
                    last = all[i + 1]
                }
            }
        }
    }
}
