package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;

/**
 * Curated UK edge cases. Every case must also carry non-empty, stable reason codes.
 *
 * @author Navjyot Joshi
 */
class GoldenCasesTest {

  private static final Pattern PLUS = Pattern.compile("\\+");

  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

  @ParameterizedTest(name = "{0}")
  @CsvFileSource(
      resources = "/golden/uk-golden-cases.csv",
      delimiter = ';',
      numLinesToSkip = 1,
      ignoreLeadingAndTrailingWhitespace = false)
  void goldenCase(
      String category,
      String submitted,
      String registered,
      AccountType type,
      MatchOutcome expected,
      String requiredReasons) {
    MatchResult result = MATCHER.evaluate(MatchRequest.of(submitted, registered, type, "GB"));

    assertEquals(expected, result.outcome(), () -> category + " -> " + result);
    assertFalse(result.reasonCodes().isEmpty(), "reason codes must never be empty");
    Set<ReasonCode> required = EnumSet.noneOf(ReasonCode.class);
    for (String code : PLUS.splitAsStream(requiredReasons.trim()).toList()) {
      required.add(ReasonCode.valueOf(code));
    }
    assertTrue(
        result.reasonCodes().containsAll(required),
        () -> category + ": expected " + required + " in " + result.reasonCodes());
    assertEquals("uk@0.1.0", result.ruleSetVersion());
  }
}
