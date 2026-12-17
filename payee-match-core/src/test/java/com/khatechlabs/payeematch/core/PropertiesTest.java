package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/**
 * Rules that must hold for any input. jqwik generates the inputs and, on failure, shrinks them to
 * the smallest counterexample.
 *
 * @author Navjyot Joshi
 */
class PropertiesTest {

  // A separately built matcher, to show results do not depend on the instance.
  private static final PayeeMatcher SECOND =
      PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

  private static MatchResult evaluate(String submitted, String registered, AccountType type) {
    return MATCHER.evaluate(MatchRequest.of(submitted, registered, type, "GB"));
  }

  // --- generators -------------------------------------------------------------------------------

  /** A word of plain letters, capitalised, as a payer would type it. */
  private static Arbitrary<String> word() {
    return Arbitraries.strings()
        .withCharRange('a', 'z')
        .ofMinLength(2)
        .ofMaxLength(10)
        .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1));
  }

  /** One to four words, occasionally joined by a hyphen. */
  @Provide
  Arbitrary<String> names() {
    return Combinators.combine(word().list().ofMinSize(1).ofMaxSize(4), Arbitraries.integers())
        .as(
            (words, seed) -> {
              StringBuilder sb = new StringBuilder(words.get(0));
              for (int i = 1; i < words.size(); i++) {
                sb.append((seed >> i & 1) == 0 ? " " : "-").append(words.get(i));
              }
              return sb.toString();
            });
  }

  /**
   * Any text within the default limits, including symbols, other scripts and control characters.
   */
  @Provide
  Arbitrary<String> anyText() {
    return Arbitraries.strings().all().ofMinLength(1).ofMaxLength(60).filter(s -> !s.isBlank());
  }

  // --- properties -------------------------------------------------------------------------------

  @Property
  void nameAlwaysMatchesItself(@ForAll("names") String name, @ForAll AccountType type) {
    MatchResult r = evaluate(name, name, type);
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
  }

  @Property
  void letterCaseNeverChangesTheResult(
      @ForAll("names") String submitted, @ForAll("names") String registered) {
    MatchResult typed = evaluate(submitted, registered, AccountType.PERSONAL);
    MatchResult lower =
        evaluate(submitted.toLowerCase(Locale.ROOT), registered, AccountType.PERSONAL);
    assertEquals(typed.outcome(), lower.outcome(), typed + " vs " + lower);
    assertEquals(typed.score(), lower.score(), 1e-9);
  }

  @Property
  void extraSpacesAndPunctuationNeverChangeTheResult(
      @ForAll("names") String submitted, @ForAll("names") String registered) {
    String padded = "  " + submitted.replace(" ", "  ,  ") + ". ";
    MatchResult typed = evaluate(submitted, registered, AccountType.PERSONAL);
    MatchResult messy = evaluate(padded, registered, AccountType.PERSONAL);
    assertEquals(typed.outcome(), messy.outcome(), typed + " vs " + messy);
  }

  @Property
  void outcomeAgreesWithScoreAndAlwaysHasReasons(
      @ForAll("anyText") String submitted,
      @ForAll("anyText") String registered,
      @ForAll AccountType type) {
    MatchConfig config = MatchConfig.defaults();
    MatchResult r = evaluate(submitted, registered, type);
    assertFalse(r.reasonCodes().isEmpty(), r.toString());
    assertTrue(r.score() >= 0.0 && r.score() <= 1.0, r.toString());
    switch (r.outcome()) {
      case MATCH -> assertTrue(r.score() >= config.matchThreshold(), r.toString());
      case CLOSE_MATCH ->
          assertTrue(
              r.score() >= config.closeMatchThreshold() && r.score() < config.matchThreshold(),
              r.toString());
      case NO_MATCH -> assertTrue(r.score() < config.closeMatchThreshold(), r.toString());
    }
    assertEquals(r.outcome() == MatchOutcome.CLOSE_MATCH, r.matchedName().isPresent());
  }

  @Property
  void sameRequestAlwaysGivesSameResult(
      @ForAll("anyText") String submitted,
      @ForAll("anyText") String registered,
      @ForAll AccountType type) {
    MatchRequest request = MatchRequest.of(submitted, registered, type, "GB");
    assertEquals(MATCHER.evaluate(request), SECOND.evaluate(request));
  }

  @Property
  void normalisingTwiceChangesNothing(@ForAll("anyText") String text) {
    String once = String.join(" ", TextNormalizer.normalizedTokens(text));
    assertEquals(once, String.join(" ", TextNormalizer.normalizedTokens(once)));
  }

  @Property
  void editDistanceIsSymmetricAndBoundedVersionAgrees(
      @ForAll("names") String a, @ForAll("names") String b, @ForAll @IntRange(max = 4) int limit) {
    int exact = EditDistance.distance(a, b);
    assertEquals(exact, EditDistance.distance(b, a));
    assertEquals(Math.min(exact, limit + 1), EditDistance.distance(a, b, limit));
  }

  @Property
  void wordCountForLimitsAgreesWithTokenizer(@ForAll("anyText") String text) {
    assertEquals(TextNormalizer.pieces(text).size(), TextNormalizer.countWords(text));
  }

  @Property
  void jaroWinklerIsSymmetricAndInRange(@ForAll("names") String a, @ForAll("names") String b) {
    double ab = JaroWinkler.similarity(a, b);
    assertEquals(ab, JaroWinkler.similarity(b, a), 1e-12);
    assertTrue(ab >= 0.0 && ab <= 1.0);
  }
}
