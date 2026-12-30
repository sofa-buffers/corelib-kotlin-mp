/*
 * SofaBuffers Kotlin/JS — copying a float array to and from the wire.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Float32Array
import org.khronos.webgl.Float64Array
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint16Array

/** Reached by nothing on this target, where a [FloatArray] has a view of its bits ([fp32BitsView]). */
internal actual fun copyFloats(data: FloatArray, b: ByteArray, p: Int) = copyFloatsTested(data, 0, b, p)

/**
 * The bytes in one go, then the canonical NaN over every NaN. An element's bits would
 * otherwise go through a [Long], which is emulated here and far slower.
 */
internal actual fun copyFloats(data: DoubleArray, b: ByteArray, p: Int) {
    if (!LITTLE_ENDIAN) {
        copyFloatsTested(data, 0, b, p)
        return
    }
    val a = data.unsafeCast<Float64Array>()
    b.unsafeCast<Int8Array>().set(Int8Array(a.buffer, a.byteOffset, a.byteLength), p)
    for (i in data.indices) {
        val v = data[i]
        if (v != v) {
            leSetLong(b, p + i * 8, NAN_FP64)
        }
    }
}

/** Whether typed arrays keep their elements in the byte order of the wire here. */
private val LITTLE_ENDIAN: Boolean = Int8Array(Uint16Array(arrayOf<Short>(1)).buffer).asDynamic()[0] == 1

/** Bytes from which copying them in one call is cheaper than one by one. */
private const val SET_MIN = 64

internal actual fun loadFloats(data: ByteArray, p: Int, dst: FloatArray, at: Int, n: Int) {
    if (LITTLE_ENDIAN) {
        val a = dst.unsafeCast<Float32Array>()
        loadBytes(data, p, a.buffer, a.byteOffset + at * 4, n * 4)
        return
    }
    for (i in 0 until n) {
        dst[at + i] = Float.fromBits(leGetInt(data, p + i * 4))
    }
}

internal actual fun loadFloats(data: ByteArray, p: Int, dst: DoubleArray, at: Int, n: Int) {
    if (LITTLE_ENDIAN) {
        val a = dst.unsafeCast<Float64Array>()
        loadBytes(data, p, a.buffer, a.byteOffset + at * 8, n * 8)
        return
    }
    for (i in 0 until n) {
        dst[at + i] = Double.fromBits(leGetLong(data, p + i * 8))
    }
}

/** Copy [n] bytes of [data] from [p] on to [offset] in the storage of a float array. */
private fun loadBytes(data: ByteArray, p: Int, storage: ArrayBuffer, offset: Int, n: Int) {
    val to = Int8Array(storage, offset, n)
    if (n >= SET_MIN) {
        to.set(data.unsafeCast<Int8Array>().subarray(p, p + n))
        return
    }
    val bytes = to.unsafeCast<ByteArray>()
    for (i in 0 until n) {
        bytes[i] = data[p + i]
    }
}
