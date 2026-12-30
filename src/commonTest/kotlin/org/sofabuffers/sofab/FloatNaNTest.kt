/*
 * SofaBuffers Kotlin Multiplatform — floats on the wire (CORELIB_PLAN §4.6, §6.5).
 *
 * The JSON test vectors cannot represent NaN, so this is the implementation-level
 * suite §6.5 requires. A NaN has one encoding: whatever its sign, kind or payload,
 * every writer puts 0x7FC00000 (fp32) or 0x7FF8000000000000 (fp64) on the wire, at
 * a scalar and at an array element. Every other value keeps its exact bits, also
 * next to a NaN. The decoder accepts every NaN pattern and delivers a NaN.
 *
 * Expected bytes are spelled out here rather than taken from the library's own
 * constants, and the same assertions run on every target: Kotlin/JS has no 32-bit
 * float value type, and its engine is free to change the bits of a NaN.
 *
 * SPDX-License-Identifier: MIT
 */
package org.sofabuffers.sofab

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails

class FloatNaNTest {

    private val nan32 = intArrayOf(
        0x7FC0_0000, // the canonical one
        0x7FC0_0001, // quiet, with a payload
        0x7FFF_FFFF, // quiet, every payload bit
        0x7F80_0001, // signaling, lowest payload bit
        0x7FA0_0000, // signaling, highest payload bit
        0xFFC0_0000.toInt(), // negative quiet: 0.0 / 0.0 on x86
        0xFF80_0001.toInt(), // negative signaling
        0xFFFF_FFFF.toInt(), // negative, every payload bit
    )

    private val nan64 = longArrayOf(
        0x7FF8_0000_0000_0000L, // the canonical one
        0x7FF8_0000_0000_0001L, // quiet, with a payload
        0x7FFF_FFFF_FFFF_FFFFL, // quiet, every payload bit
        0x7FF0_0000_0000_0001L, // signaling, payload in the low word only
        0x7FF0_0001_0000_0000L, // signaling, payload in the high word only
        0x7FF7_FFFF_FFFF_FFFFL, // signaling, every payload bit
        0xFFF8_0000_0000_0000uL.toLong(), // negative quiet: 0.0 / 0.0 on x86
        0xFFF0_0000_0000_0001uL.toLong(), // negative signaling, low word only
        0xFFF0_0001_0000_0000uL.toLong(), // negative signaling, high word only
        0xFFFF_FFFF_FFFF_FFFFuL.toLong(), // negative, every payload bit
    )

    /** Values whose bits must come through untouched. */
    private val exact32 = intArrayOf(
        0x0000_0000, // +0
        0x8000_0000.toInt(), // -0
        0x7F80_0000, // +inf
        0xFF80_0000.toInt(), // -inf
        0x0000_0001, // smallest subnormal
        0x807F_FFFF.toInt(), // largest negative subnormal
        0x7F7F_FFFF, // largest finite value
        0xFF7F_FFFF.toInt(), // and its negative
        0x3FC0_0000, // 1.5
    )

    private val exact64 = longArrayOf(
        0x0000_0000_0000_0000L, // +0
        Long.MIN_VALUE, // -0
        0x7FF0_0000_0000_0000L, // +inf
        0xFFF0_0000_0000_0000uL.toLong(), // -inf
        0x0000_0000_0000_0001L, // smallest subnormal
        0x800F_FFFF_FFFF_FFFFuL.toLong(), // largest negative subnormal
        0x7FEF_FFFF_FFFF_FFFFL, // largest finite value
        0xFFEF_FFFF_FFFF_FFFFuL.toLong(), // and its negative
        0x3FF8_0000_0000_0000L, // 1.5
    )

    /**
     * The array writers work in blocks of four, eight or sixteen elements, with other
     * loops for some lengths than for others: every length up to the first one above a
     * block of sixteen, those around two such blocks, and around the length of 128 from
     * which the JVM uses smaller ones again.
     */
    private val arrayLengths = (1..18) + listOf(31, 32, 33, 64, 71, 127, 128, 135)

    /**
     * Where the array tests put their NaN, -1 for nowhere: every position of a short
     * array, and in a long one every eleventh, which meets the places of a block in
     * turn, and the last.
     */
    private fun nanPositions(n: Int): List<Int> =
        if (n <= 18) (-1 until n).toList() else (-1 until n step 11) + (n - 1)

