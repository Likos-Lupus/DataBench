# Editor and workspace performance

Measured on Linux x86-64 with Temurin 25.0.5.1, Kotlin 2.4.21 and G1, using a 128–512 MiB heap. The
baseline is `60a8985`. Reproduce the main workloads from the repository root with JDK 25.

```sh
./gradlew :modules:presentation:benchmarkEditor
./gradlew :modules:language:benchmarkLanguage
./gradlew :modules:language:benchmarkLanguage -PbenchmarkMinecraftVersion=26.2
```

Run each command in isolation. The editor task warms up, then samples 40 edits per case. It reports
the median, the 95th percentile and median bytes allocated by the calling thread in MiB. The
language task also produces a JFR recording under `modules/language/build`. Timing varies with JIT
compilation, GC and host load. No time limit is enforced by the unit tests.

## Interactive workloads

Each value below is the median of three independent JVM medians from the before and after probes. An
edit includes inserting one character and reading view state. The probes use CRLF, Chinese text and
command lines. Find uses the literal query `say`. Drawing, network delay and the server tick are
outside these timings.

| Operation                                                | Before, ms | After, ms | Before, MiB | After, MiB |
|----------------------------------------------------------|-----------:|----------:|------------:|-----------:|
| Type in 10,000 lines, 10% with selector brackets         |      11.59 |      0.35 |       26.45 |       1.08 |
| Same workload with Find open                             |      37.95 |      0.48 |       74.31 |       1.16 |
| Type in 10,000 lines, all with selector brackets         |      18.11 |      0.85 |       35.38 |       2.56 |
| Type in 20,000 lines                                     |      23.73 |      0.39 |       51.06 |       2.01 |
| Type in 50,000 lines with Find open                      |      55.39 |      1.52 |      137.77 |       5.46 |
| Change one reference in a 20,000-file index              |       8.89 |      0.18 |        3.96 |       0.05 |
| Add and remove one file in that index                    |      58.18 |      0.16 |       38.97 |       0.06 |
| Filter 20,000 tree rows with a query matching every path |      13.26 |      2.26 |       16.16 |       0.24 |
| Read 1,000 small entries in a ZIP pack                   |      70.99 |      5.63 |      112.74 |       2.06 |

The tree measurement includes filtering an already built list. Repeated publications with the same
list and query reuse the previous result. The ZIP probe exercises the archive reader, opening once
per file on the baseline and once per scan on the revised code. It excludes the backend path checks.

A fixed-width font probe edited a single 138,906-character JSON line 64 times. The layout cache
retained one version after the changes, down from 65. The combined integer array payload fell from
72,248,280 to 555,884 bytes. This measures the layout arrays only. The most recent layout may exceed
the cache budget for a very large line.

## Project indexing

The comparison alternated the baseline and revised builds in four pairs of fresh JVMs per profile,
reversing order on each pair. Each process used two warm-ups and five samples, with JFR disabled on
both builds. The table reports medians of process medians for 20,000 files.

| Profile | Operation       | Before, ms | After, ms | Before, MiB | After, MiB |
|---------|-----------------|-----------:|----------:|------------:|-----------:|
| 26.1.2  | Full rebuild    |     31.837 |    32.260 |      19.825 |     12.785 |
| 26.1.2  | Update one file |      3.484 |     0.078 |       1.781 |      0.017 |
| 26.1.2  | Inspect project |      6.447 |     5.861 |       4.322 |      1.117 |
| 26.2    | Full rebuild    |     32.633 |    30.404 |      19.825 |     12.785 |
| 26.2    | Update one file |      3.575 |     0.075 |       1.781 |      0.017 |
| 26.2    | Inspect project |      6.035 |     6.177 |       4.550 |      1.117 |

Single-file changes copy the affected partitions and preserve earlier snapshots. Full rebuilds still
construct the complete ordered tables and lookup buckets. The reduction in allocated bytes is more
consistent than the wall-clock change for rebuilds and inspections.

## Verification and limits

- The module suites, including both language profiles and Paper, ran 673 tests with no failures,
  errors or skips. Architecture checks and Fabric and NeoForge builds passed for 26.1.2 and 26.2.
- On a dedicated Fabric 26.1.2 loopback server, a client running under Xvfb refreshed a workspace
  with a directory pack and a ZIP pack in 1.217 seconds. All 104 unchanged contributions were
  reused. This is one functional smoke run before the final index construction optimization.
  Directory traversal and file verification still require server work.
- The smoke driver exercised Ctrl-click on command names and function arguments, console history,
  completion, output, search, copy, wrap, zoom and plugin disable. Source fixtures were preserved.
  The driver ran only in a disposable client. The other loaders were verified by builds and tests.
- A protocol loopback test covers 36 files in three read batches plus five directory requests. Older
  servers can reject the optional operation and the client falls back to individual reads.
- Search rescans affected lines for one edit. Multiline queries and multi-edit changes perform a
  full search. Bracket tokens are cached by line, but cross-line pairing still walks the document.
  Large edits still materialize a contiguous text snapshot. Automatic structural analysis is bounded
  at 50,000 lines. These costs remain on the editing path.
- Command reuse requires an adapter that explicitly supports text-based reuse and a known runtime
  generation. Invalid and unavailable command results are retried on subsequent analyses.
