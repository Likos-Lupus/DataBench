# P14 language benchmark

Measured on 2026-12-20 with Linux x86-64, a Ryzen 9 5900HX, 16 logical CPUs and Temurin
25.0.5.1+2-LTS. The headless JVM uses G1, a 128 MiB initial heap, a 512 MiB maximum heap and the JDK
Flight Recorder profile configuration. No game client or server is needed.

## Reproduction

```sh
./gradlew --offline :modules:language:benchmarkLanguage
./gradlew --offline :modules:language:benchmarkLanguage -PbenchmarkMinecraftVersion=26.2
jfr view hot-methods modules/language/build/language-26.1.2.jfr
jfr view allocation-by-class modules/language/build/language-26.1.2.jfr
./gradlew --offline :modules:language:test :modules:language:test262
```

The benchmark prints CSV with two warmups followed by five measured invocations per phase. The table
gives medians. Allocation is the count of bytes allocated on the benchmark thread during one
invocation, converted to MiB. Retained heap and peak memory need separate analysis. The two JVM
processes ran under varying shared machine load. Treat these as individual observations. Their
difference does not establish a version-dependent slowdown. No automated test asserts elapsed time.

| Phase                      | 26.1.2 ms | 26.1.2 MiB | 26.2 ms | 26.2 MiB |
|----------------------------|----------:|-----------:|--------:|---------:|
| parse-function-1000-lines  |     1.054 |      0.345 |   1.160 |    0.345 |
| parse-function-10000-lines |     3.210 |      3.488 |   5.283 |    3.488 |
| parse-function-50000-lines |     5.225 |     17.459 |  15.447 |   17.459 |
| analyze-tag-10000-ids      |    30.314 |     20.033 |  54.824 |   23.390 |
| analyze-1000-files         |     8.428 |      3.895 |  24.070 |    4.345 |
| rebuild-1000-files         |     2.485 |      0.934 |   6.469 |    0.934 |
| update-one-of-1000-files   |     0.318 |      0.127 |   0.982 |    0.128 |
| inspect-1000-files         |     1.003 |      0.355 |   2.573 |    0.355 |
| analyze-10000-files        |    46.601 |     35.324 | 135.649 |   41.650 |
| rebuild-10000-files        |    17.388 |      8.897 |  46.077 |    9.008 |
| update-one-of-10000-files  |     2.221 |      1.198 |   7.818 |    1.198 |
| inspect-10000-files        |     4.123 |      2.275 |  26.467 |    2.224 |
| analyze-20000-files        |    40.311 |     68.893 | 134.446 |   79.193 |
| rebuild-20000-files        |    24.405 |     17.259 |  84.737 |   17.259 |
| update-one-of-20000-files  |     4.357 |      2.391 |  12.379 |    2.391 |
| inspect-20000-files        |     5.465 |      4.550 |  14.788 |    4.245 |

Each large function contains CRLF-separated commands with Chinese text. The longest input has
1,638,892 UTF-16 units. The tag analysis checks 10,000 references. Each workspace contains equal
numbers of short functions and function tags, one tag reference per function. Inputs for parsing and
analysis are prepared outside the measured window. The rebuild takes prepared contributions. Update
includes creating and analyzing a new version of one function and publishing the changed snapshot.
Inspection runs against the complete index. All three workspace sizes finished without diagnostics.
These measurements exclude disk I/O, live Brigadier dispatch, network requests, server tick costs,
client input, editor rendering and frame rate.

## Index and cache findings

On 26.1.2 the first 20,000-file profile measured 272.091 ms and 354.081 MiB per rebuild and 296.927
ms and 421.854 MiB per one-file update. JFR recorded 15.17% of sampled methods in Kotlin collection
joining and 7.51% in workspace path segment construction. Comparisons were rebuilding path strings
repeatedly. Each full rebuild now calculates one sort key per path. A replacement with unchanged
symbol IDs updates affected declarations and references while keeping previously published snapshots
intact. New symbols, additions and removals still rebuild the ordered snapshot. A status-only change
reuses existing maps.

Cache eviction now subtracts the retained text size on both count and size limits. Repeated
eviction, mixed pack definitions, stale revisions, old snapshot isolation, reference replacement and
deterministic ordering have behavior tests. Both Minecraft profiles passed 122 language tests each
in this run.
