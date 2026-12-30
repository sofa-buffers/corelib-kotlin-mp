/*
 * SofaBuffers Kotlin Multiplatform — the bulk offer for float arrays.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * A visitor that takes the offer ends up with the values a visitor that declines it
 * receives one at a time, at every chunking of the input.
 */
class BulkFloatArrayTest {

    /** Around the lengths from which a target copies in one go, and well past them. */
    private val lengths = intArrayOf(1, 2, 3, 5, 7, 8, 15, 16, 17, 63, 64, 65, 129, 1000)

    /** Declines the offer. */
    private class PerElement : Visitor {
        val values = mutableListOf<Any>()

        override fun fp32(id: Int, value: Float) {
            values.add(bits(value))
        }

        override fun fp64(id: Int, value: Double) {
            values.add(bits(value))
        }
    }

    /** Takes the offer with a destination [extra] elements longer than asked for. */
    private class Bulk(private val extra: Int = 0) : Visitor {
        val single = mutableListOf<Any>()
        val offers = mutableListOf<ArrayKind>()
        var f32 = FloatArray(0)
        var f64 = DoubleArray(0)
        var ended = -1

        override fun fp32(id: Int, value: Float) {
            single.add(value)
        }

        override fun fp64(id: Int, value: Double) {
            single.add(value)
        }

        override fun arrayBulk(id: Int, kind: ArrayKind, count: Int): Any {
            offers.add(kind)
            if (kind == ArrayKind.FP32) {
                f32 = FloatArray(count + extra)
                return f32
            }
            f64 = DoubleArray(count + extra)
            return f64
        }

        override fun arrayBulkEnd(id: Int, n: Int) {
            assertEquals(-1, ended, "one end per array")
            ended = n
        }
    }

    /** `-0.0`, both infinities, subnormals, extremes and NaNs among plain values. */
    private fun floats(n: Int): FloatArray {
        val special = intArrayOf(
            Int.MIN_VALUE, 0x7F80_0000, 0xFF80_0000.toInt(), 1, 0xFF7F_FFFF.toInt(), 0x7FC0_0000,
        )
        return FloatArray(n) { if (it % 3 == 1) Float.fromBits(special[it / 3 % 6]) else it * 1.5f - 7 }
    }

    private fun doubles(n: Int): DoubleArray {
        val special = doubleArrayOf(
            -0.0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MIN_VALUE, -Double.MAX_VALUE, Double.NaN,
        )
        return DoubleArray(n) { if (it % 3 == 1) special[it / 3 % 6] else it * 1.5 - 7 }
    }

    /** Feed [wire] in chunks at a changing offset, so the payload has every alignment. */
    private fun feed(input: IStream, wire: ByteArray, chunk: Int, v: Visitor): DecodeStatus {
        var last = DecodeStatus.INCOMPLETE
        var p = 0
        while (p < wire.size) {
            val n = minOf(chunk, wire.size - p)
            val window = ByteArray(n + 9)
            val off = p / chunk % 8
            wire.copyInto(window, off, p, p + n)
            last = input.feed(window, off, n, v)
            p += n
        }
        return last
    }

    private fun compare(wire: ByteArray, n: Int, kind: ArrayKind, got: (Bulk) -> List<Any>) {
        for (chunk in intArrayOf(1, 2, 3, 4, 5, 7, 8, 9, 64, 517, 1 shl 14)) {
            val what = "$n x $kind, chunks of $chunk"
            val one = PerElement()
            feed(IStream(), wire, chunk, one)
            val bulk = Bulk()
            assertEquals(DecodeStatus.COMPLETE, feed(IStream(), wire, chunk, bulk), what)
            assertEquals(n, one.values.size, what)
            assertEquals(one.values, got(bulk), what)
            assertEquals(n, bulk.ended, what)
            assertEquals(listOf(kind), bulk.offers, what)
            assertEquals(emptyList(), bulk.single, what)
        }
    }

    @Test
    fun anFp32FillMatchesPerElementDeliveryAtEveryChunkSize() {
        for (n in lengths) {
            val src = floats(n)
            val wire = encode(1 shl 13) { it.writeArrayFp32(1, src) }
            compare(wire, n, ArrayKind.FP32) { b -> b.f32.map { bits(it) } }
        }
    }

    @Test
    fun anFp64FillMatchesPerElementDeliveryAtEveryChunkSize() {
        for (n in lengths) {
            val src = doubles(n)
            val wire = encode(1 shl 14) { it.writeArrayFp64(1, src) }
            compare(wire, n, ArrayKind.FP64) { b -> b.f64.map { bits(it) } }
        }
    }

