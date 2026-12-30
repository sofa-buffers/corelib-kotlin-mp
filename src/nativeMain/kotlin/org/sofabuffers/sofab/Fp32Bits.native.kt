/*
 * SofaBuffers Kotlin/Native — the bits of an fp32 array.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

/** A `Float` and its bits convert for free here: no view is needed. */
internal actual fun fp32BitsView(a: FloatArray): IntArray? = null
