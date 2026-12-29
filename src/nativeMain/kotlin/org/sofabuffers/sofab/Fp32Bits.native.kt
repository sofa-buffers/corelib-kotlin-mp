/*
 * SofaBuffers Kotlin/Native — the raw-bits view of an fp32 array.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

/** A `Float` and its bits convert for free here: no view is needed. */
internal actual fun fp32BitsView(a: FloatArray): IntArray? = null

/** Never: the second pass is not vectorized here. */
internal actual const val NAN_SEARCH_MIN: Int = Int.MAX_VALUE