    private val canonical32 = "0000c07f"
    private val canonical64 = "000000000000f87f"

    /**
     * What [block] writes must be [expected]: with room to spare, into a buffer of
     * exactly the right size, and streamed through buffers smaller than one value,
     * down to the smallest one allowed.
     */
    private fun assertWrites(expected: String, what: String, block: (OStream) -> Unit) {
        assertEquals(expected, hex(encode(2048, block)), what)
        assertEquals(expected, hex(encode(expected.length / 2, block)), "$what, exact buffer")
        for (room in intArrayOf(Sofab.MIN_OUTPUT_BUFFER, 2, 3, 7, 11)) {
            assertEquals(expected, hex(encodeStreaming(room, block = block)), "$what, $room-byte buffer")
        }
    }

    /** The array count [n], below 2^14, as the varint it is on the wire. */
    private fun count(n: Int): String =
        hex(if (n < 128) byteArrayOf(n.toByte()) else byteArrayOf((n and 127 or 128).toByte(), (n shr 7).toByte()))

    /** A [FloatArray] holding [bits] as they are, where the target can do that. */
    private fun floats(bits: IntArray): FloatArray {
        val a = FloatArray(bits.size)
        val view = Seq.fp32BitsView(a)
        for (i in bits.indices) Seq.putFp32Bits(a, view, i, bits[i])
        return a
    }

    private fun doubles(bits: LongArray): DoubleArray = DoubleArray(bits.size) { Double.fromBits(bits[it]) }

    // --- encode --------------------------------------------------------------

    @Test
    fun everyFp32ScalarWriterWritesTheCanonicalNaN() {
        for (bits in nan32 + exact32) {
            val payload = if (bits in nan32) canonical32 else hex(le32(bits))
            val value = Float.fromBits(bits)
            val what = "fp32 ${bits.toUInt().toString(16)}"
            // A one-byte header is written with the payload in one store, a wide one
            // separately from it.
            for ((id, header) in listOf(1 to "0a", 1000 to "c23e")) {
                val expected = header + "20" + payload
                assertWrites(expected, "$what value") { it.writeFp32(id, value) }
                assertWrites(expected, "$what bits") { it.writeFp32Bits(id, bits) }
                assertWrites(expected, "$what value, no kept bits") { it.writeFp32(id, value, null) }
                assertWrites(expected, "$what value, kept bits") { it.writeFp32(id, value, bits) }
                assertWrites(expected, "$what fixlen") {
                    it.writeFixlen(id, le32(bits), 0, 4, FixlenType.FP32)
                }
            }
        }
    }

    @Test
    fun everyFp64ScalarWriterWritesTheCanonicalNaN() {
        for (bits in nan64 + exact64) {
            val payload = if (bits in nan64) canonical64 else hex(le64(bits))
            val value = Double.fromBits(bits)
            val what = "fp64 ${bits.toULong().toString(16)}"
            for ((id, header) in listOf(1 to "0a", 1000 to "c23e")) {
                val expected = header + "41" + payload
                assertWrites(expected, "$what value") { it.writeFp64(id, value) }
                assertWrites(expected, "$what fixlen") {
                    it.writeFixlen(id, le64(bits), 0, 8, FixlenType.FP64)
                }
            }
        }
    }

    @Test
    fun aNaNAtAnyFp32ArrayPositionLeavesItsNeighboursAlone() {
        // The neighbours include infinities of both signs, whose sum is a NaN, so the
        // arrays without a NaN matter as much.
        var next = 0
        for (n in arrayLengths) {
            for (at in nanPositions(n)) {
                val bits = IntArray(n) { exact32[it % exact32.size] }
                if (at >= 0) bits[at] = nan32[next++ % nan32.size]
                val expected = "0d" + count(n) + "20" +
                    bits.withIndex().joinToString("") { (i, b) -> if (i == at) canonical32 else hex(le32(b)) }
                val what = "n=$n at=$at"
                assertWrites(expected, what) { it.writeArrayFp32(1, floats(bits)) }
                assertWrites(expected, "$what bits") { it.writeArrayFp32Bits(1, bits) }
            }
        }
    }

