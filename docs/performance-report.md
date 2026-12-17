# Performance report v1

Library `0.1.0-SNAPSHOT`, rule packs `uk@0.1.0` and `eu@0.1.0`. Date: 2026-12-16; the EU
sections and the corrected worst case were added on 2026-12-18. Follows the first baseline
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
- **The worst case:** about 3 ms for `worstAllowedRequest`, but that benchmark uses one-letter
  words. With longer words the worst case is about 15 to 22 ms: see
  [The worst case, corrected](#the-worst-case-corrected).

**Compared with the first baseline:** the mixed workload has the same median (13.7 µs before) and a
lower p99 (82.7 µs before). The shorter cases are about twice as fast.

### The worst case, corrected

`worstAllowedRequest` fills every limit (32 words a name, 8 joint holders, 8 trading names), but
its words are single letters. Single letters are cheap: most comparisons finish on the first
character. The new `worstAllowedLongWords` benchmark fills the same limits with six-letter words
that nearly match (`abcdef` against `abcdex`), so every word pair runs the full edit-distance
check.

| Benchmark | p50 | p99 | Allocated per call |
|---|---|---|---|
| `worstAllowedRequest` (one-letter words) | 0.8 ms | 3.0 ms | 0.9 MB |
| `worstAllowedLongWords` (six-letter words) | 14.5 ms | 22.4 ms | 6.9 MB |

These come from a shorter run than the table above (1 fork, 3 warm-up and 5 measured iterations),
on the same laptop. The cost was there before the EU work: the commit before it shows the same
figures.

What this means: one core handles about 60 such requests a second. That is a cost-amplification
risk for a responder open to many requesters, not a correctness problem.

**Made cheaper on 2026-12-18, with the same answers.** The edit distance now leaves out the letters
both words start and end with, fills only the cells near the diagonal that can still give a
distance within the limit, and allocates one array instead of three. Words shorter than eight
letters only need to know whether the distance is 1. The exact word-alignment search, used when
the registered name has at most 10 words, fills a flat table instead of recursing. A property test
checks the edit distance against the full table on 200,000 random pairs, and the UK answer snapshot
and every golden and accuracy figure are unchanged.

Measured back to back with the previous code, the best of seven runs each, on the same laptop while
it was busy with other work (so the absolute figures are higher than above):

| Request at the limits | Before | After |
|---|---|---|
| 32 six-letter words, each one edit from the held word | 20 to 29 ms | 7.4 to 7.9 ms |
| 32 six-letter words, typed words all different | 31 ms | 18 ms |
| 10 eight-letter words (exact alignment search) | 25 to 32 ms | 14 to 15 ms |
| 32 one-letter words (`worstAllowedRequest`) | 9.5 to 9.8 ms | 5.2 to 5.3 ms |
| 32 words of letters with two spellings (EU) | 48 to 56 ms | 33 to 34 ms |
| `John Smith` against `John Smith` | 4 µs | 4 µs |

On a quiet machine that should put the worst case at roughly 5 to 10 ms; it has not been
re-measured there. Until the scoring gets a cheaper path for
long names:

- keep a rate limit per requester in front of the responder;
- lower `MatchLimits` if your scheme allows it. The cost grows with the square of the word count
  and with the number of joint holders and trading names, so 16 words instead of 32 cuts it by
  about four.

## EU name matching

One thread, EU rule pack, the EPC preset (`MatchConfig.epcRecommendations()`). Same laptop, shorter
run: 1 fork, 3 warm-up and 5 measured iterations.

| Benchmark | What it runs | p50 (µs) | p99 (µs) | Allocated per call |
|---|---|---|---|---|
| `euMixedWorkload` | 4,000 synthetic pairs from 12 countries | 18 | 92 | 12 KB |
| `euUmlautSpelling` | `Mette Froevaenget` against `Mette Frøvænget` | 5.9 | 25 | 6.3 KB |
| `euTransliterated` | `Georgios Papadopoulos` against the Greek spelling | 14.8 | 52 | 7.1 KB |
| `euLegalFormInLetters` | `Exeter Hall 3` against `Exeter Hall 3 s.r.o.` | 16.5 | 47 | 4.7 KB |
| `euWorstAllowedRequest` | Every limit filled with words like `åäöåäö` against `aaaeox` | 16,564 | 22,348 | 9.8 MB |

**Against the targets:** ordinary EU checks are well under 1 ms, with p99 at most about 0.1 ms. The
EU mix costs about three times the UK mix. Its names are harder: more accented letters, which
take the slower Unicode path, more legal forms, Greek and Cyrillic spellings, and the EPC preset
checks. The worst case is in line with the UK one above.

**The UK matcher after the EU changes** (same short run, before and after, on the same laptop):
`exactPersonal` p50 1.8 → 1.9 µs, `mixedWorkload` p50 6.0 → 6.6 µs, `worstAllowedRequest` p50 857
→ 812 µs. Throughput is within the error bars; allocation per call rose by at most 4%.

### Finding: comparing umlaut spellings could take exponential time (fixed)

The EU work added two letter-by-letter comparisons: a word against its written-out umlaut spelling
(`Müller` and `Mueller`, `Frøvænget` and `Froevaenget`), and the end of a name against a legal form
with its umlauts written out (`beschraenkter` for `beschränkter`). The first versions tried every
way to split the letters and backtracked. A crafted 28-letter word took 21 seconds.

Both now fill one table bounded by the product of the two word lengths, after a cheap check that
the consonants are the same, which rejects almost every pair at once. Words with no letter that
has two spellings skip the comparison entirely. The same 28-letter word now takes a few
milliseconds at most.
The EU worst-case request went from 74 ms p50, 415 ms p99 and 47 MB per call to the figures in the
table. `RobustnessTest.longWordsOfUmlautsCostLittle` fails if a 120-letter version takes more than
2 seconds.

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
java -cp "$CP" com.khatechlabs.payeematch.bench.BenchCompare base.json head.json 0.10
```
