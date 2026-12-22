package dev.omakasekim.pyrite.vm

import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Hostile bytecode: valid programs with a few bytes overwritten. Whatever the verifier accepts
 * must run without any exception other than [VmTrap] on both backends, before and after
 * optimization, and all four must agree. Anything else means the verifier let through code that
 * the interpreter or the JIT cannot handle.
 */
class VerifierFuzzTest {
    private val pool = Executors.newCachedThreadPool { task -> Thread(task).apply { isDaemon = true } }

    private fun outcome(run: () -> Int): Any = try {
        run()
    } catch (e: VmTrap) {
        e.kind
    } catch (e: Throwable) {
        "crash: $e"
    }

    /** The JIT has no fuel, so it gets a wall-clock limit instead. */
    private fun jitOutcome(program: VerifiedProgram): Any {
        val future = pool.submit<Any> { outcome { VmJit.compile(program).run() } }
        return try {
            future.get(10, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            future.cancel(true)
            "timeout"
        }
    }

    @Test
    fun acceptedMutantsRunTheSameEverywhere() {
        val random = Random(1222)
        var accepted = 0
        repeat(6000) { round ->
            val code = Assembler.assemble(RandomPrograms.generate(random, functions = random.nextInt(4)))
            repeat(1 + random.nextInt(4)) {
                val i = random.nextInt(code.size)
                code[i] = when (random.nextInt(3)) {
                    0 -> random.nextInt(0x1C).toByte()
                    1 -> random.nextInt(256).toByte()
                    else -> (code[i] + random.nextInt(5) - 2).toByte()
                }
            }
            val program = try {
                Verifier.verify(code)
            } catch (e: VerifyError) {
                return@repeat
            }
            accepted++
            val expected = outcome { StackVm(program).run(200_000) }
            if (expected == VmTrap.Kind.OUT_OF_FUEL) return@repeat
            val optimized = VmOptimizer.optimize(program).program
            val where = "round $round:\n${Disassembler.disassemble(program)}"
            assertTrue(expected is Int || expected is VmTrap.Kind, "interpreter $expected, $where")
            assertEquals(expected, jitOutcome(program), "JIT, $where")
            assertEquals(expected, outcome { StackVm(optimized).run(400_000) }, "optimized, $where")
            assertEquals(expected, jitOutcome(optimized), "optimized JIT, $where")
        }
        assertTrue(accepted > 1000, "only $accepted mutants verified")
    }
}