    @Test
    fun aNaNAtAnyFp64ArrayPositionLeavesItsNeighboursAlone() {
        var next = 0
        for (n in arrayLengths) {
            for (at in nanPositions(n)) {
                val bits = LongArray(n) { exact64[it % exact64.size] }
                if (at >= 0) bits[at] = nan64[next++ % nan64.size]
                val expected = "0d" + count(n) + "41" +
                    bits.withIndex().joinToString("") { (i, b) -> if (i == at) canonical64 else hex(le64(b)) }
                assertWrites(expected, "n=$n at=$at") { it.writeArrayFp64(1, doubles(bits)) }
            }
        }
    }

    @Test
    fun aVeryLongArrayIsCanonicalAroundEveryBlockBorder() {
        // From 256 elements on the JVM copies an fp32 array at once and tests it in
        // blocks of 256.
        for (n in listOf(255, 256, 257, 511, 512, 513, 700)) {
            for (at in listOf(-1, 0, 1, 254, 255, 256, 257, 511, 512, n - 2, n - 1)) {
                val nans = if (at < 0) emptySet() else setOf(at, n - 1)
                val f32 = IntArray(n) { if (it in nans) nan32[(at + it) % nan32.size] else exact32[it % exact32.size] }
                val f64 = LongArray(n) { if (it in nans) nan64[(at + it) % nan64.size] else exact64[it % exact64.size] }
                val expected32 = "0d" + count(n) + "20" +
                    f32.joinToString("") { if (it in nan32) canonical32 else hex(le32(it)) }
                val expected64 = "0d" + count(n) + "41" +
                    f64.joinToString("") { if (it in nan64) canonical64 else hex(le64(it)) }
                val what = "n=$n at=$at"
                assertEquals(expected32, hex(encode(expected32.length / 2) { it.writeArrayFp32(1, floats(f32)) }), what)
                assertEquals(expected64, hex(encode(expected64.length / 2) { it.writeArrayFp64(1, doubles(f64)) }), what)
            }
        }
    }

    @Test
    fun aBlockWithSeveralNaNsLeavesTheRestOfALongArrayAlone() {
        // From one NaN in a block up to a block of nothing else, with a single one near
        // the end of the array: the writers may change method in between. The block is the
        // first, the second or the last, which may overlap the one before it.
        for (n in listOf(13, 45, 83, 147)) {
            for (start in listOf(0, 16, n - 16)) {
                for (dense in listOf(1, 4, 5, 8, 9, 16)) {
                    val nans = (start until start + dense).toSet() + (n - 2)
                    val f32 = IntArray(n) { if (it in nans) nan32[it % nan32.size] else exact32[it % exact32.size] }
                    val f64 = LongArray(n) { if (it in nans) nan64[it % nan64.size] else exact64[it % exact64.size] }
                    val expected32 = "0d" + count(n) + "20" +
                        f32.joinToString("") { if (it in nan32) canonical32 else hex(le32(it)) }
                    val expected64 = "0d" + count(n) + "41" +
                        f64.joinToString("") { if (it in nan64) canonical64 else hex(le64(it)) }
                    val what = "n=$n, $dense from $start"
                    assertWrites(expected32, "fp32, $what") { it.writeArrayFp32(1, floats(f32)) }
                    assertWrites(expected32, "fp32 bits, $what") { it.writeArrayFp32Bits(1, f32) }
                    assertWrites(expected64, "fp64, $what") { it.writeArrayFp64(1, doubles(f64)) }
                }
            }
        }
    }

    @Test
    fun arraysOfNothingButNaNsAreCanonicalThroughout() {
        assertWrites("0d0820" + canonical32.repeat(8), "fp32") { it.writeArrayFp32(1, floats(nan32)) }
        assertWrites("0d0820" + canonical32.repeat(8), "fp32 bits") { it.writeArrayFp32Bits(1, nan32) }
        assertWrites("0d0a41" + canonical64.repeat(10), "fp64") { it.writeArrayFp64(1, doubles(nan64)) }
    }

