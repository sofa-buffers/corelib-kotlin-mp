<p align="center"><img src="assets/sofabuffers_logo.png" alt="SofaBuffers" height="140"></p>

# SofaBuffers

<b>Structured Objects For Anyone</b><br>
<i>... so optimized, feels amazing.</i>

[Would you like to know more?](https://github.com/sofa-buffers)

## SofaBuffers Kotlin Multiplatform library

[![CI](https://github.com/sofa-buffers/corelib-kotlin-mp/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/sofa-buffers/corelib-kotlin-mp/actions/workflows/ci.yml)
[![Coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fsofa-buffers%2Fcorelib-kotlin-mp%2Fbadges%2Fcoverage.json)](https://github.com/sofa-buffers/corelib-kotlin-mp/actions/workflows/ci.yml)
[![Branches](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fsofa-buffers%2Fcorelib-kotlin-mp%2Fbadges%2Fbranches.json)](https://github.com/sofa-buffers/corelib-kotlin-mp/actions/workflows/ci.yml)
[![Docs](https://img.shields.io/badge/docs-dokka-blue)](https://sofa-buffers.github.io/corelib-kotlin-mp/)

[GitHub repository](https://github.com/sofa-buffers/corelib-kotlin-mp)

A **dependency-free**, **allocation-light**, **streaming** implementation of the
SofaBuffers (*sofab*) serialization format for **Kotlin Multiplatform**: one codec in
`commonMain` for the JVM, JavaScript and native. Messages of any size are written and read
through small buffers, and the bytes are identical to every other SofaBuffers library.

It is the runtime for **generated code**: [`sofabgen`](https://github.com/sofa-buffers/generator) emits one class per
message that calls the primitives here. The wire format is specified in the [SofaBuffers documentation](https://github.com/sofa-buffers/documentation).

### Targets and coordinates

| Target | Tests |
|---|---|
| `jvm` (JVM 17+) | `jvmTest`; also on a big-endian machine (s390x, emulated) |
| `js` (Node and browser) | `jsNodeTest`; `jsBrowserTest` in headless Chrome |
| `linuxX64` | `linuxX64Test` |
| `linuxArm64` | the same tests, on an ARM machine |

Apple and Windows targets are not built. The sources have no platform dependency; add the
target in `build.gradle.kts`.

```kotlin
// settings/build.gradle.kts of the consuming project
dependencies {
    implementation("org.sofabuffers:corelib-kotlin-mp:0.12.0")
}
```

The package is `org.sofabuffers.sofab`.

### Requirements

- **Kotlin 2.2+**; CI also builds with the newest release.
- **JDK 17+** for the JVM target and for the build.
- **Node 18+** for the JS target.

### Dependencies

- **Runtime: none**, only the Kotlin standard library.
- **Test-only:** `kotlin-test` and `kotlinx-serialization-json`.

## Why this design

| Goal | How |
|------|-----|
| Streaming **out** | `OStream` writes into a small caller buffer and hands it to a `FlushSink` when it is full, so a message can exceed the buffer, and even RAM. |
| Streaming **in** | `IStream.feed` takes chunks of any size; a message may split at any byte. |
| Cheap chunking | Only the field or array element cut by a chunk boundary takes the slower byte-wise path. |
| No unnecessary copies | Fields are written straight into your buffer; string and blob payloads are passed on as a range of the input chunk. |
| No allocation on the hot path | State is allocated in the constructors; scalars stay primitive on JVM and native. |
| Small footprint | No dependencies, no reflection. Works with GraalVM native-image and Kotlin/Native. |
| Type safety | One typed `write` function and one typed `Visitor` callback per field kind. |
| One codec for all targets | Only the little-endian access and the bulk float copy are written per target. |
| Canonical output in one pass | `writeSequenceBeginLazy` holds a sequence header back until the sequence has content. |
| Reserve-offset | `OStream(buf, offset)` leaves room at the front for a protocol header. |
| Cross-language compatibility | The shared conformance vectors run in the test suite. |

## Usage

Errors are thrown as `SofabException`, a `RuntimeException`.

### Serialize

```kotlin
import org.sofabuffers.sofab.OStream

val buf = ByteArray(64)                 // caller owns the buffer
val os = OStream(buf)
os.writeUnsigned(1, 42)
os.writeSigned(2, -7)
os.writeString(3, "hi")
val used = os.bytesUsed                 // bytes written to buf
```

### Serialize stream

Give `OStream` a `FlushSink`: each full buffer goes to the sink, and writing resumes at the
buffer's start:

```kotlin
val window = ByteArray(16)              // a tiny buffer is enough
val os = OStream(window, 0, FlushSink { data, off, len -> out.write(data, off, len) })
repeat(1000) { os.writeUnsigned(it, it.toLong()) }
os.flush()                              // push the tail
```

A sink may also *take* the buffer. It then installs a replacement with `bufferSet` before it
returns; the offset given there reserves header room in the next flushed unit:

```kotlin
lateinit var os: OStream
os = OStream(fresh(), 3) { data, off, len ->
    transport.send(data, off, len)      // takes the array
    os.bufferSet(fresh(), 3)            // re-arms 3 header bytes in the next unit
}
```

### Nested sequences

Open a nested message with `writeSequenceBeginLazy(id)`. The closer depends on the position
in the schema, not on the value:

| Position | Closer | A sequence without content |
|---|---|---|
| `struct` / `union` field, array field | `writeSequenceEnd` | is not written |
| `struct`, `union` or array **inside** an array | `writeSequenceEndKeep` | is written as an empty frame |

### Deserialize

Implement `Visitor` and override only the field kinds you need; other fields are skipped.

```kotlin
import org.sofabuffers.sofab.IStream
import org.sofabuffers.sofab.Visitor

class My : Visitor {
    var a = 0L
    var b = 0L
    override fun unsigned(id: Int, value: Long) { if (id == 1) a = value }
    override fun signed(id: Int, value: Long) { if (id == 2) b = value }
    // fp32, fp64, string, blob, arrayBegin, sequenceBegin, ... as needed
}

val sink = My()
val input = IStream()
check(input.feed(buf, 0, used, sink) == DecodeStatus.COMPLETE)
```

| `Visitor` member | Called |
|---|---|
| `fixlenBegin(id, subtype, total)` | at the length of a string, blob or float, before its payload |
| `arrayBegin(id, kind, count)` | at the element count of an array, before its elements |
| `arrayBulk` | for the destination array, which the decoder then fills without a call per element |

### Deserialize stream

`feed` takes whatever chunks arrive, down to one byte. String and blob payloads reach the
visitor in pieces, each with the field's `total` length and its own `offset`:

```kotlin
val input = IStream()
val chunk = ByteArray(4096)
while (true) {
    val n = source.read(chunk)
    if (n <= 0) break
    input.feed(chunk, 0, n, object : Visitor {
        override fun blob(id: Int, total: Int, offset: Int, data: ByteArray, chunkOffset: Int, chunkLength: Int) {
            // append data[chunkOffset ..< chunkOffset + chunkLength] to your sink
        }
    })
}
// The caller's framing decides when the input is over; a `feed` that still
// answers INCOMPLETE at that point saw a truncated message, not a decoder error.
```

| Outcome | Meaning |
|---|---|
| `COMPLETE` | the bytes end at a field boundary |
| `INCOMPLETE` | the bytes end inside a field or an open sequence; feed more, or treat it as truncation at the end of input |
| `SofabException` with `INVALID_MSG` | malformed message |
| `SofabException` with `LIMIT_EXCEEDED` | a configured limit was exceeded |
| `SofabException` with `ARGUMENT` | a destination is too short, or a limit is missing |

There is no finish step. After an exception, every further `feed` throws the same error until
`reset()`.

### OStream

`OStream(buffer, offset = 0, sink = null)` is the whole encoder surface:
`writeUnsigned` / `writeSigned` / `writeBoolean`, `writeFp32` / `writeFp64`,
`writeString` / `writeBlob` / `writeFixlen`, `writeArrayUnsigned` /
`writeArraySigned` / `writeArrayFp32` / `writeArrayFp64`
(one overload per element width, so a `ShortArray` costs no widening pass), the
sequence trio, plus `flush()`, `bufferSet(buffer, offset)`, `reset(buffer)` and
`bytesUsed`. Every array writer takes the natural Kotlin primitive array.

### IStream

`IStream()` holds the decode state: `feed(data, visitor)`, `feed(data, off, len, visitor)`
and `reset()` to start the next message.

### Generated objects

`sofabgen --lang kotlin` emits one class per message:

```kotlin
val person = Person()
person.name = "Ada"
person.age = 36

val bytes = person.encode()                 // one-shot convenience
val back = Person.decode(bytes)             // one-shot convenience

person.serialize(ostream)                   // streaming out, buffer < message

val dec = Person.decoder()                  // streaming in
var st = dec.feed(chunk1)
st = dec.feed(chunk2)                       // COMPLETE / INCOMPLETE / INVALID
val assembled = dec.value                   // built incrementally, never fully buffered
```

## Generated-code support layer

Public helpers that generated code calls from its `Visitor`. The codec itself never uses
them.

| Symbol | Purpose |
|---|---|
| `Seq.placeElem` | put a `string` or `blob` element at the index given by its id |
| `Seq.reserveElem` | create the slot of a `struct`, `union` or nested-array element |
| `Seq.reserveRowBytes` … `reserveRowBooleans`, `Seq.reserveRowList` | create a matrix row |
| `Seq.checkIndex` | check an element index without creating anything |
| `Seq.ensureCap` | grow an array as its elements arrive |
| `Seq.rowsEqual` | compare two arrays of arrays (or of blobs) row by row, with a comparison you pass |
| `Seq.ARRAY_INIT_CAP`, `Seq.EMPTY_BYTES` … `EMPTY_BOOLEANS` | first array reservation, shared empty arrays |
| `Seq.boolsToBytes` | convert a boolean array for encoding |
| `PayloadAcc` | join a payload that arrives in pieces; also a `FlushSink` that collects a whole message |
| `Utf8.decode` | validate UTF-8 bytes and build the `String` |

The library has no built-in limits. `Seq` and `PayloadAcc` take two: the one from the schema
(`count`, `maxlen`), which fails with `INVALID_MSG`, and, for a field without one, the
configured limit, which fails with `LIMIT_EXCEEDED`. If neither is given, the call fails with
`ARGUMENT`.

## Memory handling

| Buffer | Owner | Must stay valid |
|---|---|---|
| Output `ByteArray` | caller | until the message is read or flushed |
| Bytes handed to a `FlushSink` | caller | until the sink returns; copy them, or take the buffer |
| Input chunk | caller | during the `feed` call |
| `string` / `blob` piece in a callback | caller (a range of the input chunk) | until the callback returns; copy what you keep |
| Destination from `arrayBulk` | caller | until the array is complete |

- **Output buffer.** The library never allocates or grows it. Without a sink, a full buffer
  raises `BUFFER_FULL`. A sink only ever receives memory inside the installed buffer.
- **`MIN_OUTPUT_BUFFER` is `1`** (`Sofab.MIN_OUTPUT_BUFFER`). It applies to
  `buffer.size - offset` of a buffer installed with a sink; a smaller one is refused with an
  `IllegalArgumentException` at the constructor or `bufferSet`. Without a sink there is no
  minimum.
- **Offset.** It applies to one installation. After a flush without `bufferSet`, writing
  resumes at offset 0 of the same buffer.
- **Scratch bytes.** The encoder may write up to seven bytes past `bytesUsed`, inside the
  buffer. Read only `[0, bytesUsed)`.
- **No wire value decides an allocation in the codec.** `OStream` and `IStream` allocate in
  their constructors, and there is no library-owned buffer for a field cut by a chunk
  boundary. Decoded values land in your `Visitor` or in the array it returns from
  `arrayBulk`.
- **The support layer allocates** on behalf of generated code: `Seq`, `PayloadAcc`, `Utf8`.

Allocations after construction:

| Target | What | When |
|---|---|---|
| JVM | two buffer views, about 110 bytes together | `writeArrayFp32` from 256 elements; `arrayBulk` float arrays from 64 elements per chunk |
| JS | one or two typed-array views | every float array written, or read through `arrayBulk` |
| JS | the `Long` objects of the runtime | every 64-bit value |

`AllocationTest` measures this on the JVM, `NativeAllocationTest` on native. `JsAllocationTest`
checks on Node that the allocations do not grow with the message.

Values the encoder does not write as they are:

- **Strings** are always checked. An unpaired surrogate, or more UTF-8 bytes than the
  `maxlen` of `writeString(id, text, maxlen)`, raises `ARGUMENT` before anything is written.
  So does invalid UTF-8 in `writeFixlen(…, FixlenType.STRING)`.
- **NaN** is always written as `0x7FC00000` (`fp32`) or `0x7FF8000000000000` (`fp64`). Its
  sign and payload are lost.

## Build & test

```bash
./gradlew build                # compile every target, run all tests
./gradlew jvmTest              # JVM only
./gradlew jvmAllocationTest    # the allocation measurement, in its own JVM
./gradlew allTests             # the tests of every target, one report
./gradlew kotlinUpgradeYarnLock jsBrowserTest -Psofab.browser   # in Chrome; do not commit the lock file
./gradlew koverHtmlReport koverVerify   # coverage report, fails below 90 %
```

Most tests are in `commonTest` and run on every tested target. The shared conformance vectors
from `assets/` run on the JVM; the run prints how many vectors and checks it executed.

## Benchmarks

```bash
./gradlew perf                 # CPU time per operation
./gradlew bench                # throughput in MB/s
bash bench/run_callgrind.sh    # instructions per operation (needs valgrind)
```

Workloads and output format are the same for every SofaBuffers library ([BENCH_SPEC](https://github.com/sofa-buffers/documentation/blob/main/BENCH_SPEC.md)). The
instruction counts do not depend on the machine's speed; the other two do.
The `blob 1MB` rows mostly measure memory bandwidth. Compare them with each other only.

Results for all languages are in the [arena](https://github.com/sofa-buffers/arena).
