package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * European spellings: umlauts written out as two letters, Greek and Cyrillic transliteration, and
 * the EPC recommendation that a surname given alone is a close match.
 *
 * @author Navjyot Joshi
 */
class EuropeanNamesTest {

  private static final RulePack UK = RulePack.classpath("uk");
  private static final PayeeMatcher DEFAULTS =
      PayeeMatcher.builder().rulePack(UK).config(MatchConfig.defaults()).build();
  private static final PayeeMatcher EPC =
      PayeeMatcher.builder().rulePack(UK).config(MatchConfig.epcRecommendations()).build();

  private static MatchResult person(PayeeMatcher m, String submitted, String registered) {
    return m.evaluate(MatchRequest.of(submitted, registered, AccountType.PERSONAL, "GB"));
  }

  private static void assertOutcome(
      MatchOutcome expected, ReasonCode reason, String submitted, String registered) {
    MatchResult r = person(DEFAULTS, submitted, registered);
    assertEquals(expected, r.outcome(), submitted + " / " + registered + ": " + r);
    if (reason != null) {
      assertTrue(r.reasonCodes().contains(reason), submitted + " / " + registered + ": " + r);
    }
  }

  @Test
  void umlautsWrittenOutAsTwoLettersMatch() {
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Juergen Mueller", "Jürgen Müller");
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Jürgen Müller", "Juergen Mueller");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Bjoern Krause", "Björn Krause");
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Soeren Oestergaard", "Søren Østergaard");
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Soren Ostergaard", "Søren Østergaard");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Aasa Lind", "Åsa Lind");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Asa Lind", "Åsa Lind");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Kari Sather", "Kari Sæther");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Kari Saether", "Kari Sæther");
  }

  @Test
  void theSamiLetterTWithStrokeIsReadAsT() {
    // EPC217-08 conversion table: U+0166 and U+0167 convert to T and t. The letter was once
    // dropped.
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Mika Tt", "Mika Ŧt");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Mika Ŧt", "Mika Tt");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.DIACRITIC_FOLDED, "Mika Tott", "Mika Toŧt");
    assertEquals("Mika Tt", LatinText.toLatin("Mika Ŧt"));
  }

  @Test
  void givenNameAbbreviatedWithTheOrdinalSignReadsAsAnInitial() {
    for (String typed : List.of("Mª José Pérez", "M.ª José Pérez", "Mª. José Pérez")) {
      MatchResult r = person(EPC, typed, "María José Pérez");
      assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), typed + ": " + r);
      assertTrue(r.reasonCodes().contains(ReasonCode.INITIAL_EXPANSION), typed + ": " + r);
    }
    // After a digit the sign stays the letter a, as Unicode compatibility reads it.
    assertEquals(
        List.of("1a", "Planta"), TextNormalizer.tokenize(TextNormalizer.nfkc("1ª Planta")));
  }

  @Test
  void spanishSecondSurnameLeftOutIsACloseMatchUnderTheEpcPreset() {
    MatchResult r = person(EPC, "José García", "José García López");
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.SECOND_SURNAME_OMITTED), r.toString());
    assertFalse(r.reasonCodes().contains(ReasonCode.TOKENS_UNMATCHED), r.toString());
    assertEquals(Optional.of("José García López"), r.matchedName());
    MatchResult accents = person(EPC, "Jose Garcia", "José García López");
    assertEquals(MatchOutcome.CLOSE_MATCH, accents.outcome(), accents.toString());
    MatchResult two = person(EPC, "María José García", "María José García López");
    assertEquals(MatchOutcome.CLOSE_MATCH, two.outcome(), two.toString());
    // Off by default.
    assertEquals(
        MatchOutcome.NO_MATCH, person(DEFAULTS, "José García", "José García López").outcome());
    // The first surname left out already reads as a middle name.
    assertEquals(MatchOutcome.MATCH, person(EPC, "José López", "José García López").outcome());
    // Every other word must be the same: another first name, a typo, or the first name alone.
    assertEquals(MatchOutcome.NO_MATCH, person(EPC, "Ana García", "José García López").outcome());
    assertEquals(MatchOutcome.NO_MATCH, person(EPC, "José Gracia", "José García López").outcome());
    assertEquals(MatchOutcome.NO_MATCH, person(EPC, "José", "José García").outcome());
    assertTrue(MatchConfig.epcRecommendations().secondSurnameOmittedIsCloseMatch());
    assertFalse(MatchConfig.defaults().secondSurnameOmittedIsCloseMatch());
  }

  @Test
  void wordsWithSeveralUmlautsMayMixSpellings() {
    assertOutcome(MatchOutcome.MATCH, null, "Mette Froevaenget", "Mette Frøvænget");
    assertOutcome(MatchOutcome.MATCH, null, "Mette Frovaenget", "Mette Frøvænget");
    assertOutcome(MatchOutcome.MATCH, null, "Mette Frovanget", "Mette Frøvænget");
    assertOutcome(MatchOutcome.MATCH, null, "Jens Skaelskoer", "Jens Skælskør");
    assertOutcome(MatchOutcome.MATCH, null, "Gross Strasse", "Groß Straße");
    assertOutcome(MatchOutcome.CLOSE_MATCH, null, "Mette Froevaengt", "Mette Frøvænget");
    assertTrue(TextNormalizer.umlautEquivalent("frøvænget", "froevaenget"));
    assertFalse(TextNormalizer.umlautEquivalent("frøvænget", "froevaengit"));
    assertFalse(TextNormalizer.umlautEquivalent("muller", "mueller"));
  }

  @Test
  void typedWordMixingScriptsIsASpoofEvenWithoutACounterpart() {
    MatchResult r =
        DEFAULTS.evaluate(
            MatchRequest.of("Acme Hоldings Ltd", "Acme Ltd", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY), r.toString());
    // A whole word in Cyrillic lookalike letters inside a Latin name: "Rent а Pin" with a Cyrillic
    // а.
    MatchResult word =
        DEFAULTS.evaluate(
            MatchRequest.of("Rent а Pin Ltd", "Rent a Pin Ltd", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.NO_MATCH, word.outcome(), word.toString());
    assertTrue(word.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY), word.toString());
    assertTrue(TextNormalizer.writtenOut("beschraenkter", "beschrankter"));
    assertTrue(TextNormalizer.writtenOut("haftungsbeschraenkt", "haftungsbeschrankt"));
    assertFalse(TextNormalizer.writtenOut("beschrankter", "beschrankter"));
    assertFalse(TextNormalizer.writtenOut("beschreenkter", "beschrankter"));
    assertTrue(TextNormalizer.isMixedScript("hоldings"));
    assertFalse(TextNormalizer.isMixedScript("holdings"));
    assertFalse(TextNormalizer.isMixedScript("иван"));
  }

  @Test
  void legalFormInSingleLettersIsNotHiddenByAOneCharacterWordBeforeIt() {
    MatchResult r =
        DEFAULTS.evaluate(
            MatchRequest.of("Harbour Fund 3", "Harbour Fund 3 L.P.", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.SUFFIX_NORMALIZED), r.toString());
    MatchResult initials =
        DEFAULTS.evaluate(MatchRequest.of("HNP", "H.N.P. L.P.", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.MATCH, initials.outcome(), initials.toString());
  }

  @Test
  void twoLetterSpellingWithoutAnUmlautOnEitherSideIsStillATypo() {
    assertOutcome(MatchOutcome.CLOSE_MATCH, ReasonCode.EDIT_DIST_1, "Hans Muller", "Hans Mueller");
  }

  @Test
  void cyrillicAndGreekNamesMatchTheirLatinSpelling() {
    assertOutcome(MatchOutcome.MATCH, ReasonCode.TRANSLITERATED, "Ivan Petrov", "Иван Петров");
    assertOutcome(MatchOutcome.MATCH, ReasonCode.TRANSLITERATED, "Иван Петров", "Ivan Petrov");
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.TRANSLITERATED, "Georgi Dimitrov", "Георги Димитров");
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.TRANSLITERATED, "Zhivko Shtilianov", "Живко Щилианов");
    assertOutcome(
        MatchOutcome.MATCH,
        ReasonCode.TRANSLITERATED,
        "Georgios Papadopoulos",
        "Γεώργιος Παπαδόπουλος");
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.TRANSLITERATED, "Evangelos Nikolaou", "Ευάγγελος Νικολάου");
    assertOutcome(
        MatchOutcome.MATCH, ReasonCode.TRANSLITERATED, "ΓΙΑΝΝΗΣ ΚΩΣΤΑΣ", "Giannis Kostas");
  }

  @Test
  void anotherRomanisationIsACloseMatch() {
    assertOutcome(
        MatchOutcome.CLOSE_MATCH, ReasonCode.EDIT_DIST_1, "Sergej Ivanov", "Сергей Иванов");
  }

  @Test
  void aCyrillicLetterInsideALatinNameIsStillALookalike() {
    // The o of Petrov is Cyrillic: a mixed word is never transliterated.
    assertOutcome(
        MatchOutcome.NO_MATCH, ReasonCode.HOMOGLYPH_PENALTY, "Ivan Petrоv", "Ivan Petrov");
  }

  @Test
  void aWholeCyrillicWordImitatingALatinOneIsALookalike() {
    // Сосо reads as Coco but transliterates as soso.
    assertOutcome(MatchOutcome.NO_MATCH, ReasonCode.HOMOGLYPH_PENALTY, "Anna Сосо", "Anna Coco");
  }

  @Test
  void transliterationKeepsLettersWithoutAnEntry() {
    assertEquals("zh", TextNormalizer.transliterate("ӂ"));
    assertEquals("ou", TextNormalizer.transliterate("ου"));
    assertEquals("oy", TextNormalizer.transliterate("οϋ"));
    assertEquals("ng", TextNormalizer.transliterate("γγ"));
    assertNull(TextNormalizer.transliterate("smith"));
    assertNull(TextNormalizer.transliterate("pеtrov"));
    assertNull(TextNormalizer.transliterate("αж"));
    assertNull(TextNormalizer.transliterate("123"));
    assertEquals(List.of("ood", "eood"), TextNormalizer.normalizedTokens("ООД ЕООД"));
    assertNull(TextNormalizer.expand("muller"));
    assertNull(TextNormalizer.expand("lefèvre"));
    assertEquals("muellerstrasse", TextNormalizer.expand("müllerstraße"));
  }

  @Test
  void namesAreWrittenInLatinLettersKeepingCapitals() {
    assertEquals("Jurgen Muller", LatinText.toLatin("Jürgen Müller"));
    assertEquals("STRASSE 5", LatinText.toLatin("STRAẞE 5"));
    assertEquals("Lukasz Lodz", LatinText.toLatin("Łukasz Łódź"));
    assertEquals("AEro McDonald & Son", LatinText.toLatin("Ærø McDonald & Søn"));
    assertEquals("Ivan Petrov", LatinText.toLatin("Иван Петров"));
    assertEquals("GIANNIS KOSTAS", LatinText.toLatin("ΓΙΑΝΝΗΣ ΚΩΣΤΑΣ"));
    assertEquals("Evangelos", LatinText.toLatin("Ευάγγελος"));
    assertEquals("e", LatinText.toLatin("é"));
  }

  @Test
  void surnameAloneIsACloseMatchUnderTheEpcRecommendations() {
    MatchResult epc = person(EPC, "Dupont", "Jean Dupont");
    assertEquals(MatchOutcome.CLOSE_MATCH, epc.outcome(), epc.toString());
    assertTrue(epc.reasonCodes().contains(ReasonCode.SURNAME_ONLY));
    assertEquals(Optional.of("Jean Dupont"), epc.matchedName());
    assertTrue(epc.score() >= MatchConfig.epcRecommendations().closeMatchThreshold());

    MatchResult titled = person(EPC, "Mr Dupont", "Jean Dupont");
    assertEquals(MatchOutcome.CLOSE_MATCH, titled.outcome(), titled.toString());

    MatchResult compound = person(EPC, "Jones", "Anna Smith-Jones");
    assertEquals(MatchOutcome.CLOSE_MATCH, compound.outcome(), compound.toString());

    MatchResult byDefault = person(DEFAULTS, "Dupont", "Jean Dupont");
    assertEquals(MatchOutcome.NO_MATCH, byDefault.outcome(), byDefault.toString());
    assertFalse(byDefault.reasonCodes().contains(ReasonCode.SURNAME_ONLY));
  }

  @Test
  void firstNameAloneOrAnotherSurnameIsNotASurnameMatch() {
    for (String[] pair :
        new String[][] {
          {"Jean", "Jean Dupont"},
          {"Durand", "Jean Dupont"},
          {"Dupont", "Dupont"},
          {"Smith", "Smith Jones"},
          {"Dupоnt", "Jean Dupont"}
        }) {
      MatchResult r = person(EPC, pair[0], pair[1]);
      assertFalse(r.reasonCodes().contains(ReasonCode.SURNAME_ONLY), pair[0] + ": " + r);
    }
    assertEquals(MatchOutcome.NO_MATCH, person(EPC, "Jean", "Jean Dupont").outcome());
  }

  @Test
  void epcRecommendationsLetAReliableTradeNameMatch() {
    MatchResult r =
        EPC.evaluate(
            MatchRequest.of(
                "Joe's Cafe", "Joseph Smith t/a Joe's Cafe", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.TRADING_NAME_MATCH));
  }
}
