# Performance report v1

Library `0.1.0-SNAPSHOT`, rule pack `uk@0.1.0`. Date: 2026-12-16. Follows the first baseline
([performance-0.1.md](performance-0.1.md)). Each release gets a new version of this report.

## Read this first

- **Where it ran.** A developer laptop: 4 cores, Windows 11, Oracle JDK 18.0.2.1, JMH 1.37, with
  other applications open. That is good enough to compare benchmarks with each other and to find
  where the time goes. It is **not** good enough for absolute capacity figures: a server is faster
  and steadier.
- **Settings.** 3 forks, 5 warm-up and 10 measured iterations of 1 second each, with the GC
  profiler. The error bars are 99.9% confidence intervals.
- **What is not measured.** Network, TLS handshakes, HTTP frameworks and account lookups against a
  real ledger. An end-to-end load test (500 requests a second over mutual TLS with signatures, for
  the Phase 1 target of p99 ≤ 40 ms) is deferred until after the EU work.
- **Regression checks.** Compare two versions with the manual
  [Benchmarks workflow](../.github/workflows/benchmarks.yml): it runs both on the same machine,
  one after the other, and fails on a slowdown over 10% beyond the error bars. Figures from
  different machines, including this report's, cannot be compared.

## Name matching: `PayeeMatcher.evaluate`

One thread, UK rule pack, default settings.

| Benchmark | p50 (µs) | p95 (µs) | p99 (µs) | Throughput per core | Allocated per call |
|---|---|---|---|---|---|
| `exactPersonal` | 4.4 | 6.0 | 15.1 | about 530,000/s (± 4%) | 2.3 KB |
| `nicknamePersonal` | 5.3 | 7.8 | 18.5 | about 160,000/s (± 48%) | 2.9 KB |
| `businessSuffix` | 8.2 | 11.7 | 31.7 | about 270,000/s (± 7%) | 3.7 KB |
| `unknownAccountType` | 10.7 | 17.1 | 37.9 | about 97,000/s (± 23%) | 6.7 KB |
| `mixedWorkload` (4,000 varied pairs) | 13.9 | 25.3 | 58.0 | about 153,000/s (± 5%) | 4.3 KB |
| `worstAllowedRequest` | 3,266 | 5,046 | 6,980 | about 300/s | 1.9 MB |

The p50 column is the sampled mean, which is close to the median here. The benchmarks are described in
[performance-0.1.md](performance-0.1.md#what-was-measured).

**Against the targets:**
- **p99 under 1 ms for ordinary requests:** met, 15 to 58 µs.
- **More than 50,000 per second per core:** met, about 153,000 on the mixed workload.
- **Allocation:** about 60% lower than the first baseline, after the December allocation work.
- **The worst case:** 32-word names and 8 joint holders take about 3 ms, bounded by the request
  limits.

**Compared with the first baseline:** the mixed workload has the same median (13.7 µs before) and a
lower p99 (82.7 µs before). The shorter cases are about twice as fast.

## The responder: `ResponderEngine.handle`

One request through the engine on one thread. That covers checking the request signature, decoding,
an in-memory account lookup, matching, encoding and signing the answer. There is no network or
HTTP framework.

| Signing | p50 (µs) | p95 (µs) | p99 (µs) | Allocated per request |
|---|---|---|---|---|
| None | 10.5 | 17.8 | 37.0 | 5.4 KB |
| ES256 | 5,018 | 7,929 | 11,501 | 89 KB |
| PS256 | 6,715 | 11,380 | 43,098 | 73 KB |

### Finding: the signatures cost 500 times more than everything else

Without signing, a request costs about 10 µs. With signing, it costs about 5 ms, and almost all of
that is one signature check and one signature on the answer. Measured on their own on the same
laptop, the JDK's ES256 takes about 4 ms to sign and 5 ms to verify. That holds on JDK 17.0.16 as
well. The library adds nothing measurable on top. Matching is under 0.2% of a signed request.

What that means:

- **Capacity is set by cryptography, not by matching.** On this laptop one core handles about 200
  signed requests a second. 500 requests a second would need about three cores' worth of
  signature work, before TLS. Plan responder capacity from signature cost, measured on your own
  hardware and JDK.
- **The JDK version matters a lot.** JDK 17 and 18 use a slow, pure-Java P-256 implementation, and
  later JDKs made it much faster. On the same laptop BouncyCastle was 2 to 3 times faster than
  JDK 18 (about 1.5 ms to sign and 1 ms to verify). Re-measure on JDK 21 or later before choosing
  the production JDK.
- **A hardware security module changes the picture again.** Signing happens in the HSM, so its
  throughput limit applies instead.
- **ES256 against PS256.** On this laptop ES256 is faster overall and allocates more. RSA signing
  (PS256) is the expensive half; checking an RSA signature is cheap.

**Recommendations:**
1. Run the responder on JDK 21 or later, and repeat this benchmark there.
2. Consider an option to choose the JCA provider for signing and checking signatures, such as
   BouncyCastle. Not built yet.
3. Size responders from the signed figures, not the unsigned ones.

## Reproduce

```bash
mvn -DskipTests install
mvn -q -pl payee-match-bench dependency:build-classpath -Dmdep.outputFile=bench.cp
CP="payee-match-bench/target/classes;$(cat bench.cp)"     # ':' instead of ';' on Linux and macOS
java -cp "$CP" org.openjdk.jmh.Main -prof gc -f 3 -wi 5 -i 10 -rf json -rff result.json
```

To compare two result files from the same machine:

```bash
java -cp "$CP" com.khalabs.payeematch.bench.BenchCompare base.json head.json 0.10
```