    @Test
    fun theLanguagesOwnNaNsAreCanonicalToo() {
        val zero = 0.0
        val zeroF = 0f
        for (v in floatArrayOf(Float.NaN, -Float.NaN, zeroF / zeroF)) {
            assertWrites("0a20$canonical32", "fp32") { it.writeFp32(1, v) }
            assertWrites("0d0120$canonical32", "fp32 array") { it.writeArrayFp32(1, floatArrayOf(v)) }
        }
        for (v in doubleArrayOf(Double.NaN, -Double.NaN, zero / zero)) {
            assertWrites("0a41$canonical64", "fp64") { it.writeFp64(1, v) }
            assertWrites("0d0141$canonical64", "fp64 array") { it.writeArrayFp64(1, doubleArrayOf(v)) }
        }
    }

    @Test
    fun theFixlenWriterTouchesOnlyFloatPayloads() {
        // A window in the middle of an array, which itself stays as it was.
        val data = unhex("aabb") + le32(0x7F80_0001) + unhex("ccdd")
        val before = data.copyOf()
        assertWrites("0a20$canonical32", "window") { it.writeFixlen(1, data, 2, 4, FixlenType.FP32) }
        assertContentEquals(before, data)
        // The same bytes as a blob, or at a length that is no float of that kind,
        // are not a NaN.
        assertWrites("0a230100807f", "blob") { it.writeFixlen(1, data, 2, 4, FixlenType.BLOB) }
        assertWrites("0a210100807f", "fp64 of four bytes") { it.writeFixlen(1, data, 2, 4, FixlenType.FP64) }
        // A window past the end is refused on every target, floats included.
        for (type in listOf(FixlenType.FP32, FixlenType.BLOB)) {
            assertFails { encode { it.writeFixlen(1, data, 6, 4, type) } }
            assertFails { encode { it.writeFixlen(1, data, -1, 4, type) } }
        }
        assertFails { encode { it.writeFixlen(1, data, 1, 8, FixlenType.FP64) } }
    }

    // --- decode --------------------------------------------------------------

    /** Collects what the decoder delivers, through the raw or the value hook. */
    private class RawHook : Visitor {
        val f32 = ArrayList<Int>()
        val f64 = ArrayList<Double>()
        override fun fp32Bits(id: Int, bits: Int) {
            f32.add(bits)
        }
        override fun fp64(id: Int, value: Double) {
            f64.add(value)
        }
    }

    private class ValueHook : Visitor {
        val f32 = ArrayList<Float>()
        override fun fp32(id: Int, value: Float) {
            f32.add(value)
        }
    }

    private fun <V : Visitor> feedWhole(wire: ByteArray, v: V): V {
        assertEquals(DecodeStatus.COMPLETE, IStream().feed(wire, v))
        return v
    }

    private fun <V : Visitor> feedByteAtATime(wire: ByteArray, v: V): V {
        val input = IStream()
        var last = DecodeStatus.INCOMPLETE
        for (i in wire.indices) last = input.feed(wire, i, 1, v)
        assertEquals(DecodeStatus.COMPLETE, last)
        return v
    }

    @Test
    fun everyFp32PatternDecodesAndReEncodes() {
        val all = nan32 + exact32
        val canonical = all.map { if (it in nan32) canonical32 else hex(le32(it)) }
        // Scalars, from hand-built bytes: header, fixlen_word, payload.
        for ((i, bits) in all.withIndex()) {
            val wire = unhex("0a20") + le32(bits)
            for (seen in listOf(feedWhole(wire, RawHook()), feedByteAtATime(wire, RawHook()))) {
                assertEquals(listOf(bits), seen.f32, "raw hook")
                assertEquals("0a20" + canonical[i], hex(encode { it.writeFp32Bits(1, seen.f32[0]) }))
            }
            for (seen in listOf(feedWhole(wire, ValueHook()), feedByteAtATime(wire, ValueHook()))) {
                assertEquals(bits in nan32, seen.f32.single().isNaN(), "value hook")
                assertEquals("0a20" + canonical[i], hex(encode { it.writeFp32(1, seen.f32[0]) }))
            }
        }
        // All of them in one array.
        val wire = unhex("0d1120") + le32s(all)
        val expected = "0d1120" + canonical.joinToString("")
        for (seen in listOf(feedWhole(wire, RawHook()), feedByteAtATime(wire, RawHook()))) {
            assertEquals(all.toList(), seen.f32)
            assertEquals(expected, hex(encode { it.writeArrayFp32Bits(1, seen.f32.toIntArray()) }))
        }
        for (seen in listOf(feedWhole(wire, ValueHook()), feedByteAtATime(wire, ValueHook()))) {
            assertEquals(all.map { it in nan32 }, seen.f32.map { it.isNaN() })
            assertEquals(expected, hex(encode { it.writeArrayFp32(1, seen.f32.toFloatArray()) }))
        }
    }

