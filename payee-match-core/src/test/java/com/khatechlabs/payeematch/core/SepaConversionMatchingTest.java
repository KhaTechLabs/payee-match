package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A name written with the EPC217-08 SEPA conversion table matches the original (EPC matching
 * recommendations v2.0: the responder converts the name it holds the same way before comparing).
 *
 * @author Navjyot Joshi
 */
class SepaConversionMatchingTest {

  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder()
          .rulePack(RulePack.classpath("uk"))
          .config(MatchConfig.epcRecommendations())
          .build();

  private static MatchOutcome outcome(String submitted, String held) {
    return MATCHER.evaluate(MatchRequest.of(submitted, held, AccountType.PERSONAL, "DE")).outcome();
  }

  @Test
  void theTableFormOfAGermanNameMatches() {
    assertEquals(MatchOutcome.MATCH, outcome("Hans Weis", "Hans Weiß"));
    assertEquals(MatchOutcome.MATCH, outcome("Hans Weiss", "Hans Weiß"));
    assertEquals(MatchOutcome.MATCH, outcome("Hans Weiß", "Hans Weis"));
    assertEquals(MatchOutcome.MATCH, outcome("Sven Ostergaard", "Sven Østergård"));
  }

  @Test
  void aLookalikeLetterIsNotMadeALatinOneByTheTable() {
    // Cyrillic "а" (U+0430) in a Latin word: the table turns it into a, but it must not match.
    assertTrue(outcome("Hans Weis".replace('a', 'а'), "Hans Weis") != MatchOutcome.MATCH);
  }

  @Test
  void theTableIsNotUsedUnlessTheConfigurationAsksForIt() {
    PayeeMatcher plain =
        PayeeMatcher.builder()
            .rulePack(RulePack.classpath("uk"))
            .config(MatchConfig.defaults())
            .build();
    assertEquals(
        MatchOutcome.CLOSE_MATCH,
        plain
            .evaluate(MatchRequest.of("Hans Weis", "Hans Weiß", AccountType.PERSONAL, "GB"))
            .outcome());
    assertEquals(false, MatchConfig.defaults().sepaConversionEquivalent());
    assertEquals(true, MatchConfig.epcRecommendations().sepaConversionEquivalent());
  }

  @Test
  void soundAlikeMatchingIsOffUnlessTheConfigurationAsksForIt() {
    PayeeMatcher plain =
        PayeeMatcher.builder()
            .rulePack(RulePack.classpath("uk"))
            .config(MatchConfig.defaults())
            .build();
    assertEquals(
        MatchOutcome.NO_MATCH,
        plain
            .evaluate(MatchRequest.of("Stefan Meier", "Stephan Meier", AccountType.PERSONAL, "GB"))
            .outcome());
    assertEquals(false, MatchConfig.defaults().phoneticMatch());
    assertEquals(true, MatchConfig.epcRecommendations().phoneticMatch());
  }

  @Test
  void theLigatureIjMatchesItsTableForm() {
    assertEquals(MatchOutcome.MATCH, outcome("Winand de Boer", "Wĳnand de Boer"));
    assertEquals(MatchOutcome.MATCH, outcome("Wijnand de Boer", "Wĳnand de Boer"));
  }

  @Test
  void theLetterLWithMiddleDotMatchesItsTableForm() {
    assertEquals(MatchOutcome.MATCH, outcome("Anna Collegi", "Anna Coŀlegi"));
    assertEquals(MatchOutcome.MATCH, outcome("Anna Coŀlegi", "Anna Collegi"));
    assertEquals(MatchOutcome.MATCH, outcome("Anna COĿLEGI", "Anna Collegi"));
  }

  @Test
  void aDifferentNameStillDoesNotMatch() {
    assertTrue(outcome("Hans Weiz", "Hans Weiß") != MatchOutcome.MATCH);
    assertEquals(MatchOutcome.NO_MATCH, outcome("Hans Meier", "Hans Weiß"));
  }

  /** Every Latin letter the table writes as letters matches its table form. */
  @Test
  void everyLetterOfTheTableMatchesItsConversion() throws Exception {
    List<String> wrong = new ArrayList<>();
    int checked = 0;
    try (var in = SepaConversionTable.class.getResourceAsStream("sepa-conversion-table.tsv");
        var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.isEmpty() || line.startsWith("#")) {
          continue;
        }
        int tab = line.indexOf('\t');
        int cp = Integer.parseInt(line.substring(0, tab), 16);
        String letter = new String(Character.toChars(cp));
        String converted = SepaConversionTable.replacement(cp);
        // A Greek or Cyrillic letter inside a Latin word is a lookalike, never a match.
        if (Character.UnicodeScript.of(cp) != Character.UnicodeScript.LATIN
            || !Character.isLetter(cp)
            || !converted.chars().allMatch(Character::isLetter)) {
          continue;
        }
        checked++;
        String held = "Anna Mar" + letter + "ten";
        String sent = "Anna Mar" + converted + "ten";
        if (outcome(sent, held) != MatchOutcome.MATCH) {
          wrong.add(
              String.format("U+%04X %s -> %s: %s", cp, letter, converted, outcome(sent, held)));
        }
      }
    }
    assertTrue(checked > 150, "checked " + checked);
    assertEquals(List.of(), wrong);
  }
}
