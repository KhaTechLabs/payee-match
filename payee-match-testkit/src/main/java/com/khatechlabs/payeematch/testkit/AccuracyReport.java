package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.MatchOutcome;
import com.khatechlabs.payeematch.core.ReasonCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

/**
 * Aggregated accuracy results of one run of an engine over one dataset.
 *
 * @author Navjyot Joshi
 */
public final class AccuracyReport {

  /** Outcome counts for a group of pairs; {@code failures} counts pairs that broke expectations. */
  public record Stats(int total, int match, int close, int noMatch, int failures) {

    static final Stats EMPTY = new Stats(0, 0, 0, 0, 0);

    /** Fraction of the group, 0 when empty. */
    public double rate(int count) {
      return total == 0 ? 0.0 : (double) count / total;
    }

    Stats add(MatchOutcome outcome, boolean failed) {
      return new Stats(
          total + 1,
          match + (outcome == MatchOutcome.MATCH ? 1 : 0),
          close + (outcome == MatchOutcome.CLOSE_MATCH ? 1 : 0),
          noMatch + (outcome == MatchOutcome.NO_MATCH ? 1 : 0),
          failures + (failed ? 1 : 0));
    }
  }

  /** A pair that broke its expectation. */
  public record Failure(
      String kind, LabeledPair pair, MatchOutcome outcome, double score, Set<ReasonCode> reasons) {}

  private final String datasetName;
  private final String provenance;
  private final String typeMode;
  private final Stats overall;
  private final Map<Expectation, Stats> byExpectation;
  private final Map<String, Stats> byCategory;
  private final Map<String, Stats> sameEntityByOrigin;
  private final Map<ReasonCode, Integer> reasonCounts;
  private final int emptyReasonCount;
  private final List<Failure> failures;

  AccuracyReport(
      String datasetName,
      String provenance,
      String typeMode,
      Stats overall,
      Map<Expectation, Stats> byExpectation,
      Map<String, Stats> byCategory,
      Map<String, Stats> sameEntityByOrigin,
      Map<ReasonCode, Integer> reasonCounts,
      int emptyReasonCount,
      List<Failure> failures) {
    this.datasetName = datasetName;
    this.provenance = provenance;
    this.typeMode = typeMode;
    this.overall = overall;
    this.byExpectation = byExpectation;
    this.byCategory = byCategory;
    this.sameEntityByOrigin = sameEntityByOrigin;
    this.reasonCounts = reasonCounts;
    this.emptyReasonCount = emptyReasonCount;
    this.failures = failures;
  }

  public String datasetName() {
    return datasetName;
  }

  public Stats overall() {
    return overall;
  }

  public Map<String, Stats> byCategory() {
    return byCategory;
  }

  public Map<String, Stats> sameEntityByOrigin() {
    return sameEntityByOrigin;
  }

  public int emptyReasonCount() {
    return emptyReasonCount;
  }

  public List<Failure> failures() {
    return failures;
  }

  /** False acceptance: share of different-entity and spoof pairs the engine called MATCH. */
  public double far() {
    int total = exp(Expectation.NEVER_MATCH).total() + exp(Expectation.NO_MATCH_REQUIRED).total();
    int wrong = exp(Expectation.NEVER_MATCH).match() + exp(Expectation.NO_MATCH_REQUIRED).match();
    return total == 0 ? 0.0 : (double) wrong / total;
  }

  /** False rejection: share of same-entity pairs the engine called NO_MATCH. */
  public double frr() {
    int wrong =
        exp(Expectation.MATCH_REQUIRED).noMatch() + exp(Expectation.MATCH_OR_CLOSE).noMatch();
    return sameTotal() == 0 ? 0.0 : (double) wrong / sameTotal();
  }

  /** Friction: share of same-entity pairs that were not a clean MATCH (warning or rejection). */
  public double friction() {
    int clean = exp(Expectation.MATCH_REQUIRED).match() + exp(Expectation.MATCH_OR_CLOSE).match();
    return sameTotal() == 0 ? 0.0 : 1.0 - (double) clean / sameTotal();
  }

  /**
   * Share of different-entity pairs returned as CLOSE_MATCH. A close match can disclose the
   * registered name, so this is the rate at which a wrong account may reveal who owns it.
   */
  public double falseClose() {
    Stats s = exp(Expectation.NEVER_MATCH);
    return s.total() == 0 ? 0.0 : s.rate(s.close());
  }

  /** Share of spoof pairs that were not NO_MATCH. */
  public double spoofLeak() {
    Stats s = exp(Expectation.NO_MATCH_REQUIRED);
    return s.total() == 0 ? 0.0 : 1.0 - s.rate(s.noMatch());
  }

  /** Share of trivial-difference pairs that were not MATCH. */
  public double trivialMiss() {
    Stats s = exp(Expectation.MATCH_REQUIRED);
    return s.total() == 0 ? 0.0 : 1.0 - s.rate(s.match());
  }

  /** Largest gap between an origin group's FRR and the overall FRR. */
  public double maxOriginFrrGap() {
    double gap = 0.0;
    for (Stats s : sameEntityByOrigin.values()) {
      gap = Math.max(gap, originFrr(s) - frr());
    }
    return gap;
  }

