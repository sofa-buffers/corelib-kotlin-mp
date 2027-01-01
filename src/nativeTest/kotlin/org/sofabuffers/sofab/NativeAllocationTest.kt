/*
 * SofaBuffers Kotlin Multiplatform — allocations of the codec on Kotlin/Native.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * After construction, encoding and decoding allocate nothing (CORELIB_PLAN §6.6.4).
 * The garbage collector reports how many objects it has swept; what the codec allocates
 * per message would be among them.
 */
@OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
class NativeAllocationTest {

    private fun swept(body: () -> Unit): Long {
        GC.collect()
        val epoch = GC.lastGCInfo!!.epoch
        body()
        GC.collect()
        val info = GC.lastGCInfo!!
        assertEquals(epoch + 1, info.epoch, "the garbage was so much that a collection ran in between")
        return info.sweepStatistics.values.sumOf { it.sweptCount }
    }

    private class Count : Visitor {
        var n = 0L
        override fun unsigned(id: Int, value: Long) { n += value }
        override fun signed(id: Int, value: Long) { n += value }
        override fun fp32(id: Int, value: Float) { n++ }
        override fun fp64(id: Int, value: Double) { n++ }
        override fun string(id: Int, total: Int, offset: Int, data: ByteArray, chunkOffset: Int, chunkLength: Int) { n += chunkLength }
        override fun blob(id: Int, total: Int, offset: Int, data: ByteArray, chunkOffset: Int, chunkLength: Int) { n += chunkLength }
    }

    private val blob = ByteArray(5000) { it.toByte() }
    private val longs = longArrayOf(1, 300, Long.MIN_VALUE)
    private val floats = FloatArray(300) { it + 0.5f }
    private val doubles = DoubleArray(300) { it + 0.5 }

    /** Every kind of field as the last one of a long message, which has code of its own. */
    private val endings = listOf<Pair<String, (OStream) -> Unit>>(
        "unsigned" to { it.writeUnsigned(1, 5) },
        "two-byte unsigned" to { it.writeUnsigned(1, 300) },
        "signed" to { it.writeSigned(1, -5) },
        "unsigned array" to { it.writeArrayUnsigned(1, longs) },
        "small unsigned array" to { it.writeArrayUnsigned(1, longArrayOf(1, 2, 3)) },
        "signed array" to { it.writeArraySigned(1, longs) },
        "small signed array" to { it.writeArraySigned(1, longArrayOf(1, -2, 3)) },
        "float" to { it.writeFp32(1, 3.5f) },
        "float array" to { it.writeArrayFp32(1, floats) },
        "string" to { it.writeString(1, "aä€𝄞") },
        "blob" to { it.writeBlob(1, blob) },
    )
    private val text = "aä€𝄞".repeat(100)

    private fun write(os: OStream) {
        os.writeUnsigned(1, -1L)
        os.writeSigned(2, -12_345L)
        os.writeFp32(3, 3.5f)
        os.writeFp64(4, 2.5)
        os.writeString(5, "aä€𝄞 the quick brown fox")
        os.writeString(5, text)
        os.writeBlob(6, blob)
        os.writeArrayUnsigned(7, longs)
        os.writeArrayFp32(8, floats)
        os.writeArrayFp64(9, doubles)
        os.writeSequenceBeginLazy(10)
        os.writeUnsigned(1, 5)
        os.writeSequenceEnd()
    }

    @Test
    fun theMeasurementNoticesAnAllocation() {
        val kept = arrayOfNulls<ByteArray>(1)
        assertTrue(swept { repeat(RUNS) { kept[0] = ByteArray(16) } } >= RUNS - 1)
    }

    @Test
    fun anEncodeAllocatesNothing() {
        val buf = ByteArray(16_384)
        val os = OStream(buf)
        val small = ByteArray(16)
        val sink = OStream(small, 0) { _, _, _ -> }
        assertTrue(swept { repeat(RUNS) { os.reset(buf); write(os) } } < SLACK, "into one buffer")
        assertTrue(swept { repeat(RUNS) { write(sink); sink.flush() } } < SLACK, "through a small one")
    }

    @Test
    fun aDecodeAllocatesNothing() {
        val buf = ByteArray(16_384)
        val os = OStream(buf)
        write(os)
        val used = os.bytesUsed
        val input = IStream()
        val count = Count()
        assertTrue(swept { repeat(RUNS) { input.reset(); input.feed(buf, 0, used, count) } } < SLACK, "in one piece")
        assertTrue(
            swept {
                repeat(RUNS / 10) {
                    input.reset()
                    for (i in 0 until used) input.feed(buf, i, 1, count)
                }
            } < SLACK,
            "byte by byte",
        )
    }

    @Test
    fun noLastFieldAllocates() {
        val buf = ByteArray(16_384)
        val count = Count()
        val found = endings.filter { (_, field) ->
            val os = OStream(buf)
            os.writeBlob(6, blob)
            field(os)
            val used = os.bytesUsed
            val input = IStream()
            swept { repeat(RUNS) { input.reset(); input.feed(buf, 0, used, count) } } >= SLACK
        }.map { it.first }
        assertEquals(emptyList(), found)
    }

    private companion object {
        const val RUNS = 2_000

        /** Objects of the runtime and of the test itself; one per run would be more. */
        const val SLACK = 100
    }
}
