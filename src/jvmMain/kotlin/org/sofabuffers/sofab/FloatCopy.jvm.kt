/*
 * SofaBuffers Kotlin/JVM — copying a float array to and from the wire.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Longest array copied sixteen elements at a time. In a longer one steps of eight are
 * cheaper: the JIT compiles that loop to fewer instructions per element, but starting
 * it costs more.
 */
internal const val WIDE_STEP_MAX: Int = 127

/** Elements from which copying an `fp32` array in one go is cheaper. */
internal const val STORE_COPY_MIN: Int = 256

/** Elements [copyAtOnce] tests at a time: a NaN costs a second look at its own block only. */
private const val NAN_BLOCK = 256

/** The sign bits of the two `fp32` values in an eight-byte word. */
private const val FP32_SIGNS = 0x8000_0000_8000_0000uL

/**
 * Blocks at every length from four on. The last block of an array moves back to end with
 * it instead of leaving a rest: a second loop for a few elements costs more than copying
 * some of them twice.
 *
 * `inline`, down to the loop with steps of sixteen, because in a short array the calls
 * would cost as much as the copying.
 */
@Suppress("NOTHING_TO_INLINE")
internal actual inline fun copyFloats(data: FloatArray, b: ByteArray, p: Int) {
    val n = data.size
    if (n < 4) {
        copyFloatsTested(data, 0, b, p)
    } else if (n <= 8) {
        // The first four and the last four, overlapping where there are fewer than eight.
        val sum = copyFour(data, 0, b, p) + copyFour(data, n - 4, b, p + (n - 4) * 4)
        if (sum != sum) {
            copyFloatsTested(data, 0, b, p)
        }
    } else if (n <= 16) {
        // The first eight and the last eight.
        val i = n - 8
        val at = p + i * 4
        val sum = (copyFour(data, 0, b, p) + copyFour(data, 4, b, p + 16)) +
            (copyFour(data, i, b, at) + copyFour(data, i + 4, b, at + 16))
        if (sum != sum) {
            copyFloatsTested(data, 0, b, p)
        }
    } else if (n <= WIDE_STEP_MAX) {
        copyBySixteen(data, b, p)
    } else if (n < STORE_COPY_MIN) {
        copyByEight(data, b, p)
    } else {
        copyAtOnce(data, b, p)
    }
}

@Suppress("NOTHING_TO_INLINE")
internal actual inline fun copyFloats(data: DoubleArray, b: ByteArray, p: Int) {
    val n = data.size
    if (n < 4) {
        copyFloatsTested(data, 0, b, p)
    } else if (n <= 8) {
        // The first four and the last four, overlapping where there are fewer than eight.
        val sum = copyFour(data, 0, b, p) + copyFour(data, n - 4, b, p + (n - 4) * 8)
        if (sum != sum) {
            copyFloatsTested(data, 0, b, p)
        }
    } else if (n <= 16) {
        // The first eight and the last eight.
        val i = n - 8
        val at = p + i * 8
        val sum = (copyFour(data, 0, b, p) + copyFour(data, 4, b, p + 32)) +
            (copyFour(data, i, b, at) + copyFour(data, i + 4, b, at + 32))
        if (sum != sum) {
            copyFloatsTested(data, 0, b, p)
        }
    } else if (n <= WIDE_STEP_MAX) {
        copyBySixteen(data, b, p)
    } else {
        copyByEight(data, b, p)
    }
}

/**
 * Copy [data], of sixteen elements or more, sixteen at a time. Once most of a step is
 * NaN, a test per element is the cheaper way for what follows.
 */
@Suppress("NOTHING_TO_INLINE")
internal inline fun copyBySixteen(data: FloatArray, b: ByteArray, at: Int) {
    val last = data.size - 16
    var i = 0
    var p = at
    while (i < data.size) {
        if (i > last) {
            p -= (i - last) * 4
            i = last
        }
        val sum = (copyFour(data, i, b, p) + copyFour(data, i + 4, b, p + 16)) +
            (copyFour(data, i + 8, b, p + 32) + copyFour(data, i + 12, b, p + 48))
        if (sum != sum && overwriteNaNs(data, i, b, p) + overwriteNaNs(data, i + 8, b, p + 32) > 8) {
            copyFloatsTested(data, i + 16, b, p + 64)
            return
        }
        i += 16
        p += 64
    }
}

/** The `fp64` counterpart of the overload above. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun copyBySixteen(data: DoubleArray, b: ByteArray, at: Int) {
    val last = data.size - 16
    var i = 0
    var p = at
    while (i < data.size) {
        if (i > last) {
            p -= (i - last) * 8
            i = last
        }
        val sum = (copyFour(data, i, b, p) + copyFour(data, i + 4, b, p + 32)) +
            (copyFour(data, i + 8, b, p + 64) + copyFour(data, i + 12, b, p + 96))
        if (sum != sum && overwriteNaNs(data, i, b, p) + overwriteNaNs(data, i + 8, b, p + 64) > 8) {
            copyFloatsTested(data, i + 16, b, p + 128)
            return
        }
        i += 16
        p += 128
    }
}

/** [copyBySixteen] with steps of eight, for an array of at least that many elements. */
internal fun copyByEight(data: FloatArray, b: ByteArray, at: Int) {
    val last = data.size - 8
    var i = 0
    var p = at
    while (i < data.size) {
        if (i > last) {
            p -= (i - last) * 4
            i = last
        }
        val sum = copyFour(data, i, b, p) + copyFour(data, i + 4, b, p + 16)
        if (sum != sum && overwriteNaNs(data, i, b, p) > 4) {
            copyFloatsTested(data, i + 8, b, p + 32)
            return
        }
        i += 8
        p += 32
    }
}

