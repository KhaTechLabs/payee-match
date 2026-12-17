package com.khatechlabs.payeematch.bench;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.MatchLimits;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.testkit.EuSyntheticDataset;
import com.khatechlabs.payeematch.testkit.LabeledPair;
import com.khatechlabs.payeematch.testkit.SyntheticDataset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Microbenchmarks of {@link PayeeMatcher#evaluate}. Single thread, so throughput is per core.
 *
 * <p>Run with the GC profiler to see bytes allocated per call: {@code java -cp <classpath>
 * org.openjdk.jmh.Main -prof gc}.
 *
 * @author Navjyot Joshi
 */
@BenchmarkMode({Mode.Throughput, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Thread)
public class PayeeMatcherBenchmark {

  private static final int MIX_SIZE = 4000;

  private PayeeMatcher matcher;
  private MatchRequest[] mix;
  private int cursor;

  // Non-final so the JIT cannot constant-fold the inputs.
  private MatchRequest exactPersonal;
  private MatchRequest nicknamePersonal;
  private MatchRequest businessSuffix;
  private MatchRequest unknownType;
  private MatchRequest worstAllowed;
  private MatchRequest worstAllowedLongWords;

  private PayeeMatcher euMatcher;
  private MatchRequest[] euMix;
  private int euCursor;
  private MatchRequest euUmlautSpelling;
  private MatchRequest euTransliterated;
  private MatchRequest euLegalFormInLetters;
  private MatchRequest euWorstAllowed;

  /** Builds the matcher and the request set once per trial. */
  @Setup(Level.Trial)
  public void setUp() {
    matcher = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

    List<LabeledPair> pairs = SyntheticDataset.of(42, MIX_SIZE).pairs();
    mix = new MatchRequest[pairs.size()];
    for (int i = 0; i < mix.length; i++) {
      LabeledPair p = pairs.get(i);
      mix[i] = MatchRequest.of(p.submitted(), p.registered(), p.type(), p.country());
    }

    exactPersonal = MatchRequest.of("John Smith", "John Smith", AccountType.PERSONAL, "GB");
    nicknamePersonal = MatchRequest.of("Bob Taylor", "Robert Taylor", AccountType.PERSONAL, "GB");
    businessSuffix =
        MatchRequest.of("Acme Tech Ltd", "ACME TECHNOLOGIES LIMITED", AccountType.BUSINESS, "GB");
    unknownType = MatchRequest.of("Dr. Jane Doe", "Jane Doe", "GB");

    MatchLimits limits = MatchLimits.DEFAULT;
    StringBuilder words = new StringBuilder();
    for (int i = 0; i < limits.maxTokens(); i++) {
      words.append((char) ('a' + i % 26)).append(i + 1 < limits.maxTokens() ? " " : "");
    }
    String manyWords = words.toString();
    String holders = String.join(" and ", Collections.nCopies(limits.maxListSize(), "a b"));
    List<String> list = new ArrayList<>(Collections.nCopies(limits.maxListSize(), manyWords));
    worstAllowed =
        MatchRequest.of(holders, manyWords, AccountType.UNKNOWN, "GB")
            .withJointHolders(list)
            .withTradingNames(list);

    String longHeld = String.join(" ", Collections.nCopies(limits.maxTokens(), "abcdef"));
    String longTyped = String.join(" ", Collections.nCopies(limits.maxTokens(), "abcdex"));
    List<String> longList = new ArrayList<>(Collections.nCopies(limits.maxListSize(), longHeld));
    worstAllowedLongWords =
        MatchRequest.of(longTyped, longHeld, AccountType.UNKNOWN, "GB")
            .withJointHolders(longList)
            .withTradingNames(longList);

    euMatcher =
        PayeeMatcher.builder()
            .rulePack(RulePack.classpath("eu"))
            .config(MatchConfig.epcRecommendations())
            .build();
    List<LabeledPair> euPairs = EuSyntheticDataset.of(42, MIX_SIZE).pairs();
    euMix = new MatchRequest[euPairs.size()];
    for (int i = 0; i < euMix.length; i++) {
      LabeledPair p = euPairs.get(i);
      euMix[i] = MatchRequest.of(p.submitted(), p.registered(), p.type(), p.country());
    }
    euUmlautSpelling =
        MatchRequest.of(
            "Mette Froevaenget", "Mette Fr\u00f8v\u00e6nget", AccountType.PERSONAL, "DK");
    euTransliterated =
        MatchRequest.of(
            "Georgios Papadopoulos",
            "\u0393\u03b5\u03ce\u03c1\u03b3\u03b9\u03bf\u03c2"
                + " \u03a0\u03b1\u03c0\u03b1\u03b4\u03cc\u03c0\u03bf\u03c5\u03bb\u03bf\u03c2",
            AccountType.PERSONAL,
            "GR");
    euLegalFormInLetters =
        MatchRequest.of("Exeter Hall 3", "Exeter Hall 3 s.r.o.", AccountType.BUSINESS, "CZ");
    // Every word full of letters with two spellings, against words that only nearly fit them.
    String held =
        String.join(
            " ", Collections.nCopies(limits.maxTokens(), "\u00e5\u00e4\u00f6\u00e5\u00e4\u00f6"));
    String typed = String.join(" ", Collections.nCopies(limits.maxTokens(), "aaaeox"));
    List<String> heldList = new ArrayList<>(Collections.nCopies(limits.maxListSize(), held));
    euWorstAllowed =
        MatchRequest.of(typed, held, AccountType.UNKNOWN, "SE")
            .withJointHolders(heldList)
            .withTradingNames(heldList);
  }

  /** Realistic blend: personal and business, trivial and real variations, differences, spoofs. */
  @Benchmark
  public MatchResult mixedWorkload() {
    cursor = (cursor + 1) % mix.length;
    return matcher.evaluate(mix[cursor]);
  }

  /** Identical short personal names. */
  @Benchmark
  public MatchResult exactPersonal() {
    return matcher.evaluate(exactPersonal);
  }

  /** Nickname match on a personal account. */
  @Benchmark
  public MatchResult nicknamePersonal() {
    return matcher.evaluate(nicknamePersonal);
  }

  /** Business names with abbreviation and legal-form differences. */
  @Benchmark
  public MatchResult businessSuffix() {
    return matcher.evaluate(businessSuffix);
  }

  /** Unknown account type, which evaluates both the personal and the business path. */
  @Benchmark
  public MatchResult unknownAccountType() {
    return matcher.evaluate(unknownType);
  }

  /** The most expensive request the default limits allow. */
  @Benchmark
  public MatchResult worstAllowedRequest() {
    return matcher.evaluate(worstAllowed);
  }

  /**
   * The most expensive request the default limits allow with realistic word lengths: every word six
   * letters and one edit from the other side, so every pair of words is compared in full.
   */
  @Benchmark
  public MatchResult worstAllowedLongWords() {
    return matcher.evaluate(worstAllowedLongWords);
  }

  /** EU blend under the EPC preset: 12 countries, personal and business, variations and spoofs. */
  @Benchmark
  public MatchResult euMixedWorkload() {
    euCursor = (euCursor + 1) % euMix.length;
    return euMatcher.evaluate(euMix[euCursor]);
  }

  /** A word with two umlauts spelled two different ways, compared letter by letter. */
  @Benchmark
  public MatchResult euUmlautSpelling() {
    return euMatcher.evaluate(euUmlautSpelling);
  }

  /** A Greek name against its Latin spelling. */
  @Benchmark
  public MatchResult euTransliterated() {
    return euMatcher.evaluate(euTransliterated);
  }

  /** A Czech legal form written in single letters after a one-character word. */
  @Benchmark
  public MatchResult euLegalFormInLetters() {
    return euMatcher.evaluate(euLegalFormInLetters);
  }

  /** The most expensive request the default limits allow, built from letters with two spellings. */
  @Benchmark
  public MatchResult euWorstAllowedRequest() {
    return euMatcher.evaluate(euWorstAllowed);
  }
}
