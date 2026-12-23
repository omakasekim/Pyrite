package dev.omakasekim.pyrite

import dev.omakasekim.pyrite.vm.Assembler
import dev.omakasekim.pyrite.vm.AssemblyError
import dev.omakasekim.pyrite.vm.StackVm
import dev.omakasekim.pyrite.vm.Verifier
import dev.omakasekim.pyrite.vm.VmJit
import dev.omakasekim.pyrite.vm.VmOptimizer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RobustnessTest {
    private fun file(text: String): String {
        val path = Files.createTempFile("pyrite", ".txt")
        path.toFile().deleteOnExit()
        Files.writeString(path, text)
        return path.toString()
    }

    private fun cli(vararg args: String, stdin: InputStream = ByteArrayInputStream(ByteArray(0))): Triple<Int, String, String> {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = Cli(stdin, PrintStream(out, true), PrintStream(err, true)).run(arrayOf(*args))
        return Triple(code, out.toString(), err.toString())
    }

    @Test
    fun changingTheBytesAfterVerificationDoesNotChangeTheProgram() {
        val bytes = Assembler.assemble("push 7\nhalt")
        val program = Verifier.verify(bytes)
        bytes.fill(0x03)
        program.code.fill(0x03)
        assertEquals(7, StackVm(program).run())
        assertEquals(7, VmJit.compile(program).run())
    }

    @Test
    fun aProgramUsingTheWholeStackCanBeOptimized() {
        // `store 0; load 0` becomes `dup; store 0`, which needs one more slot than there is.
        val source = "push 5\n".repeat(Verifier.MAX_STACK - 1) + "load 1\nstore 0\nload 0\n" +
            "add\n".repeat(Verifier.MAX_STACK - 1) + "halt"
        val program = Verifier.verify(Assembler.assemble(source))
        assertEquals(Verifier.MAX_STACK, program.maxStack)
        val optimized = VmOptimizer.optimize(program).program
        val expected = 5 * (Verifier.MAX_STACK - 1)
        assertEquals(expected, StackVm(program).run())
        assertEquals(expected, StackVm(optimized).run())
        assertEquals(expected, VmJit.compile(optimized).run())
    }

    @Test
    fun jumpsAcrossMoreThanAShortBranchCompile() {
        val source = "push 0\njz far\n" + "load 0\npush 1\nadd\nstore 0\n".repeat(6_000) + "far: load 0\nhalt"
        val program = Verifier.verify(Assembler.assemble(source))
        assertTrue(program.code.size > 40_000)
        assertEquals(0, StackVm(program).run())
        assertEquals(0, VmJit.compile(program).run())
    }

    @Test
    fun labelsThatNoJumpCouldNameAreRefused() {
        for (line in listOf("push 1: halt", "a b: halt", ": halt")) {
            assertFailsWith<AssemblyError>(line) { Assembler.assemble(line) }
        }
        assertEquals(4, Assembler.assemble("a: b: push 1\nhalt").size)
    }

    @Test
    fun helpIsNotAnError() {
        for (flag in listOf("--help", "-h", "help")) {
            val (code, out, _) = cli(flag)
            assertEquals(0, code, flag)
            assertTrue("usage: pyrite" in out)
        }
        assertEquals(2, cli("vm").first)
    }

    @Test
    fun aTapeThatDoesNotFitInMemoryIsAnError() {
        val (code, _, err) = cli("bf", file("+."), "--tape", Int.MAX_VALUE.toString())
        assertEquals(1, code)
        assertTrue(err.startsWith("error: "), err)
    }

    /** `pyrite bf endless.b | head` has to stop once nobody reads the output any more. */
    @Test
    fun aProgramWhoseOutputIsClosedStops() {
        val closed = object : OutputStream() {
            override fun write(b: Int) = throw IOException("Broken pipe")
        }
        for (mode in listOf(emptyArray(), arrayOf("--interpret"))) {
            var code: Int? = null
            val path = file("+[.]")
            val worker = thread(isDaemon = true) {
                code = Cli(ByteArrayInputStream(ByteArray(0)), PrintStream(closed), PrintStream(ByteArrayOutputStream()))
                    .run(arrayOf("bf", path, *mode))
            }
            worker.join(5_000)
            assertEquals(1, code, "still running")
        }
    }

    /** A prompt has to be on the screen before the program waits for the answer. */
    @Test
    fun outputIsVisibleBeforeInputIsAwaited() {
        val out = ByteArrayOutputStream()
        var seen = ""
        val stdin = object : InputStream() {
            var asked = false
            override fun read(): Int {
                if (asked) return -1
                asked = true
                seen = out.toString()
                return 'x'.code
            }
        }
        // Prints '?', then echoes one character.
        val path = file("+".repeat(63) + ".,.")
        assertEquals(0, Cli(stdin, PrintStream(out), PrintStream(ByteArrayOutputStream())).run(arrayOf("bf", path)))
        assertEquals("?", seen)
        assertEquals("?x", out.toString())
    }
}
