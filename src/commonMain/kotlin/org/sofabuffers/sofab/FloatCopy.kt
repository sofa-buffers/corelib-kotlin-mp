/*
 * SofaBuffers Kotlin Multiplatform — copying a float array to and from the wire.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

/**
 * Put the elements of [data] into [b] from [p] on, little-endian, every NaN as
 * [NAN_FP32] and every other element with its exact bits. The caller has checked that
 * they fit.
 *
 * Each target has its own loops, because what is cheap differs. Where it pays, elements
 * are copied unchecked and summed: a NaN operand always makes the sum a NaN, so one test
 * covers a whole block at one addition per element, where testing each element costs a
 * compare and a branch. Infinities of both signs sum to a NaN too; a block like that is
 * only looked at again.
 */
internal expect fun copyFloats(data: FloatArray, b: ByteArray, p: Int)

/** The `fp64` counterpart of the overload above, with [NAN_FP64]. */
internal expect fun copyFloats(data: DoubleArray, b: ByteArray, p: Int)

/**
 * Load [n] little-endian elements of [data] from [p] on into [dst] at [at]. The caller has
 * checked both ranges. A NaN stays a NaN, with whichever pattern the target gives it.
 */
internal expect fun loadFloats(data: ByteArray, p: Int, dst: FloatArray, at: Int, n: Int)

/** The `fp64` counterpart of the overload above. */
internal expect fun loadFloats(data: ByteArray, p: Int, dst: DoubleArray, at: Int, n: Int)

/**
 * Put the elements of [data] from [from] to its end into [b] from [at] on, testing each
 * one for a NaN.
 */
internal fun copyFloatsTested(data: FloatArray, from: Int, b: ByteArray, at: Int) {
    var p = at
    for (i in from until data.size) {
        leSetInt(b, p, canonicalBits(data[i]))
        p += 4
    }
}

/** The `fp64` counterpart of the overload above. */
internal fun copyFloatsTested(data: DoubleArray, from: Int, b: ByteArray, at: Int) {
    var p = at
    for (i in from until data.size) {
        leSetLong(b, p, canonicalBits(data[i]))
        p += 8
    }
}

/**
 * Put the canonical NaN over every NaN of the eight elements of [data] from [from],
 * already copied to [b] at [p], and return how many there were.
 */
internal fun overwriteNaNs(data: FloatArray, from: Int, b: ByteArray, p: Int): Int {
    var found = 0
    for (k in 0 until 8) {
        val v = data[from + k]
        if (v != v) {
            leSetInt(b, p + k * 4, NAN_FP32)
            found++
        }
    }
    return found
}

/** The `fp64` counterpart of the overload above. */
internal fun overwriteNaNs(data: DoubleArray, from: Int, b: ByteArray, p: Int): Int {
    var found = 0
    for (k in 0 until 8) {
        val v = data[from + k]
        if (v != v) {
            leSetLong(b, p + k * 8, NAN_FP64)
            found++
        }
    }
    return found
}