/** The `fp64` counterpart of the overload above. */
internal fun copyByEight(data: DoubleArray, b: ByteArray, at: Int) {
    val last = data.size - 8
    var i = 0
    var p = at
    while (i < data.size) {
        if (i > last) {
            p -= (i - last) * 8
            i = last
        }
        val sum = copyFour(data, i, b, p) + copyFour(data, i + 4, b, p + 32)
        if (sum != sum && overwriteNaNs(data, i, b, p) > 4) {
            copyFloatsTested(data, i + 8, b, p + 64)
            return
        }
        i += 8
        p += 64
    }
}

/**
 * Copy a long array in one go, then test the copy block by block and overwrite only the
 * NaN elements. For `fp64` this is not cheaper than [copyByEight].
 *
 * A buffer view is the only way the JVM offers to copy a `float[]` into a `byte[]` in one
 * go. It holds no payload and costs the same for every length.
 */
internal fun copyAtOnce(data: FloatArray, b: ByteArray, p: Int) {
    val n = data.size
    ByteBuffer.wrap(b, p, n * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(data, 0, n)
    var i = 0
    while (i < n) {
        val to = minOf(i + NAN_BLOCK, n)
        if (anyNaN(b, p + i * 4, to - i)) {
            for (k in i until to) {
                if (data[k].isNaN()) {
                    leSetInt(b, p + k * 4, NAN_FP32)
                }
            }
        }
        i = to
    }
}

/**
 * Whether one of the [n] `fp32` values stored at [p] is a NaN.
 *
 * A NaN is a pattern above the one of infinity once the sign is cleared, so adding
 * `0x007FFFFF` carries into the sign bit for a NaN and for nothing else. Two elements are
 * tested at a time, and the results are collected without an early exit, which lets the
 * JIT vectorize the loop.
 */
private fun anyNaN(b: ByteArray, p: Int, n: Int): Boolean {
    // An odd last element is in no word; the zero high half stays below the bit.
    var seen = if ((n and 1) == 0) {
        0L
    } else {
        (leGetInt(b, p + (n - 1) * 4) and 0x7FFF_FFFF).toLong() + 0x007F_FFFFL
    }
    for (i in 0 until (n shr 1)) {
        seen = seen or ((leGetLong(b, p + i * 8) and FP32_SIGNS.inv().toLong()) + 0x007F_FFFF_007F_FFFFL)
    }
    return (seen and FP32_SIGNS.toLong()) != 0L
}

/** Copy four elements as they are and return their sum, a NaN if one of them is. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun copyFour(data: FloatArray, i: Int, b: ByteArray, p: Int): Float {
    val v0 = data[i]
    val v1 = data[i + 1]
    val v2 = data[i + 2]
    val v3 = data[i + 3]
    leSetInt(b, p, v0.toRawBits())
    leSetInt(b, p + 4, v1.toRawBits())
    leSetInt(b, p + 8, v2.toRawBits())
    leSetInt(b, p + 12, v3.toRawBits())
    return (v0 + v1) + (v2 + v3)
}

/** The `fp64` counterpart of the overload above. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun copyFour(data: DoubleArray, i: Int, b: ByteArray, p: Int): Double {
    val v0 = data[i]
    val v1 = data[i + 1]
    val v2 = data[i + 2]
    val v3 = data[i + 3]
    leSetLong(b, p, v0.toRawBits())
    leSetLong(b, p + 8, v1.toRawBits())
    leSetLong(b, p + 16, v2.toRawBits())
    leSetLong(b, p + 24, v3.toRawBits())
    return (v0 + v1) + (v2 + v3)
}

/** Elements from which one block copy is cheaper than a load per element. */
private const val LOAD_COPY_MIN = 64

/**
 * A buffer view is the only way the JVM offers to copy a `byte[]` into a `float[]` in one
 * go. It holds no payload and costs the same for every length.
 */
internal actual fun loadFloats(data: ByteArray, p: Int, dst: FloatArray, at: Int, n: Int) {
    if (n >= LOAD_COPY_MIN) {
        ByteBuffer.wrap(data, p, n * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(dst, at, n)
        return
    }
    for (i in 0 until n) {
        dst[at + i] = Float.fromBits(leGetInt(data, p + i * 4))
    }
}

internal actual fun loadFloats(data: ByteArray, p: Int, dst: DoubleArray, at: Int, n: Int) {
    if (n >= LOAD_COPY_MIN) {
        ByteBuffer.wrap(data, p, n * 8).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().get(dst, at, n)
        return
    }
    for (i in 0 until n) {
        dst[at + i] = Double.fromBits(leGetLong(data, p + i * 8))
    }
}
