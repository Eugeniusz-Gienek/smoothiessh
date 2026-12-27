package io.github.eugeniusz_gienek.smoothiessh

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** With every shell that's here. BusyBox brings its own head, tail and grep, as on many small servers */
class SpliceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun busybox() = listOf("/bin/busybox", "/usr/bin/busybox").firstOrNull { File(it).exists() }

    private fun shells() = listOfNotNull(
        listOf("/bin/sh"), listOf("/bin/bash").takeIf { File("/bin/bash").exists() },
        busybox()?.let { box ->
            val tools = folder.newFolder("tools${System.nanoTime()}")
            for (tool in listOf("sh", "head", "tail", "wc", "grep", "cat", "mktemp", "rm", "tr", "printf", "sleep")) File(tools, tool).apply { writeText("#!$box sh\nexec $box $tool \"\$@\"\n") }.setExecutable(true)
            listOf("env", "PATH=$tools", "$tools/sh")
        },
    )

    private fun run(shell: List<String>, script: String): Pair<Int, String> {
        // Not every computer that runs this can have all letters in a command
        val file = folder.newFile().apply { writeText(script) }
        val process = ProcessBuilder(shell + file.path).start()
        process.outputStream.close()
        val said = process.inputStream.bufferedReader().readText()
        return process.waitFor() to said
    }

    @Test
    fun looksInAFile() {
        assumeTrue(File("/bin/sh").exists())
        val file = File(folder.root, "it's a \$log.txt")
        val text = (1..5000).joinToString("\n") { "line $it -x ż" }
        file.writeText(text)
        val data = text.toByteArray()
        for (shell in shells()) {
            assertEquals(0 to listOf(0L), run(shell, Splice.linesBefore(file.path, 0)).let { it.first to Splice.numbers(it.second) })
            val at = 30_000L
            assertEquals(Pieces.lines(data, 0, at.toInt()), Splice.numbers(run(shell, Splice.linesBefore(file.path, at)).second).single())
            val (lines, bytes) = Splice.numbers(run(shell, Splice.firstLines(file.path, 1234)).second)
            assertEquals(1234, lines)
            assertEquals("line 1235 -x ż", String(data, bytes.toInt(), 15))
            // There aren't so many, and the last one has no end
            assertEquals(listOf(4999L, data.size.toLong()), Splice.numbers(run(shell, Splice.firstLines(file.path, 100_000)).second))
            assertEquals(9, run(shell, Splice.linesBefore(file.path + "x", 5)).first)

            fun find(what: String, exactly: Boolean, from: Long, to: Long, last: Boolean): Long? {
                val (end, said) = run(shell, Splice.find(file.path, what, exactly, from, to, last))
                if (end == 9) return null
                return Splice.found(said, from)
            }
            // BusyBox can't
            if (find("line", true, 0, 100, false) == null) {
                assertTrue("$shell", shell.first() == "env")
                continue
            }
            fun place(what: String, from: Int = 0) = text.indexOf(what, from).let { text.substring(0, it).toByteArray().size.toLong() }
            assertEquals(place("line 777 "), find("line 777 ", true, 0, data.size.toLong(), false))
            assertEquals(place("line 777 "), find("LINE 777 ", false, 100, data.size.toLong(), false))
            assertEquals(-1L, find("LINE 777 ", true, 0, data.size.toLong(), false))
            assertEquals(-1L, find("line 777 ", true, place("line 777 ") + 1, data.size.toLong(), false))
            assertEquals(place("line 4999 ") + 10, find("-x ż", true, 0, place("line 5000"), true))
            assertEquals(place("line 1") + 7, find("-x", true, 0, 5000, false))
        }
    }

    @Test
    fun putsAFileTogether() {
        assumeTrue(File("/bin/sh").exists())
        val random = Random(3)
        for (shell in shells()) {
            repeat(25) { round ->
                val file = File(folder.root, "it's a \$log $round.txt")
                val data = random.nextBytes(random.nextInt(1, 200_000))
                file.writeBytes(data)
                file.setExecutable(true)
                var model = data
                var pieces = Pieces(data.size.toLong())
                repeat(random.nextInt(1, 12)) {
                    val from = random.nextInt(model.size + 1)
                    val to = random.nextInt(from, minOf(model.size, from + if (random.nextInt(4) == 0) 100_000 else 20) + 1)
                    val new = random.nextBytes(random.nextInt(if (random.nextInt(4) == 0) 50_000 else 20))
                    pieces = pieces.replace(from.toLong(), to.toLong(), new, model, from)
                    model = model.copyOf(from) + new + model.copyOfRange(to, model.size)
                }
                assertEquals(model.size.toLong(), pieces.length)
                val again = Pieces.from(pieces.plan(), pieces.news())
                assertEquals(pieces.plan(), again.plan())
                val (end, place) = run(shell, Splice.begin(file.path))
                assertEquals(0, end)
                val temporary = place.trim()
                assertEquals(folder.root.path, File(temporary).parent)
                File(temporary, "new").writeBytes(pieces.news())
                val target = if (round % 3 == 0) File(folder.root, "another one $round") else file
                File(temporary, "do").writeText(Splice.build(temporary, file.path, target.path, target != file, pieces))
                assertEquals(0 to "", run(shell, Splice.run(temporary)))
                assertEquals(0 to "", run(shell, Splice.wait(temporary)))
                assertArrayEquals("$shell", model, target.readBytes())
                if (target == file) assertTrue(file.canExecute()) else assertArrayEquals(data, file.readBytes())
                assertFalse(File(temporary).exists())
            }
        }
    }

    /** The connection is gone, but the server isn't done yet */
    @Test
    fun waitsForIt() {
        assumeTrue(File("/bin/sh").exists())
        for (shell in shells()) {
            val temporary = folder.newFolder()
            val busy = ProcessBuilder(shell + "-c" + "echo $$ > ${temporary.path}/process; sleep 2; echo done > ${temporary.path}/all; :").start()
            while (File(temporary, "process").length() == 0L) Thread.sleep(20)
            assertEquals(0 to Splice.all(temporary.path) + "\n", run(shell, Splice.wait(temporary.path)))
            assertEquals("done\n", File(temporary, "all").readText())
            busy.waitFor()
        }
    }

    @Test
    fun leavesTheOldOneAloneIfSomethingIsWrong() {
        assumeTrue(File("/bin/sh").exists())
        for (shell in shells()) {
            val file = folder.newFile()
            file.writeText("0123456789")
            val pieces = Pieces(10).replace(3, 4, "three".toByteArray(), "3".toByteArray())
            // It has got shorter in the meantime
            file.writeText("01234")
            val temporary = run(shell, Splice.begin(file.path)).second.trim()
            File(temporary, "new").writeBytes(pieces.news())
            File(temporary, "do").writeText(Splice.build(temporary, file.path, file.path, false, pieces))
            assertEquals(5, run(shell, Splice.run(temporary)).first)
            assertEquals("01234", file.readText())
            assertFalse(File(temporary).exists())
            // The last step can't work: the new file is still there, all of it
            val again = run(shell, Splice.begin(file.path)).second.trim()
            File(again, "new").writeBytes(pieces.news())
            file.writeText("0123456789")
            File(again, "do").writeText(Splice.build(again, file.path, folder.root.path, false, pieces))
            assertEquals(Splice.HALF, run(shell, Splice.run(again)).first)
            assertEquals("012three456789", File(Splice.all(again)).readText())
            assertEquals(0 to Splice.all(again) + "\n", run(shell, Splice.wait(again)))
            run(shell, Splice.forget(again))
            assertFalse(File(again).exists())
        }
    }
}
