package com.khatechlabs.payeematch.core;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * Outcome of a comparison together with its explanation.
 *
 * @param outcome the verdict
 * @param score similarity in [0,1], rounded to four decimals; consistent with the outcome
 * @param reasonCodes why the outcome was reached; never empty
 * @param matchedName registered name to show the payer, present only if the disclosure policy
 *     allows it
 * @param ruleSetVersion identifier and version of the rule pack used, for audit reproducibility
 *
 * @author Navjyot Joshi
 */
public record MatchResult(
    MatchOutcome outcome,
    double score,
    Set<ReasonCode> reasonCodes,
    Optional<String> matchedName,
    String ruleSetVersion) {

  /** Makes the reason codes immutable and ordered. */
  public MatchResult {
    EnumSet<ReasonCode> copy = EnumSet.noneOf(ReasonCode.class);
    copy.addAll(reasonCodes);
    reasonCodes = Collections.unmodifiableSet(copy);
  }
}
