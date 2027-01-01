/*
 * SofaBuffers Kotlin Multiplatform — the growth geometry of the wrapper-array helpers.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Filling an array must not cost O(n²) copies (CORELIB_PLAN §7.2 item 8): twice the
 * elements allocate about twice the bytes, not four times.
 */
@OptIn(ExperimentalUnsignedTypes::class)
class SeqGrowthAllocationTest {

    private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

    private fun allocated(n: Int, fill: (Int) -> Unit): Long = (1..5).minOf {
        val before = threads.currentThreadAllocatedBytes
        fill(n)
        threads.currentThreadAllocatedBytes - before
    }

    private fun ratio(fill: (Int) -> Unit): Double = allocated(2 * N, fill).toDouble() / allocated(N, fill)

    /** One element after the other, and only the last one. */
    private fun <T> assertLinear(what: String, reserve: (MutableList<T>, Int) -> Unit) {
        val dense = ratio { n ->
            val out = mutableListOf<T>()
            for (id in 0 until n) reserve(out, id)
        }
        val sparse = ratio { n -> reserve(mutableListOf(), n - 1) }
        assertTrue(dense < 3, "$what, every element: twice the elements cost $dense times the bytes")
        assertTrue(sparse < 3, "$what, last element only: twice the elements cost $sparse times the bytes")
    }

    @Test
    fun elementsAndRowsGrowLinearly() {
        assertLinear<String>("placeElem") { o, id -> Seq.placeElem(o, id, "", "x", NONE, CAP) }
        assertLinear<Any>("reserveElem") { o, id -> Seq.reserveElem(o, id, NONE, CAP) { Any() } }
        assertLinear<MutableList<Int>>("reserveRowList") { o, id -> Seq.reserveRowList(o, id, NONE, CAP) }
        assertLinear<ByteArray>("reserveRowBytes") { o, id -> Seq.reserveRowBytes(o, id, 1, NONE, CAP) }
        assertLinear<ShortArray>("reserveRowShorts") { o, id -> Seq.reserveRowShorts(o, id, 1, NONE, CAP) }
        assertLinear<IntArray>("reserveRowInts") { o, id -> Seq.reserveRowInts(o, id, 1, NONE, CAP) }
        assertLinear<LongArray>("reserveRowLongs") { o, id -> Seq.reserveRowLongs(o, id, 1, NONE, CAP) }
        assertLinear<UByteArray>("reserveRowUBytes") { o, id -> Seq.reserveRowUBytes(o, id, 1, NONE, CAP) }
        assertLinear<UShortArray>("reserveRowUShorts") { o, id -> Seq.reserveRowUShorts(o, id, 1, NONE, CAP) }
        assertLinear<UIntArray>("reserveRowUInts") { o, id -> Seq.reserveRowUInts(o, id, 1, NONE, CAP) }
        assertLinear<ULongArray>("reserveRowULongs") { o, id -> Seq.reserveRowULongs(o, id, 1, NONE, CAP) }
        assertLinear<FloatArray>("reserveRowFloats") { o, id -> Seq.reserveRowFloats(o, id, 1, NONE, CAP) }
        assertLinear<DoubleArray>("reserveRowDoubles") { o, id -> Seq.reserveRowDoubles(o, id, 1, NONE, CAP) }
        assertLinear<BooleanArray>("reserveRowBooleans") { o, id -> Seq.reserveRowBooleans(o, id, 1, NONE, CAP) }
    }

    /** The measurement tells the two apart: growing by one slot each time fails it. */
    @Test
    fun growingByOneSlotIsDetected() {
        val ratio = ratio { n ->
            var a = IntArray(0)
            for (id in 0 until n) a = a.copyOf(id + 1)
        }
        assertTrue(ratio > 3.5, "quadratic growth measured as $ratio")
    }

    private companion object {
        const val N = 4096
        const val NONE = -1
        const val CAP = 1 shl 20
    }
}
