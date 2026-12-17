# Performance baseline: core 0.1.0

Status: **first indicative baseline, not a regression gate yet.** Date: 2026-12-09.

## Read this first

These numbers come from a short JMH run on a developer laptop (4 cores, Windows 11, Oracle JDK
18.0.2.1, JMH 1.37), with other applications open. One fork, 3 warm-up and 5 measurement iterations of
1 second each. That is enough to find the order of magnitude and obvious problems. It is **not**
enough to set a pass/fail limit:

- The JMH throughput figures have error bars larger than the values (for example `0.035 ± 0.118
  ops/us`). Do not quote them.
- The latency samples are more stable, but tail figures (p99.9 and above) include garbage-collection
  pauses and operating-system jitter.

Before using any figure as a regression gate, rerun on quiet, dedicated hardware with more forks and
iterations (see [Reproduce](#reproduce)) and store the result.

## What was measured

`PayeeMatcher.evaluate()` on one thread, using the UK rule pack, default configuration. The ledger or
directory lookup, network, JSON and security are not included; they belong to the responder.

| Benchmark | What it runs |
|---|---|
| `mixedWorkload` | 4,000 synthetic pairs: personal and business, trivial differences, variations, different entities and spoofs |
| `exactPersonal` | `John Smith` against `John Smith` |
| `nicknamePersonal` | `Bob Taylor` against `Robert Taylor` |
| `businessSuffix` | `Acme Tech Ltd` against `ACME TECHNOLOGIES LIMITED` |
| `unknownAccountType` | `Dr. Jane Doe` against `Jane Doe` with the type unknown, which runs both paths |
| `worstAllowedRequest` | The most expensive request the default [limits](../payee-match-core/src/main/java/com/khatechlabs/payeematch/core/MatchLimits.java) allow (32-word names, 8 holders, full candidate lists) |

## Results

Sampled latency per call and bytes allocated per call (JMH `SampleTime` mode and GC profiler):

| Benchmark | p50 (µs) | p99 (µs) | Mean (µs) | Allocated per call |
|---|---|---|---|---|
| `mixedWorkload` | 13.7 | 82.7 | 19.2 | about 11 KB |
| `exactPersonal` | 8.8 | 43.5 | 10.5 | about 7.8 KB |
| `nicknamePersonal` | 5.8 | 37.6 | 9.0 | about 8.2 KB |
| `businessSuffix` | 11.7 | 433.5 | 74.8 (skewed by outliers) | about 8.7 KB |
| `unknownAccountType` | 16.0 | 113.8 | 23.4 | about 18 to 19 KB |
| `worstAllowedRequest` | 6,275 | 37,535 | 8,223 | about 2.8 MB |

## Reading the results against the targets

| Target | Observation |
|---|---|
| Matching p99 under 1 ms | Met for every ordinary request: p99 is between 38 and 114 µs, apart from the noisy `businessSuffix` run (434 µs). The hostile worst case is not within it (p99 about 38 ms) but is bounded by the request limits. |
| More than 50,000 evaluations per second per core | Plausible but **not shown**. Median latency of 6 to 16 µs implies roughly 60,000 to 170,000 calls per second, and the mean of 19 µs for the mixed workload implies about 52,000. The throughput measurement itself is too noisy to confirm. |
| Allocation-light | **Not met.** A call on two-word names allocates 8 to 11 KB, and `UNKNOWN` about 18 KB because it runs two paths. At 100,000 calls per second that is around 1 GB per second of short-lived garbage. The JVM copes, and the profiler shows only a few milliseconds of GC time per second, but it is far from "light". |

## Where the allocation probably comes from

Not profiled yet. These are the likely causes, to be confirmed before changing anything:

- Edit distance builds a new two-dimensional table for every word pair that is not an exact match.
- Every word is normalised several times (lower-casing, Unicode decomposition, a separate visual
  skeleton) even when the words are identical.
- Name parsing builds lists and records per candidate and per path, and `UNKNOWN` does this twice.
- A regular-expression matcher is created per request for trading names and joint holders.

## Reproduce

```bash
mvn -DskipTests package
mvn -pl payee-match-bench -am package dependency:build-classpath -DskipTests -Dmdep.outputFile=bench.cp
CP="payee-match-bench/target/classes;$(cat bench.cp)"     # use ':' instead of ';' on Linux and macOS
java -cp "$CP" org.openjdk.jmh.Main -prof gc -f 3 -wi 5 -i 10
```

The last line is the more thorough setting to use on dedicated hardware. Add `-rf json -rff
result.json` to keep a machine-readable result. The benchmarks are in
`payee-match-bench/src/main/java/com/khatechlabs/payeematch/bench/PayeeMatcherBenchmark.java`.

## Next

1. Rerun on quiet hardware and store the result as the baseline.
2. Add a throughput and allocation regression check to CI once that baseline exists.

## Allocation reduction (2026-12-12)

Allocation per call does not depend on how busy the machine is (the error bars above are a few
bytes), so it was reduced on the same laptop and measured with the same JMH GC profiler (1 fork, 2
warm-up, 3 measurement iterations). Outputs did not change: the golden cases and the synthetic
accuracy gate pass unchanged.

| Benchmark | Before | After | Change |
|---|---|---|---|
| `exactPersonal` | 7,800 B | 2,208 B | -72% |
| `nicknamePersonal` | 8,200 B | 2,848 B | -65% |
| `businessSuffix` | 8,672 B | 3,448 B | -60% |
| `unknownAccountType` | about 18,500 B | 6,600 B | -64% |
| `mixedWorkload` | about 11,000 B | 4,430 B | -60% |
| `worstAllowedRequest` | about 2.8 MB | about 1.9 MB | -32% |

What changed:

- Edit distance gives up at once when word lengths differ too much, stops when a row exceeds the
  limit, and keeps three rows instead of a full table.
- The Jaro-Winkler similarity check is skipped when the word lengths make 0.94 impossible.
- Plain ASCII text skips Unicode normalisation, decomposition and the skeleton rebuild.
- Word-pair results use shared constants and flat arrays instead of per-pair objects.
- Each request parses a given name once per path, so `UNKNOWN` no longer parses the same names twice.
- Names without "and" or an ampersand skip the joint-holder regular expression.
- Word counting for the size limits no longer builds the words.
- The exact word-alignment search now applies up to 10 registered words (was 12), which bounds its
  table to about 270 KB; longer names use the greedy alignment.

The worst allowed request is still large because it is adversarial by construction (32-word names,
8 holders); it is bounded by the request limits, not optimised further. Throughput and latency were
not re-measured: that waits for quiet hardware.