    @Test
    fun everyFp64PatternDecodesAndReEncodes() {
        val all = nan64 + exact64
        val canonical = all.map { if (it in nan64) canonical64 else hex(le64(it)) }
        for ((i, bits) in all.withIndex()) {
            val wire = unhex("0a41") + le64(bits)
            for (seen in listOf(feedWhole(wire, RawHook()), feedByteAtATime(wire, RawHook()))) {
                assertEquals(bits in nan64, seen.f64.single().isNaN())
                assertEquals("0a41" + canonical[i], hex(encode { it.writeFp64(1, seen.f64[0]) }))
            }
        }
        val wire = unhex("0d1341") + all.fold(ByteArray(0)) { acc, b -> acc + le64(b) }
        val expected = "0d1341" + canonical.joinToString("")
        for (seen in listOf(feedWhole(wire, RawHook()), feedByteAtATime(wire, RawHook()))) {
            assertEquals(all.map { it in nan64 }, seen.f64.map { it.isNaN() })
            assertEquals(expected, hex(encode { it.writeArrayFp64(1, seen.f64.toDoubleArray()) }))
        }
    }

    @Test
    fun theValueHookSeesTheSameFiniteValues() {
        // A consumer that overrides only fp32(value) is served through the default
        // fp32Bits implementation — one forwarding call, same value.
        val values = floatArrayOf(0f, -0f, 1.5f, -3.25e30f, Float.MIN_VALUE)
        val wire = encode(256) { it.writeArrayFp32(3, values) }
        assertEquals(values.map { it.toRawBits() }, feedWhole(wire, ValueHook()).f32.map { it.toRawBits() })
    }

    // --- the shapes generated code uses --------------------------------------

    /**
     * An fp32 ARRAY field: the elements land in a [FloatArray] through
     * [Seq.putFp32Bits] (with the view taken once, at the array's start) and go back
     * out through [OStream.writeArrayFp32].
     */
    @Test
    fun aFloatArrayFilledThroughTheViewReEncodesCanonically() {
        val all = nan32 + exact32
        val wire = unhex("0d1120") + le32s(all)
        val floats = FloatArray(all.size)
        val view = Seq.fp32BitsView(floats)
        var i = 0
        IStream().feed(wire, object : Visitor {
            override fun fp32Bits(id: Int, bits: Int) {
                Seq.putFp32Bits(floats, view, i++, bits)
            }
        })
        assertEquals(all.size, i)
        val tail = exact32.joinToString("") { hex(le32(it)) }
        assertEquals("0d1120" + canonical32.repeat(8) + tail, hex(encode { it.writeArrayFp32(1, floats) }))
        // The view, where there is one, is the storage: what it holds is what
        // the array holds, so an element assigned by value is seen through it.
        floats[0] = 1.5f
        assertEquals(
            "0d1120" + "0000c03f" + canonical32.repeat(7) + tail,
            hex(encode { it.writeArrayFp32(1, floats) }),
        )
    }

    /**
     * An fp32 SCALAR field: the value, plus the decoded bits kept beside it, and
     * [OStream.writeFp32] with both. The kept bits never change what is written.
     */
    @Test
    fun aScalarKeptBesideItsBitsReEncodesCanonically() {
        for (bits in nan32 + exact32) {
            val value = Float.fromBits(bits)
            val raw = Seq.fp32NaNBits(bits)
            assertEquals(if (bits in nan32) bits else null, raw, "fp32NaNBits, ${bits.toString(16)}")
            assertContentEquals(encode { it.writeFp32(1, value) }, encode { it.writeFp32(1, value, raw) })
            // A value assigned over the decoded one wins; the kept bits are ignored.
            assertEquals("0a200000c03f", hex(encode { it.writeFp32(1, 1.5f, raw) }))
            assertEquals("0a20$canonical32", hex(encode { it.writeFp32(1, Float.NaN, raw) }))
        }
    }

    private fun le32s(bits: IntArray): ByteArray = bits.fold(ByteArray(0)) { acc, b -> acc + le32(b) }
}
