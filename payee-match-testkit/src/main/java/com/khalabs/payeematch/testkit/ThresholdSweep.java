package com.khalabs.payeematch.testkit;

import com.khalabs.payeematch.core.MatchConfig;
import com.khalabs.payeematch.core.PayeeMatcher;
import java.util.Locale;
import java.util.function.Function;

/**
 * Shows how FAR, FRR and friction move as the match threshold changes.
 *
 * @author Navjyot Joshi
 */
public final class ThresholdSweep {

  private ThresholdSweep() {}

  /** Markdown table with one row per match threshold. */
  public static String run(
      Function<MatchConfig, PayeeMatcher> matcherFactory,
      PairDataset dataset,
      double closeThreshold,
      double... matchThresholds) {
    StringBuilder sb = new StringBuilder();
    sb.append("| Match threshold | FAR | FRR | Friction |\n|---|---|---|---|\n");
    for (double t : matchThresholds) {
      MatchConfig config = MatchConfig.defaults().withThresholds(t, closeThreshold);
      AccuracyReport r = AccuracyRunner.run(matcherFactory.apply(config), dataset, null);
      sb.append(
          String.format(
              Locale.ROOT,
              "| %.2f | %.3f%% | %.3f%% | %.2f%% |%n",
              t,
              r.far() * 100,
              r.frr() * 100,
              r.friction() * 100));
    }
    return sb.toString();
  }
}