    @Test
    fun aCutMessageIsIncompleteAndCanBeContinued() {
        val src = floatArrayOf(1f, 2f, 3f, 4f, 5f)
        val wire = encode { it.writeArrayFp32(1, src) }
        for (cut in 3 until wire.size) {
            val bulk = Bulk()
            val input = IStream()
            assertEquals(DecodeStatus.INCOMPLETE, input.feed(wire, 0, cut, bulk), "cut $cut")
            assertEquals(-1, bulk.ended, "the array did not end")
            for (i in src.indices) {
                assertEquals(if (i < (cut - 3) / 4) src[i] else 0f, bulk.f32[i], "cut $cut")
            }
            assertEquals(DecodeStatus.COMPLETE, input.feed(wire, cut, wire.size - cut, bulk), "cut $cut")
            assertContentEquals(src, bulk.f32)
        }
    }

    @Test
    fun aLongerDestinationKeepsItsTail() {
        for (n in lengths) {
            val f32 = Bulk(3)
            IStream().feed(encode(1 shl 13) { it.writeArrayFp32(1, floats(n)) }, f32)
            assertEquals(n, f32.ended)
            assertContentEquals(FloatArray(3), f32.f32.copyOfRange(n, n + 3))
            val f64 = Bulk(3)
            IStream().feed(encode(1 shl 14) { it.writeArrayFp64(1, doubles(n)) }, f64)
            assertContentEquals(DoubleArray(3), f64.f64.copyOfRange(n, n + 3))
        }
    }

    @Test
    fun aTooShortDestinationIsRefusedForGood() {
        val f32 = encode(1024) { it.writeArrayFp32(1, floats(5)) }
        val f64 = encode(1024) { it.writeArrayFp64(1, doubles(100)) }
        for (wire in listOf(f32, f64)) {
            for (chunk in intArrayOf(1, wire.size)) {
                val bulk = Bulk(-1)
                val input = IStream()
                val e = assertFailsWith<SofabException> { feed(input, wire, chunk, bulk) }
                assertEquals(SofabError.ARGUMENT, e.error)
                val again = assertFailsWith<SofabException> { input.feed(ByteArray(0), bulk) }
                assertEquals(SofabError.ARGUMENT, again.error)
                assertEquals(emptyList(), bulk.single)
                assertEquals(-1, bulk.ended)
                input.reset()
                assertEquals(DecodeStatus.COMPLETE, input.feed(f32, Bulk()))
            }
        }
    }

    /** Any type but the matching one is declined, however long or short it is. */
    @Test
    fun anotherTypeIsDeclined() {
        val f32 = encode { it.writeArrayFp32(1, floatArrayOf(1f, 2f)) }
        val f64 = encode { it.writeArrayFp64(1, doubleArrayOf(1.0, 2.0)) }
        val none = listOf(null, LongArray(9), IntArray(1), "no array")
        for (dst in none + DoubleArray(1)) assertEquals(listOf<Any>(bits(1f), bits(2f)), declined(f32, dst))
        for (dst in none + FloatArray(1)) assertEquals(listOf<Any>(bits(1.0), bits(2.0)), declined(f64, dst))
    }

    private fun declined(wire: ByteArray, dst: Any?): List<Any> {
        val one = PerElement()
        val v = object : Visitor by one {
            override fun fp32Bits(id: Int, bits: Int) = one.fp32Bits(id, bits)
            override fun arrayBulk(id: Int, kind: ArrayKind, count: Int): Any? = dst
            override fun arrayBulkEnd(id: Int, n: Int) = throw AssertionError("nothing was taken in bulk")
        }
        IStream().feed(wire, v)
        return one.values
    }

    @Test
    fun anEmptyArrayAndAScalarAreNotOffered() {
        for (chunk in intArrayOf(1, 100)) {
            val bulk = Bulk()
            val wire = encode {
                it.writeArrayFp32(1, FloatArray(0))
                it.writeArrayFp64(2, DoubleArray(0))
                it.writeFp32(3, 1.5f)
                it.writeFp64(4, 2.5)
            }
            assertEquals(DecodeStatus.COMPLETE, feed(IStream(), wire, chunk, bulk))
            assertEquals(emptyList(), bulk.offers)
            assertEquals(listOf<Any>(1.5f, 2.5), bulk.single)
        }
    }

    @Test
    fun theFieldsAfterATakenArrayAreDeliveredAsUsual() {
        val wire = encode {
            it.writeArrayFp32(1, floatArrayOf(1f, 2f))
            it.writeFp32(2, 3f)
            it.writeFp64(3, 4.0)
        }
        for (chunk in intArrayOf(1, 3, 4, 100)) {
            val bulk = Bulk()
            assertEquals(DecodeStatus.COMPLETE, feed(IStream(), wire, chunk, bulk))
            assertContentEquals(floatArrayOf(1f, 2f), bulk.f32)
            assertEquals(listOf<Any>(3f, 4.0), bulk.single, "chunks of $chunk")
        }
    }

    private companion object {
        /** The bits of a value, one pattern for every NaN: a target may change its payload. */
        fun bits(v: Float): Int = v.toBits()

        fun bits(v: Double): Long = v.toBits()
    }
}
