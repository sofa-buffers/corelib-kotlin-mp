/*
 * SofaBuffers Kotlin/JS — copying a float array to the wire.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

// Element by element: summing blocks saves nothing here, at any length.

/** Reached by nothing on this target, where a [FloatArray] has a raw-bits view. */
internal actual fun copyFloats(data: FloatArray, b: ByteArray, p: Int) = copyFloatsTested(data, 0, b, p)

/** `inline`, because in a short array the extra calls are a noticeable part of the cost. */
@Suppress("NOTHING_TO_INLINE")
internal actual inline fun copyFloats(data: DoubleArray, b: ByteArray, p: Int) {
    var at = p
    for (v in data) {
        leSetLong(b, at, canonicalBits(v))
        at += 8
    }
}
