package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Limits, hostile and malformed input, worst-case cost, and invariants that must hold for any
 * input.
 *
 * @author Navjyot Joshi
 */
class RobustnessTest {

  private static final RulePack UK = RulePack.classpath("uk");
  private static final PayeeMatcher MATCHER = PayeeMatcher.builder().rulePack(UK).build();

  /** Builds a string from code points, keeping invisible and lookalike characters out of source. */
  private static String cp(int... codePoints) {
    return new String(codePoints, 0, codePoints.length);
  }

  private static MatchRequest req(String submitted, String registered, AccountType type) {
    return MatchRequest.of(submitted, registered, type, "GB");
  }

  // --- limits ----------------------------------------------------------------------------------

  @Test
  void nameAtTheLimitIsAcceptedAndOneOverIsRejected() {
    String atLimit = "a".repeat(MatchLimits.DEFAULT.maxNameLength());
    assertDoesNotThrow(() -> MATCHER.evaluate(req(atLimit, atLimit, AccountType.PERSONAL)));
    assertThrows(
        RequestLimitExceededException.class,
        () -> MATCHER.evaluate(req(atLimit + "a", atLimit, AccountType.PERSONAL)));
    assertThrows(
        RequestLimitExceededException.class,
        () -> MATCHER.evaluate(req(atLimit, atLimit + "a", AccountType.BUSINESS)));
  }

  @Test
  void longWordsOfUmlautsCostLittle() {
    // Read letter by letter with backtracking, "åååå..." against "aaaa...x" took exponential time:
    // 28 letters took 21 seconds. Each such comparison is now bounded by the product of lengths.
    String held = "Anna " + cp(0xE5).repeat(120);
    String typed = "Anna " + "a".repeat(180) + "x";
    assertTimeoutPreemptively(
        Duration.ofSeconds(2),
        () -> {
          MatchResult r = MATCHER.evaluate(req(typed, held, AccountType.PERSONAL));
          assertEquals(MatchOutcome.NO_MATCH, r.outcome());
          MATCHER.evaluate(req(held, typed, AccountType.BUSINESS));
          MATCHER.evaluate(
              req("Acme " + "a".repeat(200) + "x", "Acme Aktiebolag", AccountType.BUSINESS));
        });
    assertTrue(
        TextNormalizer.umlautEquivalent(cp(0xE5).repeat(100), "aa".repeat(50) + "a".repeat(50)));
    assertFalse(TextNormalizer.umlautEquivalent(cp(0xE5).repeat(100), "a".repeat(150) + "x"));
    assertFalse(
        TextNormalizer.writtenOut("ae".repeat(100) + "x", "a".repeat(100) + "x".repeat(1) + "y"));
    assertTrue(TextNormalizer.writtenOut("ae".repeat(60) + "aa".repeat(60), "a".repeat(120)));
  }

  @Test
  void rejectionNeverEchoesTheName() {
    String secret = "SecretCustomerName" + "x".repeat(300);
    RequestLimitExceededException e =
        assertThrows(
            RequestLimitExceededException.class,
            () -> MATCHER.evaluate(req(secret, "John Smith", AccountType.PERSONAL)));
    assertFalse(e.getMessage().contains("SecretCustomerName"), e.getMessage());
    assertTrue(e.getMessage().contains("submittedName"), e.getMessage());
  }

  @Test
  void listsAreBounded() {
    List<String> tooMany = new ArrayList<>();
    for (int i = 0; i <= MatchLimits.DEFAULT.maxListSize(); i++) {
      tooMany.add("Holder " + i);
    }
    MatchRequest joint =
        req("John Smith", "John Smith", AccountType.PERSONAL).withJointHolders(tooMany);
    assertThrows(RequestLimitExceededException.class, () -> MATCHER.evaluate(joint));
    MatchRequest trading = req("Acme", "Acme Ltd", AccountType.BUSINESS).withTradingNames(tooMany);
    assertThrows(RequestLimitExceededException.class, () -> MATCHER.evaluate(trading));

    String longEntry = "b".repeat(MatchLimits.DEFAULT.maxNameLength() + 1);
    MatchRequest longHolder =
        req("John Smith", "John Smith", AccountType.PERSONAL).withJointHolders(List.of(longEntry));
    assertThrows(RequestLimitExceededException.class, () -> MATCHER.evaluate(longHolder));
  }

  @Test
  void limitsAreConfigurable() {
    PayeeMatcher strict =
        PayeeMatcher.builder()
            .rulePack(UK)
            .config(MatchConfig.defaults().withLimits(new MatchLimits(10, 4, 1)))
            .build();
    assertDoesNotThrow(() -> strict.evaluate(req("John", "John", AccountType.PERSONAL)));
    assertThrows(
        RequestLimitExceededException.class,
        () -> strict.evaluate(req("John Smithson", "John Smith", AccountType.PERSONAL)));
    assertThrows(IllegalArgumentException.class, () -> new MatchLimits(0, 1, 1));
    assertThrows(IllegalArgumentException.class, () -> new MatchLimits(10, 1, -1));
  }

  // --- malformed input -------------------------------------------------------------------------

  @Test
  void namesWithoutLettersOrDigitsAreNoMatchNotErrors() {
    for (String junk : new String[] {"!!!", "---", "   -  ", cp(0x200b), cp(0), cp(0x1F600)}) {
      for (AccountType type : AccountType.values()) {
        MatchResult r = MATCHER.evaluate(req(junk, junk, type));
        assertEquals(MatchOutcome.NO_MATCH, r.outcome(), type + " " + junk.length());
        assertFalse(r.reasonCodes().isEmpty());
      }
    }
  }

