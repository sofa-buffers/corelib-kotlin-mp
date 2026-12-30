/*
 * SofaBuffers Kotlin/Native — copying a float array to and from the wire.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

/**
 * Blocks of eight at every length: the first one already pays off here. The loops are in
 * this order, with the short array after the blocks, because Kotlin/Native compiles the
 * block loop to about 10% more instructions when a length test stands before it.
 */
internal actual fun copyFloats(data: FloatArray, b: ByteArray, p: Int) {
    val n = data.size
    var i = 0
    var at = p
    while (i <= n - 8) {
        val v0 = data[i]
        val v1 = data[i + 1]
        val v2 = data[i + 2]
        val v3 = data[i + 3]
        val v4 = data[i + 4]
        val v5 = data[i + 5]
        val v6 = data[i + 6]
        val v7 = data[i + 7]
        leSetInt(b, at, v0.toRawBits())
        leSetInt(b, at + 4, v1.toRawBits())
        leSetInt(b, at + 8, v2.toRawBits())
        leSetInt(b, at + 12, v3.toRawBits())
        leSetInt(b, at + 16, v4.toRawBits())
        leSetInt(b, at + 20, v5.toRawBits())
        leSetInt(b, at + 24, v6.toRawBits())
        leSetInt(b, at + 28, v7.toRawBits())
        val sum = ((v0 + v1) + (v2 + v3)) + ((v4 + v5) + (v6 + v7))
        // Once most of a block is NaN, a test per element is the cheaper way.
        if (sum != sum && overwriteNaNs(data, i, b, at) > 4) {
            copyFloatsTested(data, i + 8, b, at + 32)
            return
        }
        i += 8
        at += 32
    }
    if (n < 8) {
        // Iterating an array spares the bounds checks that an index costs here.
        for (v in data) {
            leSetInt(b, at, canonicalBits(v))
            at += 4
        }
        return
    }
    while (i < n) {
        leSetInt(b, at, canonicalBits(data[i]))
        i++
        at += 4
    }
}

internal actual fun copyFloats(data: DoubleArray, b: ByteArray, p: Int) {
    val n = data.size
    var i = 0
    var at = p
    while (i <= n - 8) {
        val v0 = data[i]
        val v1 = data[i + 1]
        val v2 = data[i + 2]
        val v3 = data[i + 3]
        val v4 = data[i + 4]
        val v5 = data[i + 5]
        val v6 = data[i + 6]
        val v7 = data[i + 7]
        leSetLong(b, at, v0.toRawBits())
        leSetLong(b, at + 8, v1.toRawBits())
        leSetLong(b, at + 16, v2.toRawBits())
        leSetLong(b, at + 24, v3.toRawBits())
        leSetLong(b, at + 32, v4.toRawBits())
        leSetLong(b, at + 40, v5.toRawBits())
        leSetLong(b, at + 48, v6.toRawBits())
        leSetLong(b, at + 56, v7.toRawBits())
        val sum = ((v0 + v1) + (v2 + v3)) + ((v4 + v5) + (v6 + v7))
        // Once most of a block is NaN, a test per element is the cheaper way.
        if (sum != sum && overwriteNaNs(data, i, b, at) > 4) {
            copyFloatsTested(data, i + 8, b, at + 64)
            return
        }
        i += 8
        at += 64
    }
    if (n < 8) {
        // Iterating an array spares the bounds checks that an index costs here.
        for (v in data) {
            leSetLong(b, at, canonicalBits(v))
            at += 8
        }
        return
    }
    while (i < n) {
        leSetLong(b, at, canonicalBits(data[i]))
        i++
        at += 8
    }
}

internal actual fun loadFloats(data: ByteArray, p: Int, dst: FloatArray, at: Int, n: Int) {
    for (i in 0 until n) {
        dst[at + i] = Float.fromBits(leGetInt(data, p + i * 4))
    }
}

internal actual fun loadFloats(data: ByteArray, p: Int, dst: DoubleArray, at: Int, n: Int) {
    for (i in 0 until n) {
        dst[at + i] = Double.fromBits(leGetLong(data, p + i * 8))
    }
}
