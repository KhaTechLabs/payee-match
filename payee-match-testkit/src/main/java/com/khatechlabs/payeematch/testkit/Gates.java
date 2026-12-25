package com.khatechlabs.payeematch.testkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Pass/fail limits for an {@link AccuracyReport}.
 *
 * @param maxFar maximum false acceptance rate
 * @param maxFrr maximum false rejection rate
 * @param maxSpoofLeak maximum share of spoof pairs that are not NO_MATCH
 * @param maxTrivialMiss maximum share of trivial-difference pairs that are not MATCH
 * @param maxOriginFrrGap maximum gap between any origin's FRR and the overall FRR; use {@link
 *     Double#POSITIVE_INFINITY} to report without enforcing
 * @param regressionTolerance how much a category's failure rate may exceed its baseline
 * @param maxFalseClose maximum share of different-entity pairs returned as CLOSE_MATCH; use {@link
 *     Double#POSITIVE_INFINITY} to report without enforcing
 *
 * @author Navjyot Joshi
 */
public record Gates(
    double maxFar,
    double maxFrr,
    double maxSpoofLeak,
    double maxTrivialMiss,
    double maxOriginFrrGap,
    double regressionTolerance,
    double maxFalseClose) {

  /** FAR below 0.1%, FRR below 1.5%, no spoof leaks, fairness reported but not enforced. */
  public static Gates defaults() {
    return new Gates(
        0.001, 0.015, 0.0, 0.01, Double.POSITIVE_INFINITY, 0.005, Double.POSITIVE_INFINITY);
  }

  /** Returns a human-readable list of violated gates; empty means pass. */
  public List<String> check(AccuracyReport report, Properties baseline) {
    List<String> violations = new ArrayList<>();
    limit(violations, "False acceptance (FAR)", report.far(), maxFar);
    limit(violations, "False rejection (FRR)", report.frr(), maxFrr);
    limit(violations, "Spoof leak", report.spoofLeak(), maxSpoofLeak);
    limit(violations, "Trivial miss", report.trivialMiss(), maxTrivialMiss);
    limit(violations, "Origin FRR gap", report.maxOriginFrrGap(), maxOriginFrrGap);
    limit(violations, "False close", report.falseClose(), maxFalseClose);
    if (report.emptyReasonCount() > 0) {
      violations.add(report.emptyReasonCount() + " results had empty reason codes");
    }
    if (baseline != null) {
      for (Map.Entry<String, AccuracyReport.Stats> e : report.byCategory().entrySet()) {
        String key = "bad." + e.getKey();
        String stored = baseline.getProperty(key);
        double now = e.getValue().rate(e.getValue().failures());
        if (stored != null && now > Double.parseDouble(stored) + regressionTolerance) {
          violations.add(
              String.format(
                  Locale.ROOT,
                  "Regression in category '%s': %.2f%% now vs %.2f%% baseline",
                  e.getKey(),
                  now * 100,
                  Double.parseDouble(stored) * 100));
        }
      }
    }
    return violations;
  }

  private static void limit(List<String> out, String name, double value, double max) {
    if (value > max) {
      out.add(
          String.format(
              Locale.ROOT, "%s %.3f%% exceeds limit %.3f%%", name, value * 100, max * 100));
    }
  }
}
