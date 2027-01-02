/*
 * SofaBuffers Kotlin - Seq.rowsEqual: the default test of an array of arrays or blobs.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [Seq.rowsEqual] decides whether a field is written at all (MESSAGE_SPEC §2), so both
 * directions are pinned: equal contents in different objects, and any single difference.
 */
class SeqRowsEqualTest {

    private fun rows(vararg rows: IntArray): List<IntArray> = rows.toList()

    private fun same(a: List<IntArray>, b: List<IntArray>): Boolean =
        Seq.rowsEqual(a, b) { x, y -> x.contentEquals(y) }

    private val default = rows(intArrayOf(1, 2), intArrayOf(3), intArrayOf(4, 5))

    @Test
    fun comparesContentsNotIdentity() {
        assertTrue(same(rows(intArrayOf(1, 2), intArrayOf(3), intArrayOf(4, 5)), default))
        assertTrue(
            Seq.rowsEqual(listOf(byteArrayOf(1, 2), byteArrayOf()), listOf(byteArrayOf(1, 2), byteArrayOf())) { x, y ->
                x.contentEquals(y)
            },
        )
        assertTrue(Seq.rowsEqual(listOf(mutableListOf("a", "b")), listOf(listOf("a", "b"))) { x, y -> x == y })
    }

    @Test
    fun findsOneDifferenceWhicheverRowHoldsIt() {
        assertFalse(same(rows(intArrayOf(9, 2), intArrayOf(3), intArrayOf(4, 5)), default))
        assertFalse(same(rows(intArrayOf(1, 2), intArrayOf(9), intArrayOf(4, 5)), default))
        assertFalse(same(rows(intArrayOf(1, 2), intArrayOf(3), intArrayOf(4, 9)), default))
        assertFalse(same(rows(intArrayOf(1, 2), intArrayOf(3), intArrayOf(4)), default))
        assertFalse(same(rows(intArrayOf(3), intArrayOf(1, 2), intArrayOf(4, 5)), default))
    }

    @Test
    fun tellsNoRowFromOneEmptyRow() {
        assertTrue(same(rows(), rows()))
        assertFalse(same(rows(intArrayOf()), rows()))
        assertFalse(same(rows(), rows(intArrayOf())))
    }

    @Test
    fun leavesTheElementRuleToTheComparison() {
        val zero = listOf(floatArrayOf(0.0f))
        assertFalse(Seq.rowsEqual(listOf(floatArrayOf(-0.0f)), zero) { x, y -> x.contentEquals(y) })
        assertTrue(Seq.rowsEqual(listOf(floatArrayOf(0.0f)), zero) { x, y -> x.contentEquals(y) })
    }

    @Test
    fun nests() {
        val def = listOf(rows(intArrayOf(1), intArrayOf(2)), rows(intArrayOf(3)))
        assertTrue(Seq.rowsEqual(listOf(rows(intArrayOf(1), intArrayOf(2)), rows(intArrayOf(3))), def) { x, y -> same(x, y) })
        assertFalse(Seq.rowsEqual(listOf(rows(intArrayOf(1), intArrayOf(2)), rows(intArrayOf(4))), def) { x, y -> same(x, y) })
    }

    @Test
    fun callsTheComparisonOnlyAsOftenAsItMust() {
        var calls = 0
        assertFalse(Seq.rowsEqual(listOf(1, 2), listOf(1, 2, 3)) { x, y -> calls++; x == y })
        assertEquals(0, calls)
        assertFalse(Seq.rowsEqual(listOf(1, 9, 3), listOf(1, 2, 3)) { x, y -> calls++; x == y })
        assertEquals(2, calls)
    }
}
