/*
 * SofaBuffers Kotlin Multiplatform — the bits of an fp32 array.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

/**
 * An [IntArray] over the SAME storage as [a], one IEEE-754 binary32 bit pattern
 * per element, or `null` where a target cannot alias the two.
 *
 * On Kotlin/JS every float VALUE is a double, so getting at an element's binary32
 * bits through one is a conversion in each direction. There a [FloatArray] is a
 * `Float32Array`, so an `Int32Array` over its buffer reads and writes the patterns
 * without ever forming a value: that is this view. Kotlin/JVM and Kotlin/Native
 * reinterpret a `Float` for free, so they need no view and answer `null`.
 */
internal expect fun fp32BitsView(a: FloatArray): IntArray?
