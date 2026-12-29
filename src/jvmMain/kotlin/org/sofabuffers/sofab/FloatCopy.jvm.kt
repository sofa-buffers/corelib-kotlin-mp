/*
 * SofaBuffers Kotlin/JVM — copying a float array to the wire.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

/**
 * Longest array copied sixteen elements at a time. In a longer one steps of eight are
 * cheaper: the JIT compiles that loop to fewer instructions per element, but starting
 * it costs more.
 */
internal const val WIDE_STEP_MAX: Int = 127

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
    } else {
        copyByEight(data, b, p)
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
