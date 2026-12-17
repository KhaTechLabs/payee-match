package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import java.util.Locale;
import java.util.function.Function;

/**
 * Shows how the metrics move as the match or close-match threshold changes.
 *
 * @author Navjyot Joshi
 */
public final class ThresholdSweep {

  private static final String HEADER =
      "| %s | FAR | FRR | False close | Friction |%n|---|---|---|---|---|%n";

  private ThresholdSweep() {}

  /** Markdown table with one row per match threshold, close threshold fixed. */
  public static String run(
      Function<MatchConfig, PayeeMatcher> matcherFactory,
      PairDataset dataset,
      double closeThreshold,
      double... matchThresholds) {
    return run(matcherFactory, dataset, null, closeThreshold, matchThresholds);
  }

  /**
   * Same as {@link #run(Function, PairDataset, double, double...)} but forcing an account type for
   * every pair, or using the labels when {@code typeOverride} is null.
   */
  public static String run(
      Function<MatchConfig, PayeeMatcher> matcherFactory,
      PairDataset dataset,
      AccountType typeOverride,
      double closeThreshold,
      double... matchThresholds) {
    StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, HEADER, "Match threshold"));
    for (double t : matchThresholds) {
      MatchConfig config = MatchConfig.defaults().withThresholds(t, closeThreshold);
      row(sb, t, AccuracyRunner.run(matcherFactory.apply(config), dataset, typeOverride));
    }
    return sb.toString();
  }

  /** Markdown table with one row per close-match threshold, match threshold fixed. */
  public static String runClose(
      Function<MatchConfig, PayeeMatcher> matcherFactory,
      PairDataset dataset,
      double matchThreshold,
      double... closeThresholds) {
    StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, HEADER, "Close threshold"));
    for (double c : closeThresholds) {
      MatchConfig config = MatchConfig.defaults().withThresholds(matchThreshold, c);
      row(sb, c, AccuracyRunner.run(matcherFactory.apply(config), dataset, null));
    }
    return sb.toString();
  }

  private static void row(StringBuilder sb, double threshold, AccuracyReport r) {
    sb.append(
        String.format(
            Locale.ROOT,
            "| %.2f | %.3f%% | %.3f%% | %.2f%% | %.2f%% |%n",
            threshold,
            r.far() * 100,
            r.frr() * 100,
            r.falseClose() * 100,
            r.friction() * 100));
  }
}
