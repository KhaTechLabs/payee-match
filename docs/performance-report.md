# Performance report v1

Library 0.2.0, rule packs `uk@0.2.0` and `eu@0.2.0`. All tables measured on 2026-12-31, except where a section
says otherwise. First published on 2026-12-16 for 0.1.0, with the EU sections added on 2026-12-18. Follows the
first baseline ([performance-0.1.md](performance-0.1.md)). Each release gets a new version of this report.

## Read this first

- **Measured on a personal laptop, not a server.** 4 cores, Windows 11, Oracle JDK 18.0.2.1, JMH 1.37. Other
  applications were closed; Windows' own background work used about 15% of the processor. That is good
  enough to compare benchmarks with each other and to find where the time goes, but **not** for capacity
  planning.
- **A production server could do better, but this has not been measured.** The figures depend on the processor,
  the JDK and what else is running. A dedicated server with a recent processor and JDK 21 or later is likely to
  be faster and steadier, above all for signed requests, and more cores handle more requests at once. A small or
  shared virtual machine can be slower. Run the benchmarks on your own hardware (see [Reproduce](#reproduce)).
- **Settings.** 3 forks, 5 warm-up and 10 measured iterations of 1 second each, with the GC
  profiler, for every benchmark. The error bars are 99.9% confidence intervals.
- **Earlier versions of this report cannot be compared with this one.** They were measured while the laptop
  was busy. For the change since 0.1.0 see [Compared with 0.1.0](#compared-with-010).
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
| `exactPersonal` | 2.2 | 3.2 | 4.9 | about 408,000/s (± 7%) | 2.2 KB |
| `nicknamePersonal` | 3.3 | 5.3 | 7.2 | about 272,000/s (± 7%) | 2.9 KB |
| `businessSuffix` | 4.5 | 7.3 | 10.2 | about 184,000/s (± 8%) | 4.3 KB |
| `unknownAccountType` | 7.1 | 11.0 | 16.0 | about 130,000/s (± 2%) | 6.8 KB |
| `mixedWorkload` (4,000 varied pairs) | 7.9 | 16.0 | 23.3 | about 113,000/s (± 2%) | 4.5 KB |
| `worstAllowedRequest` | 691 | 887 | 1,573 | about 1,400/s | 0.3 MB |

The benchmarks are described in [performance-0.1.md](performance-0.1.md#what-was-measured).

**Against the targets:**
- **p99 under 1 ms for ordinary requests:** met, 5 to 23 µs.
- **More than 50,000 per second per core:** met, about 113,000 on the mixed workload.
- **The worst case:** about 0.7 ms for `worstAllowedRequest`, but that benchmark uses one-letter
  words. With longer words it is about 7 to 15 ms: see [The worst case, corrected](#the-worst-case-corrected).

### Compared with 0.1.0

0.2.0 also compares names whose words are split or joined differently (`Abdul Rahman` and `Abdulrahman`), which
takes a little more work. Both versions were run on the same laptop on the same evening, alternating:

| Benchmark | Change in time per call | How it was compared |
|---|---|---|
| `mixedWorkload` | about 4% slower (10.4 to 10.8 µs) | separate JVMs, three runs each |
| `worstAllowedRequest` | about 22% slower (0.69 to 0.84 ms) | separate JVMs, three runs each |
| `worstAllowedLongWords` | about 11% slower | one JVM, in short turns |
| `euWorstAllowedRequest` | about 25% slower | one JVM, in short turns |
| Other UK and EU cases | 4% faster to 8% slower | one JVM, in short turns |

The first two were run in separate JVMs because their results in one JVM were erratic (`mixedWorkload` 1.3 to 1.5 times
slower, `worstAllowedRequest` 1.3 or 4.6 times), while three separate runs of each version agreed closely.

The first version of that check made the largest requests up to about twice as slow, and allocated up to five
times as much. It now rules words out by first letter and length before joining any. `JoinWordsTest` checks that
this shortcut never changes an answer.

### The worst case, corrected

`worstAllowedRequest` fills every limit (32 words a name, 8 joint holders, 8 trading names), but
its words are single letters. Single letters are cheap: most comparisons finish on the first
character. The new `worstAllowedLongWords` benchmark fills the same limits with six-letter words
that nearly match (`abcdef` against `abcdex`), so every word pair runs the full edit-distance
check.

| Benchmark | p50 | p99 | Allocated per call |
|---|---|---|---|
| `worstAllowedRequest` (one-letter words) | 0.7 ms | 1.6 ms | 0.3 MB |
| `worstAllowedLongWords` (six-letter words) | 6.8 ms | 14.9 ms | 3.3 MB |

What this means: one core handles about 140 such requests a second. That is a cost-amplification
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

That table is from 18 December and was not repeated. Until the scoring gets a cheaper path for long names:

- keep a rate limit per requester in front of the responder;
- lower `MatchLimits` if your scheme allows it. The cost grows with the square of the word count
  and with the number of joint holders and trading names, so 16 words instead of 32 cuts it by
  about four.

## EU name matching

One thread, EU rule pack, the EPC preset (`MatchConfig.epcRecommendations()`).

| Benchmark | What it runs | p50 (µs) | p99 (µs) | Allocated per call |
|---|---|---|---|---|
| `euMixedWorkload` | 4,000 synthetic pairs from 12 countries | 24.4 | 98.9 | 14 KB |
| `euUmlautSpelling` | `Mette Froevaenget` against `Mette Frøvænget` | 8.6 | 19.7 | 7.8 KB |
| `euTransliterated` | `Georgios Papadopoulos` against the Greek spelling | 17.6 | 42.4 | 7.7 KB |
| `euLegalFormInLetters` | `Exeter Hall 3` against `Exeter Hall 3 s.r.o.` | 20.7 | 45.4 | 5.1 KB |
| `euWorstAllowedRequest` | Every limit filled with words like `åäöåäö` against `aaaeox` | 19,595 | 41,576 | 8.9 MB |

**Against the targets:** ordinary EU checks are well under 1 ms, with p99 at most about 0.1 ms. The
EU mix costs about three times the UK mix. Its names are harder: more accented letters, which
take the slower Unicode path, more legal forms, Greek and Cyrillic spellings, and the EPC preset
checks. The worst case costs about three times the UK one: about 50 such requests
a second on one core. Names built for the purpose can cost more: a request that fills every limit with
words that nearly join took about 50 ms, on a busy laptop. The rate limit and `MatchLimits` advice above
applies here even more.

**The UK matcher after the EU changes** (measured on 18 December, same short run, before and after, on the same laptop):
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
The EU worst-case request went from 74 ms p50, 415 ms p99 and 47 MB per call to 17 ms
p50, 22 ms p99 and 9.8 MB when it was fixed. `RobustnessTest.longWordsOfUmlautsCostLittle` fails if a 120-letter version takes more than
2 seconds.

## The responder: `ResponderEngine.handle`

One request through the engine on one thread. That covers checking the request signature, decoding,
an in-memory account lookup, matching, encoding and signing the answer. There is no network or
HTTP framework.

| Signing | p50 (µs) | p95 (µs) | p99 (µs) | Allocated per request |
|---|---|---|---|---|
| None | 6.0 | 9.6 | 14.6 | 5.5 KB |
| ES256 | 2,302 | 3,170 | 5,264 | 90 KB |
| PS256 | 1,511 | 2,249 | 3,368 | 73 KB |

### Finding: the signatures cost hundreds of times more than everything else

Without signing, a request costs about 6 µs. With signing, it costs about 1.5 to 2.3 ms, and almost all of
that is one signature check and one signature on the answer. Everything else, matching included, is under 0.5%
of a signed request.

What that means:

- **Capacity is set by cryptography, not by matching.** On this laptop one core handles about 400
  requests a second signed with ES256, or 600 with PS256. 500 requests a second would need one to two
  cores for signatures, before TLS. Plan responder capacity from signature cost, measured on your own
  hardware and JDK.
- **The JDK version matters a lot.** JDK 17 and 18 use a slow, pure-Java P-256 implementation, and
  later JDKs made it much faster. On this laptop on 16 December, BouncyCastle was 2 to 3 times faster than
  JDK 18; that was not repeated. Re-measure on JDK 21 or later before choosing the production JDK.
- **A hardware security module changes the picture again.** Signing happens in the HSM, so its
  throughput limit applies instead.
- **ES256 against PS256.** PS256 was faster here. In the 16 December run, on a busy laptop, it was slower.
  Measure both on your own JDK before you choose for speed.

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
