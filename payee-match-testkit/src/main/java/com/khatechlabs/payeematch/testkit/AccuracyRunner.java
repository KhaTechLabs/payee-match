package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchOutcome;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.ReasonCode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs a matcher over a dataset and aggregates an {@link AccuracyReport}.
 *
 * @author Navjyot Joshi
 */
public final class AccuracyRunner {

  private static final int MAX_SAMPLES_PER_KIND = 25;

  private AccuracyRunner() {}

  /**
   * Evaluates every pair.
   *
   * @param typeOverride account type to use for every pair instead of the labelled one (for example
   *     UNKNOWN to measure that mode), or null to use the labels
   */
  public static AccuracyReport run(
      PayeeMatcher matcher, PairDataset dataset, AccountType typeOverride) {
    AccuracyReport.Stats overall = AccuracyReport.Stats.EMPTY;
    Map<Expectation, AccuracyReport.Stats> byExpectation = new EnumMap<>(Expectation.class);
    Map<String, AccuracyReport.Stats> byCategory = new HashMap<>();
    Map<String, AccuracyReport.Stats> byOrigin = new HashMap<>();
    Map<ReasonCode, Integer> reasons = new EnumMap<>(ReasonCode.class);
    Map<String, Integer> sampleCounts = new HashMap<>();
    List<AccuracyReport.Failure> failures = new ArrayList<>();
    int emptyReasons = 0;

    for (LabeledPair pair : dataset.pairs()) {
      AccountType type = typeOverride != null ? typeOverride : pair.type();
      MatchResult result =
          matcher.evaluate(
              MatchRequest.of(pair.submitted(), pair.registered(), type, pair.country()));
      MatchOutcome outcome = result.outcome();
      String failureKind = failureKind(pair.expectation(), outcome);
      boolean failed = failureKind != null;

      overall = overall.add(outcome, failed);
      byExpectation.merge(
          pair.expectation(),
          AccuracyReport.Stats.EMPTY.add(outcome, failed),
          (a, b) -> a.add(outcome, failed));
      byCategory.merge(
          pair.category(),
          AccuracyReport.Stats.EMPTY.add(outcome, failed),
          (a, b) -> a.add(outcome, failed));
      if (pair.expectation().sameEntity() && !pair.origin().isEmpty()) {
        byOrigin.merge(
            pair.origin(),
            AccuracyReport.Stats.EMPTY.add(outcome, failed),
            (a, b) -> a.add(outcome, failed));
      }
      if (result.reasonCodes().isEmpty()) {
        emptyReasons++;
      }
      for (ReasonCode code : result.reasonCodes()) {
        reasons.merge(code, 1, Integer::sum);
      }
      if (failed && sampleCounts.merge(failureKind, 1, Integer::sum) <= MAX_SAMPLES_PER_KIND) {
        failures.add(
            new AccuracyReport.Failure(
                failureKind, pair, outcome, result.score(), result.reasonCodes()));
      }
    }
    return new AccuracyReport(
        dataset.name(),
        dataset.provenance(),
        typeOverride == null ? "as labelled" : "forced " + typeOverride,
        overall,
        byExpectation,
        AccuracyReport.sorted(byCategory),
        AccuracyReport.sorted(byOrigin),
        reasons,
        emptyReasons,
        AccuracyReport.copy(failures));
  }

  private static String failureKind(Expectation expectation, MatchOutcome outcome) {
    return switch (expectation) {
      case MATCH_REQUIRED -> outcome != MatchOutcome.MATCH ? "TRIVIAL_MISS" : null;
      case MATCH_OR_CLOSE -> outcome == MatchOutcome.NO_MATCH ? "FALSE_REJECT" : null;
      case NEVER_MATCH -> outcome == MatchOutcome.MATCH ? "FALSE_ACCEPT" : null;
      case NO_MATCH_REQUIRED -> outcome != MatchOutcome.NO_MATCH ? "SPOOF_LEAK" : null;
    };
  }
}