  @Test
  void unusualUnicodeDoesNotBreakAnything() {
    String[] odd = {
      "J" + cp(0x301) + "ohn Smith", // combining mark on first letter
      cp(0x202e) + "John Smith", // right-to-left override
      "John" + cp(0xa0) + "Smith", // no-break space
      cp(0xfb01) + "na Smith", // ligature
      cp(0x1D409) + "ohn Smith", // mathematical bold J (supplementary plane)
      cp(0x130) + "stanbul Ltd", // dotted capital I
      "John\u0000Smith",
      "O" + cp(0x2019) + "Brien",
    };
    for (String name : odd) {
      for (AccountType type : AccountType.values()) {
        final String candidate = name;
        assertDoesNotThrow(() -> MATCHER.evaluate(req(candidate, "John Smith", type)));
      }
    }
    assertEquals(
        MatchOutcome.MATCH,
        MATCHER
            .evaluate(req("O" + cp(0x2019) + "Brien", "O'Brien", AccountType.PERSONAL))
            .outcome());
  }

  // --- worst-case cost -------------------------------------------------------------------------

  @Test
  void requestsAtEveryLimitFinishQuickly() {
    MatchLimits limits = MatchLimits.DEFAULT;
    // Names with the maximum number of one-letter words, joint names with the maximum holders,
    // and full candidate lists: the worst combination the limits allow.
    String manyWords = words(limits.maxTokens());
    String manyHolders =
        String.join(" and ", java.util.Collections.nCopies(limits.maxListSize(), "a b"));
    List<String> list = new ArrayList<>();
    for (int i = 0; i < limits.maxListSize(); i++) {
      list.add(manyWords);
    }
    MatchRequest heavy =
        MatchRequest.of(manyHolders, manyWords, AccountType.UNKNOWN, "GB")
            .withJointHolders(list)
            .withTradingNames(list);
    assertTimeoutPreemptively(Duration.ofSeconds(3), () -> MATCHER.evaluate(heavy));
  }

  @Test
  void tooManyWordsOrHoldersAreRejected() {
    MatchLimits limits = MatchLimits.DEFAULT;
    String tooManyWords = words(limits.maxTokens() + 1);
    assertThrows(
        RequestLimitExceededException.class,
        () -> MATCHER.evaluate(req(tooManyWords, "John Smith", AccountType.PERSONAL)));
    assertThrows(
        RequestLimitExceededException.class,
        () -> MATCHER.evaluate(req("John Smith", tooManyWords, AccountType.BUSINESS)));

    String tooManyHolders =
        String.join(" and ", java.util.Collections.nCopies(limits.maxListSize() + 1, "a b"));
    assertThrows(
        RequestLimitExceededException.class,
        () -> MATCHER.evaluate(req(tooManyHolders, "John Smith", AccountType.PERSONAL)));
    assertThrows(
        RequestLimitExceededException.class,
        () -> MATCHER.evaluate(req("John Smith", tooManyHolders, AccountType.PERSONAL)));
    // The same text is fine as a business name, where "and" is not a holder separator.
    assertDoesNotThrow(
        () -> MATCHER.evaluate(req("John Smith", "a and b and c and d", AccountType.BUSINESS)));
  }

  private static String words(int count) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < count; i++) {
      sb.append((char) ('a' + i % 26)).append(i + 1 < count ? " " : "");
    }
    return sb.toString();
  }

  // --- invariants over arbitrary input ---------------------------------------------------------

  @Test
  void invariantsHoldForRandomInput() {
    MatchConfig config = MatchConfig.defaults();
    Random random = new Random(20261209L);
    String alphabet =
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ  --&'.,0123456789"
            + cp(0xe9, 0xf8, 0x142, 0x430);
    for (int i = 0; i < 3000; i++) {
      String a = randomName(random, alphabet);
      String b = random.nextInt(4) == 0 ? a : randomName(random, alphabet);
      if (a.isBlank() || b.isBlank()) {
        continue;
      }
      AccountType type = AccountType.values()[random.nextInt(AccountType.values().length)];
      MatchResult r = MATCHER.evaluate(req(a, b, type));

      assertFalse(r.reasonCodes().isEmpty(), "empty reasons for " + i);
      assertTrue(r.score() >= 0.0 && r.score() <= 1.0, "score out of range " + r.score());
      switch (r.outcome()) {
        case MATCH -> assertTrue(r.score() >= config.matchThreshold(), "MATCH below threshold");
        case CLOSE_MATCH ->
            assertTrue(
                r.score() >= config.closeMatchThreshold() && r.score() < config.matchThreshold(),
                "CLOSE outside band: " + r.score());
        case NO_MATCH -> assertTrue(r.score() < config.closeMatchThreshold(), "NO_MATCH too high");
      }
      assertEquals(r, MATCHER.evaluate(req(a, b, type)), "not deterministic for " + i);
    }
  }

  @Test
  void identicalNamesNeverScoreBelowMatchOnTheTypedPath() {
    Random random = new Random(7L);
    String alphabet = "abcdefghijklmnopqrstuvwxyz ";
    for (int i = 0; i < 1000; i++) {
      String name = randomName(random, alphabet).strip();
      if (name.isBlank() || TextNormalizer.tokenize(name).isEmpty()) {
        continue;
      }
      MatchResult r = MATCHER.evaluate(req(name, name, AccountType.PERSONAL));
      assertEquals(MatchOutcome.MATCH, r.outcome(), "identical names must match: " + name);
    }
  }

  private static String randomName(Random random, String alphabet) {
    int length = 1 + random.nextInt(40);
    StringBuilder sb = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
    }
    return sb.toString();
  }
}
