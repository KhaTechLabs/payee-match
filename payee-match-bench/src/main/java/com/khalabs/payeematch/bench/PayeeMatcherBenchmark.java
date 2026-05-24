package com.khalabs.payeematch.bench;

import com.khalabs.payeematch.core.AccountType;
import com.khalabs.payeematch.core.MatchLimits;
import com.khalabs.payeematch.core.MatchRequest;
import com.khalabs.payeematch.core.MatchResult;
import com.khalabs.payeematch.core.PayeeMatcher;
import com.khalabs.payeematch.core.RulePack;
import com.khalabs.payeematch.testkit.LabeledPair;
import com.khalabs.payeematch.testkit.SyntheticDataset;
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
}
