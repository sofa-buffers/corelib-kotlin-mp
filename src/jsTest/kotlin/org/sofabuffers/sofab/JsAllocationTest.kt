/*
 * SofaBuffers Kotlin Multiplatform — allocations of the codec on Node.js.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * What the codec allocates must not grow with the message (CORELIB_PLAN §6.6.4). Zero is
 * not possible here: every `Long` is an object. So a payload of 16 bytes is compared with
 * one of 4096 bytes. Node.js only; a browser does not tell how much memory is in use.
 */
class JsAllocationTest {

    private val collect: dynamic = js(
        """(function () {
            if (typeof process === 'undefined' || !process.versions || !process.versions.node) return null;
            eval('require')('v8').setFlagsFromString('--expose-gc');
            return eval('require')('vm').runInNewContext('gc');
        })()""",
    )

    private fun inUse(): Double {
        val m = js("process.memoryUsage()")
        return (m.heapUsed as Double) + (m.arrayBuffers as Double)
    }

    /**
     * Bytes per run: the median, as a collection in between makes a single reading too low.
     * Few runs, so that this is rare.
     */
    private fun perRun(body: () -> Unit): Double {
        repeat(300) { body() }
        return List(7) {
            collect()
            val before = inUse()
            repeat(RUNS) { body() }
            (inUse() - before) / RUNS
        }.sorted()[3]
    }

    private fun check(what: String, run: (size: Int) -> () -> Unit) {
        if (collect == null) return
        val small = perRun(run(16))
        val large = perRun(run(4096))
        assertTrue(large - small < 1024, "$what: $small bytes per run for 16 bytes, $large for 4096")
    }

    private fun message(size: Int): ByteArray {
        val buf = ByteArray(2 * size + 64)
        val os = OStream(buf)
        os.writeBlob(1, ByteArray(size))
        os.writeString(2, "x".repeat(size))
        return buf.copyOf(os.bytesUsed)
    }

    @Test
    fun theMeasurementNoticesAnAllocation() {
        if (collect == null) return
        val kept = arrayOfNulls<ByteArray>(1)
        val bytes = perRun { kept[0] = ByteArray(4096) }
        assertTrue(bytes > 3000, "$bytes bytes per run")
    }

    @Test
    fun anEncodeDoesNotGrowWithTheMessage() {
        check("one buffer") { size ->
            val blob = ByteArray(size)
            val text = "x".repeat(size)
            val buf = ByteArray(2 * size + 64)
            val os = OStream(buf);
            { os.reset(buf); os.writeBlob(1, blob); os.writeString(2, text) }
        }
    }

    @Test
    fun aDecodeInOnePieceDoesNotGrowWithTheMessage() {
        check("one piece") { size ->
            val wire = message(size)
            val input = IStream()
            val visitor = object : Visitor {};
            { input.reset(); input.feed(wire, 0, wire.size, visitor) }
        }
    }

    @Test
    fun aDecodeInPiecesDoesNotGrowWithTheMessage() {
        check("pieces of 64 bytes") { size ->
            val wire = message(size)
            val input = IStream()
            val visitor = object : Visitor {};
            {
                input.reset()
                for (i in wire.indices step 64) input.feed(wire, i, minOf(64, wire.size - i), visitor)
            }
        }
    }

    private companion object {
        const val RUNS = 30
    }
}