  /** Metrics to store as a regression baseline. */
  public Properties toBaseline() {
    Properties p = new Properties();
    p.setProperty("far", fmt(far()));
    p.setProperty("frr", fmt(frr()));
    p.setProperty("friction", fmt(friction()));
    p.setProperty("falseClose", fmt(falseClose()));
    for (Map.Entry<String, Stats> e : byCategory.entrySet()) {
      p.setProperty("bad." + e.getKey(), fmt(e.getValue().rate(e.getValue().failures())));
    }
    return p;
  }

  /**
   * Markdown report. Names appear only when {@code includeExamples} is true; leave it off for
   * datasets that contain real personal data.
   */
  public String toMarkdown(boolean includeExamples) {
    StringBuilder sb = new StringBuilder();
    sb.append("# Accuracy report: ").append(datasetName).append("\n\n");
    sb.append("- Provenance: ").append(provenance).append('\n');
    sb.append("- Account type mode: ").append(typeMode).append('\n');
    sb.append("- Pairs: ").append(overall.total()).append("\n\n");
    sb.append("> Labels come from the dataset, not from human review of every pair. Treat these ")
        .append(
            "figures as a regression signal for the data tested, not as real-world accuracy.\n\n");

    sb.append("## Headline\n\n| Metric | Value |\n|---|---|\n");
    sb.append("| False acceptance (FAR) | ").append(pct(far())).append(" |\n");
    sb.append("| False rejection (FRR) | ").append(pct(frr())).append(" |\n");
    sb.append("| Friction (same entity, not clean MATCH) | ")
        .append(pct(friction()))
        .append(" |\n");
    sb.append("| False close (different entity returned CLOSE_MATCH) | ")
        .append(pct(falseClose()))
        .append(" |\n");
    sb.append("| Spoof leak (spoof not NO_MATCH) | ").append(pct(spoofLeak())).append(" |\n");
    sb.append("| Trivial miss (trivial diff not MATCH) | ")
        .append(pct(trivialMiss()))
        .append(" |\n");
    sb.append("| Results with empty reason codes | ").append(emptyReasonCount).append(" |\n");
    sb.append("| Max origin FRR gap vs overall | ").append(pct(maxOriginFrrGap())).append(" |\n\n");

    sb.append("## By category\n\n");
    sb.append("| Category | Pairs | MATCH | CLOSE | NO_MATCH | Broke expectation |\n");
    sb.append("|---|---|---|---|---|---|\n");
    for (Map.Entry<String, Stats> e : byCategory.entrySet()) {
      row(sb, e.getKey(), e.getValue());
    }

    sb.append("\n## Same-entity pairs by origin (fairness view)\n\n");
    sb.append("| Origin | Pairs | MATCH | CLOSE | NO_MATCH | Broke expectation |\n");
    sb.append("|---|---|---|---|---|---|\n");
    for (Map.Entry<String, Stats> e : sameEntityByOrigin.entrySet()) {
      row(sb, e.getKey(), e.getValue());
    }

    sb.append("\n## Reason codes used\n\n| Code | Count |\n|---|---|\n");
    for (Map.Entry<ReasonCode, Integer> e : reasonCounts.entrySet()) {
      sb.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n");
    }

    if (includeExamples && !failures.isEmpty()) {
      sb.append("\n## Failure samples\n\n");
      sb.append("| Kind | Submitted | Registered | Category | Outcome | Score | Reasons |\n");
      sb.append("|---|---|---|---|---|---|---|\n");
      for (Failure f : failures) {
        sb.append("| ").append(f.kind()).append(" | ").append(cell(f.pair().submitted()));
        sb.append(" | ").append(cell(f.pair().registered()));
        sb.append(" | ").append(f.pair().category()).append(" | ").append(f.outcome());
        sb.append(" | ").append(fmt(f.score())).append(" | ").append(f.reasons()).append(" |\n");
      }
    }
    return sb.toString();
  }

  static Map<String, Stats> sorted(Map<String, Stats> in) {
    return new TreeMap<>(in);
  }

  static List<Failure> copy(List<Failure> in) {
    return new ArrayList<>(in);
  }

  private Stats exp(Expectation e) {
    return byExpectation.getOrDefault(e, Stats.EMPTY);
  }

  private int sameTotal() {
    return exp(Expectation.MATCH_REQUIRED).total() + exp(Expectation.MATCH_OR_CLOSE).total();
  }

  private static double originFrr(Stats s) {
    return s.rate(s.noMatch());
  }

  private static String fmt(double v) {
    return String.format(Locale.ROOT, "%.6f", v);
  }

  private static String pct(double v) {
    return String.format(Locale.ROOT, "%.2f%%", v * 100.0);
  }

  private static String cell(String s) {
    return s.replace("|", "\\|");
  }

  private static void row(StringBuilder sb, String name, Stats s) {
    sb.append("| ").append(name).append(" | ").append(s.total());
    sb.append(" | ").append(pct(s.rate(s.match())));
    sb.append(" | ").append(pct(s.rate(s.close())));
    sb.append(" | ").append(pct(s.rate(s.noMatch())));
    sb.append(" | ").append(pct(s.rate(s.failures()))).append(" |\n");
  }
}
