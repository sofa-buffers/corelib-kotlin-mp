/*
 * SofaBuffers Kotlin/JVM — the raw-bits view of an fp32 array.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

/** A `Float` and its bits convert for free here: no view is needed. */
internal actual fun fp32BitsView(a: FloatArray): IntArray? = null

/** Below this, starting a second loop costs more than a test per element. */
internal actual const val NAN_SEARCH_MIN: Int = 16
