package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Behavioural tests of {@link PayeeMatcher}: outcomes, configuration, account types and guards.
 *
 * @author Navjyot Joshi
 */
class PayeeMatcherTest {

  private static final RulePack UK = RulePack.classpath("uk");

  private static PayeeMatcher matcher(MatchConfig config) {
    return PayeeMatcher.builder().rulePack(UK).config(config).build();
  }

  private static MatchRequest person(String submitted, String registered) {
    return MatchRequest.of(submitted, registered, AccountType.PERSONAL, "GB");
  }

  @Test
  void scoreIsConsistentWithOutcome() {
    MatchConfig config = MatchConfig.defaults();
    PayeeMatcher m = matcher(config);

    MatchResult close = m.evaluate(person("Bob Taylor", "Robert Taylor"));
    assertEquals(MatchOutcome.CLOSE_MATCH, close.outcome());
    assertTrue(close.score() < config.matchThreshold(), "capped score stays below match threshold");
    assertTrue(close.score() >= config.closeMatchThreshold());

    MatchResult none = m.evaluate(person("David Smith", "Michael Smith"));
    assertEquals(MatchOutcome.NO_MATCH, none.outcome());
    assertTrue(none.score() < config.closeMatchThreshold());
  }

  @Test
  void deterministic() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    MatchRequest r = person("J. A. Smith", "John Andrew Smith");
    assertEquals(m.evaluate(r), m.evaluate(r));
  }

  @Test
  void disclosesRegisteredNameOnlyOnCloseMatchWhenAllowed() {
    MatchRequest r = person("Bob Taylor", "Robert Taylor");

    MatchResult disclosed = matcher(MatchConfig.defaults()).evaluate(r);
    assertEquals(Optional.of("Robert Taylor"), disclosed.matchedName());

    MatchResult hidden =
        matcher(MatchConfig.defaults().withDisclosurePolicy(DisclosurePolicy.never())).evaluate(r);
    assertEquals(Optional.empty(), hidden.matchedName());

    MatchResult exact =
        matcher(MatchConfig.defaults()).evaluate(person("Robert Taylor", "Robert Taylor"));
    assertEquals(Optional.empty(), exact.matchedName(), "no name is returned on a full match");
  }

  @Test
  void singleJointHolderRuleIsConfigurable() {
    MatchRequest r = person("Sarah Jenkins", "David Jenkins & Sarah Jenkins");
    assertEquals(MatchOutcome.MATCH, matcher(MatchConfig.defaults()).evaluate(r).outcome());
    assertEquals(
        MatchOutcome.CLOSE_MATCH,
        matcher(MatchConfig.defaults().withSingleJointHolderCanMatch(false)).evaluate(r).outcome());
  }

  @Test
  void separateJointHoldersAndTradingNamesAreCandidates() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    MatchRequest joint =
        person("Sarah Jenkins", "David Jenkins").withJointHolders(List.of("Sarah Jenkins"));
    assertEquals(MatchOutcome.MATCH, m.evaluate(joint).outcome());

    MatchRequest trading =
        MatchRequest.of("Joes Cafe", "Joseph Smith", AccountType.BUSINESS, "GB")
            .withTradingNames(List.of("Joe's Cafe"));
    MatchResult r = m.evaluate(trading);
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome());
    assertTrue(r.reasonCodes().contains(ReasonCode.TRADING_NAME_MATCH));
  }

  @Test
  void tradingNameMayMatchWhenConfigured() {
    MatchConfig config = new MatchConfig(0.92, 0.78, true, true, DisclosurePolicy.defaults());
    MatchResult r =
        matcher(config)
            .evaluate(
                MatchRequest.of(
                    "Joe's Cafe", "Joseph Smith t/a Joe's Cafe", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.MATCH, r.outcome());
  }

  @Test
  void thresholdsAreOverridable() {
    MatchRequest r = person("Jhon Smith", "John Smith");
    assertEquals(MatchOutcome.CLOSE_MATCH, matcher(MatchConfig.defaults()).evaluate(r).outcome());
    assertEquals(
        MatchOutcome.NO_MATCH,
        matcher(MatchConfig.defaults().withThresholds(0.99, 0.98)).evaluate(r).outcome());
  }

  @Test
  void unknownCountryFallsBackToGenericPack() {
    PayeeMatcher m = PayeeMatcher.builder().rulePack(UK).build();
    MatchResult r =
        m.evaluate(MatchRequest.of("John Smith", "John Smith", AccountType.PERSONAL, "ZZ"));
    assertEquals(MatchOutcome.MATCH, r.outcome());
    assertEquals("generic@0", r.ruleSetVersion());
  }

  @Test
  void rejectsInvalidInput() {
    assertThrows(
        IllegalArgumentException.class,
        () -> MatchRequest.of(" ", "John Smith", AccountType.PERSONAL, "GB"));
    assertThrows(
        IllegalArgumentException.class,
        () -> MatchRequest.of("John Smith", "", AccountType.PERSONAL, "GB"));
    assertThrows(
        IllegalArgumentException.class, () -> MatchConfig.defaults().withThresholds(0.5, 0.6));
  }

  @Test
  void veryLongNamesDoNotBlowUp() {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 30; i++) {
      sb.append("Name").append(i).append(' ');
    }
    MatchResult r =
        matcher(MatchConfig.defaults())
            .evaluate(MatchRequest.of(sb.toString(), sb.toString(), AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.MATCH, r.outcome());
  }

  @Test
  void accountTypeDefaultsToUnknown() {
    assertEquals(
        AccountType.UNKNOWN, MatchRequest.of("John Smith", "John Smith", "GB").accountType());
    assertEquals(
        AccountType.UNKNOWN,
        new MatchRequest("John Smith", "John Smith", null, "GB", null, null).accountType());
  }

  @Test
  void unknownTypeTakesTheBetterOfBothPaths() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    for (String[] pair :
        new String[][] {
          {"Dr. Jane Doe", "Jane Doe"},
          {"Acme Tech Ltd", "ACME TECHNOLOGIES LIMITED"},
          {"Bob Taylor", "Robert Taylor"},
          {"Sarah Jenkins", "David Jenkins & Sarah Jenkins"},
          {"PayPal", "PayPal Security Team"}
        }) {
      MatchResult personal =
          m.evaluate(MatchRequest.of(pair[0], pair[1], AccountType.PERSONAL, "GB"));
      MatchResult business =
          m.evaluate(MatchRequest.of(pair[0], pair[1], AccountType.BUSINESS, "GB"));
      MatchResult unknown = m.evaluate(MatchRequest.of(pair[0], pair[1], "GB"));
      int best = Math.max(personal.outcome().rank(), business.outcome().rank());
      assertEquals(best, unknown.outcome().rank(), pair[0] + " vs " + pair[1]);
    }
  }

  @Test
  void unknownTypeStillRejectsSpoofing() {
    MatchResult r =
        matcher(MatchConfig.defaults())
            .evaluate(MatchRequest.of("BarcIays Bank", "Barclays Bank PLC", "GB"));
    assertEquals(MatchOutcome.NO_MATCH, r.outcome());
    assertTrue(r.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY));
  }

  /**
   * Institutions often hold names in capitals. There a capital I is the letter i, so spoofs against
   * such names must still be caught: a capital I posing as l, a digit posing as a letter, and a
   * Cyrillic letter, in names with and without an I.
   */
  @Test
  void spoofsAgainstNamesHeldInCapitalsAreCaught() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    String[][] spoofs = {
      {"BrickIey Group Ltd", "BRICKLEY GROUP LTD"},
      {"Snowhil1 Autos Ltd", "SNOWHILL AUTOS LTD"},
      {"Dentones Pr0perties Limited", "DENTONES PROPERTIES LIMITED"},
      {"Manessi" + (char) 0x430 + " Ltd", "MANESSIA LTD"},
      {"J" + (char) 0x43E + "hn Smith", "JOHN SMITH"},
      {"Pr" + (char) 0x456 + "ya Patel", "PRIYA PATEL"},
      // A title-case word starting with a genuine capital I, spoofed elsewhere.
      {"Hydro Inst" + (char) 0x430 + "ll Ltd", "HYDRO INSTALL LTD"},
      {"Logical Imp0rts Ltd", "LOGICAL IMPORTS LTD"},
      // Capital I posing as l inside a word written in capitals.
      {"Mustafa AI Hashimi", "Mustafa Al Hashimi"},
      // A genuine capital I and a capital I posing as l in one word.
      {"ImperiaI Financials Ltd", "IMPERIAL FINANCIALS LTD"},
      // A repeated word, spoofed once.
      {"D" + (char) 0x430 + "vies & Davies Medical Ltd", "DAVIES & DAVIES MEDICAL LTD"},
      // A spoof in one half of a "t/a" name typed in full.
      {"Aquam" + (char) 0x430 + "cs T/A Aquamacs Ltd", "AQUAMACS T/A AQUAMACS LTD"},
    };
    for (String[] s : spoofs) {
      MatchResult r = m.evaluate(MatchRequest.of(s[0], s[1], "GB"));
      assertEquals(MatchOutcome.NO_MATCH, r.outcome(), s[1]);
      assertTrue(r.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY), s[1]);
    }
    // Genuine names in capitals are unaffected, including ones with I and L.
    assertEquals(
        MatchOutcome.MATCH,
        m.evaluate(MatchRequest.of("Brickley Group Ltd", "BRICKLEY GROUP LTD", "GB")).outcome());
    assertEquals(
        MatchOutcome.MATCH,
        m.evaluate(MatchRequest.of("PHILIP ILLINGWORTH", "Philip Illingworth", "GB")).outcome());
    assertEquals(
        MatchOutcome.MATCH,
        m.evaluate(MatchRequest.of("Acme IT Ltd", "ACME IT LTD", "GB")).outcome());
    assertEquals(
        MatchOutcome.MATCH,
        m.evaluate(MatchRequest.of("Hydro Install Ltd", "HYDRO INSTALL LTD", "GB")).outcome());
  }

  @Test
  void disclosureFollowsTheWinningPathForUnknownType() {
    MatchConfig businessOnly =
        MatchConfig.defaults().withDisclosurePolicy(new DisclosurePolicy(false, true));
    PayeeMatcher m = matcher(businessOnly);

    // Only the business path can reach CLOSE_MATCH here (legal-form mismatch).
    MatchResult business = m.evaluate(MatchRequest.of("Acme Ltd", "Acme PLC", "GB"));
    assertEquals(MatchOutcome.CLOSE_MATCH, business.outcome());
    assertEquals(Optional.of("Acme PLC"), business.matchedName());

    // Personal path wins for a nickname match, and personal disclosure is off.
    MatchResult personal = m.evaluate(MatchRequest.of("Bob Taylor", "Robert Taylor", "GB"));
    assertEquals(MatchOutcome.CLOSE_MATCH, personal.outcome());
    assertEquals(Optional.empty(), personal.matchedName());
  }

  @Test
  void lookalikeInsideLegalFormIsRejected() {
    // Cyrillic small ie instead of Latin e in "Limited": the suffix used to be stripped unseen.
    for (AccountType type : AccountType.values()) {
      MatchResult r =
          matcher(MatchConfig.defaults())
              .evaluate(
                  MatchRequest.of(
                      "Acme Foods Limit" + (char) 0x435 + "d", "Acme Foods Limited", type, "GB"));
      assertEquals(MatchOutcome.NO_MATCH, r.outcome(), type.name());
      assertTrue(r.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY), type.name());
    }
    MatchResult digit =
        matcher(MatchConfig.defaults())
            .evaluate(
                MatchRequest.of("Acme Foods 1td", "Acme Foods Ltd", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.NO_MATCH, digit.outcome());
  }

  @Test
  void unknownTypeUsesBusinessPathWhenALegalFormIsPresent() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    // On the personal path "Support" would be a cheap middle name and this would score MATCH.
    MatchResult r =
        m.evaluate(MatchRequest.of("Acme Technologies Support Ltd", "Acme Technologies Ltd", "GB"));
    assertTrue(r.outcome() != MatchOutcome.MATCH, r.toString());
  }

  @Test
  void overlappingNicknamesMatchEitherFormalName() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    assertEquals(
        MatchOutcome.CLOSE_MATCH, m.evaluate(person("Harry Brown", "Henry Brown")).outcome());
    assertEquals(
        MatchOutcome.CLOSE_MATCH, m.evaluate(person("Harry Brown", "Harold Brown")).outcome());
    assertEquals(
        MatchOutcome.NO_MATCH, m.evaluate(person("Henry Brown", "Harold Brown")).outcome());
    assertEquals(
        MatchOutcome.CLOSE_MATCH, m.evaluate(person("Greg Wilson", "Gregory Wilson")).outcome());
  }

  @Test
  void wordsThatOnlyResembleEachOtherWithinOneNameAreNotASpoof() {
    // A capital I is treated as a possible l, so "Iv" and "Lv" share a skeleton. Each word also
    // has an exact twin on the other side, so nothing is spoofed. Found by property testing.
    MatchResult r = matcher(MatchConfig.defaults()).evaluate(person("Iv Lv", "Iv Lv"));
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
  }

  @Test
  void wordThatOnlyLooksLikeALegalFormIsGenuineWhenBothNamesHaveIt() {
    // "Ip" (a surname) looks like the legal form "LP". Found by property testing.
    PayeeMatcher m = matcher(MatchConfig.defaults());
    for (AccountType type : AccountType.values()) {
      for (String name : new String[] {"Kelvin Ip", "Wong & Ip"}) {
        MatchResult r = m.evaluate(MatchRequest.of(name, name, type, "GB"));
        assertEquals(MatchOutcome.MATCH, r.outcome(), name + " " + type + " " + r);
      }
      MatchResult disguised = m.evaluate(MatchRequest.of("Acme Ip", "Acme LP", type, "GB"));
      assertEquals(MatchOutcome.NO_MATCH, disguised.outcome(), type + " " + disguised);
      assertTrue(disguised.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY));
    }
  }

  @Test
  void lookalikeIsCaughtEvenWhenSimilarWordsPairUpCrosswise() {
    // Karim and Karam are one edit apart, so the aligner pairs the words crosswise and the
    // spoofed word never stays unmatched. The lookalike must still be detected.
    MatchResult r =
        matcher(MatchConfig.defaults())
            .evaluate(person("Karim Kar" + (char) 0x430 + "m", "Karim Karam"));
    assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY));
  }

  @Test
  void runTogetherHyphenatedSurnameIsOneEdit() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    for (String[] pair :
        new String[][] {
          {"Salma SmithJones", "Salma Smith-Jones"},
          {"Salma Smith-Jones", "Salma SmithJones"},
          {"Hannah Amelia SmithJones", "Hannah Amelia Smith-Jones"},
        }) {
      MatchResult r = m.evaluate(person(pair[0], pair[1]));
      assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), pair[0] + " | " + r);
      assertTrue(r.reasonCodes().contains(ReasonCode.EDIT_DIST_1), r.toString());
    }
    MatchResult business =
        m.evaluate(
            MatchRequest.of(
                "RollsRoyce Motors Ltd", "Rolls-Royce Motors Ltd", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.CLOSE_MATCH, business.outcome(), business.toString());
  }

  @Test
  void identicalHyphenatedNamesStillMatchCleanly() {
    MatchResult r =
        matcher(MatchConfig.defaults()).evaluate(person("Anna Smith-Jones", "Anna Smith-Jones"));
    assertEquals(MatchOutcome.MATCH, r.outcome());
    assertFalse(r.reasonCodes().contains(ReasonCode.EDIT_DIST_1));
  }

  private static MatchRequest business(String submitted, String registered) {
    return MatchRequest.of(submitted, registered, AccountType.BUSINESS, "GB");
  }

  @Test
  void legalFormMismatchPolicyIsConfigurable() {
    MatchRequest r = business("Acme Trading Ltd", "Acme Trading PLC");
    MatchResult byDefault = matcher(MatchConfig.defaults()).evaluate(r);
    assertEquals(MatchOutcome.CLOSE_MATCH, byDefault.outcome());
    assertTrue(byDefault.reasonCodes().contains(ReasonCode.LEGAL_FORM_MISMATCH));

    MatchResult strict =
        matcher(MatchConfig.defaults().withLegalFormMismatch(MatchOutcome.NO_MATCH)).evaluate(r);
    assertEquals(MatchOutcome.NO_MATCH, strict.outcome());
    assertTrue(strict.score() < MatchConfig.defaults().closeMatchThreshold());

    MatchResult lax =
        matcher(MatchConfig.defaults().withLegalFormMismatch(MatchOutcome.MATCH)).evaluate(r);
    assertEquals(MatchOutcome.MATCH, lax.outcome());
    assertTrue(lax.reasonCodes().contains(ReasonCode.LEGAL_FORM_MISMATCH));
  }

  @Test
  void unmatchedBusinessWordsPolicyIsConfigurable() {
    MatchRequest r = business("Quantum Construction Verification", "Quantum Construction");
    assertEquals(MatchOutcome.CLOSE_MATCH, matcher(MatchConfig.defaults()).evaluate(r).outcome());

    MatchConfig strict = MatchConfig.defaults().withUnmatchedBusinessWords(MatchOutcome.NO_MATCH);
    assertEquals(MatchOutcome.NO_MATCH, matcher(strict).evaluate(r).outcome());

    MatchRequest longer =
        business("Northern Building Services Group", "Northern Building Services");
    assertEquals(
        MatchOutcome.CLOSE_MATCH,
        matcher(MatchConfig.defaults().withUnmatchedBusinessWords(MatchOutcome.CLOSE_MATCH))
            .evaluate(longer)
            .outcome());
  }

  @Test
  void unmatchedBusinessWordsPolicyDoesNotAffectPersonalNames() {
    MatchConfig strict = MatchConfig.defaults().withUnmatchedBusinessWords(MatchOutcome.NO_MATCH);
    MatchResult r = matcher(strict).evaluate(person("John Smith", "John Andrew Smith"));
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
  }

  @Test
  void dottedOrSpacedInitialsOfABusinessReadAsOneWord() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    for (String typed : List.of("ABC Cleaning Ltd", "A B C Cleaning Ltd", "A.B.C Cleaning")) {
      MatchResult r = m.evaluate(business(typed, "A.B.C. Cleaning Ltd"));
      assertEquals(MatchOutcome.MATCH, r.outcome(), typed + " " + r);
    }
    MatchResult two = m.evaluate(business("AB Cleaning Ltd", "A.B. Cleaning Ltd"));
    assertEquals(MatchOutcome.MATCH, two.outcome(), two.toString());
    // Dotted legal forms are recognised too.
    MatchResult llp = m.evaluate(business("Harbour Law L.L.P.", "Harbour Law LLP"));
    assertEquals(MatchOutcome.MATCH, llp.outcome(), llp.toString());
    // Initials of a person stay apart: J R is two initials, not a word.
    assertEquals(
        MatchOutcome.CLOSE_MATCH, m.evaluate(person("J R Smith", "John Robert Smith")).outcome());
    // A lookalike in joined initials is still a spoof.
    MatchResult spoof = m.evaluate(business("А.B.C. Cleaning Ltd", "ABC Cleaning Ltd"));
    assertEquals(MatchOutcome.NO_MATCH, spoof.outcome(), spoof.toString());
    assertTrue(spoof.reasonCodes().contains(ReasonCode.HOMOGLYPH_PENALTY));
    // Different initials are different names.
    assertEquals(
        MatchOutcome.NO_MATCH,
        m.evaluate(business("A.B.D. Cleaning Ltd", "ABC Cleaning Ltd")).outcome());
  }

  @Test
  void aTypoInALongLegalFormWordIsStillTheLegalForm() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    for (String typed :
        List.of(
            "Kestrel Bakery Limted",
            "Kestrel Bakery Limietd",
            "Kestrel Bakery Linited",
            "Kestrel Bakery Limited Liability Partnersip")) {
      MatchResult r = m.evaluate(business(typed, "Kestrel Bakery Limited"));
      assertTrue(r.outcome() != MatchOutcome.NO_MATCH, typed + " " + r);
      assertFalse(r.reasonCodes().contains(ReasonCode.TOKENS_UNMATCHED), typed + " " + r);
    }
    MatchResult typo = m.evaluate(business("Kestrel Bakery Limted", "Kestrel Bakery Ltd"));
    assertEquals(MatchOutcome.MATCH, typo.outcome(), typo.toString());
    assertTrue(typo.reasonCodes().contains(ReasonCode.SUFFIX_NORMALIZED));
    // Short forms are not guessed: LLC is not a typo of LLP.
    assertTrue(
        m.evaluate(business("Harbour Law LLC", "Harbour Law LLP"))
            .reasonCodes()
            .contains(ReasonCode.LEGAL_FORM_MISMATCH));
    // Different typos on the two sides are still a normalised suffix.
    MatchResult twoTypos = m.evaluate(business("Kestrel Bakery Limted", "Kestrel Bakery Limitd"));
    assertTrue(twoTypos.reasonCodes().contains(ReasonCode.SUFFIX_NORMALIZED), twoTypos.toString());
    // A name that is only a misspelt legal form keeps its word.
    assertEquals(MatchOutcome.MATCH, m.evaluate(business("Limitd", "Limitd")).outcome());
    // Two typos are too many, also across a longer form, and a letter from another alphabet is
    // not a typo even one edit away (Cyrillic m): the word stays unmatched.
    for (String typed :
        List.of(
            "Kestrel Bakery Lmtied",
            "Kestrel Bakery Limіtd",
            "Kestrel Bakery Liмited",
            "Kestrel Bakery Limted Liability Partnersip")) {
      MatchResult r = m.evaluate(business(typed, "Kestrel Bakery Limited"));
      assertTrue(r.reasonCodes().contains(ReasonCode.TOKENS_UNMATCHED), typed + " " + r);
    }
  }

  @Test
  void commonBusinessAbbreviationsAreExpanded() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    String[][] pairs = {
      {"Northgate Props Ltd", "Northgate Properties Limited"},
      {"Riverside Devs Ltd", "Riverside Developments Ltd"},
      {"Kestrel Eng Ltd", "Kestrel Engineering Ltd"},
      {"Harbour Comms Ltd", "Harbour Communications Ltd"},
      {"Oakwood Labs Ltd", "Oakwood Laboratories Ltd"},
    };
    for (String[] p : pairs) {
      MatchResult r = m.evaluate(business(p[0], p[1]));
      assertEquals(MatchOutcome.MATCH, r.outcome(), p[0] + " " + r);
      assertTrue(r.reasonCodes().contains(ReasonCode.ABBREVIATION_EXPANDED), p[0] + " " + r);
    }
    // Personal names are never expanded: Dev Patel is not a development.
    assertEquals(
        MatchOutcome.NO_MATCH, m.evaluate(person("Eng Patel", "Engineering Patel")).outcome());
  }

  @Test
  void middleNameOmittedOnlyWhenTheRestOfTheNameLinesUp() {
    PayeeMatcher m = matcher(MatchConfig.defaults());
    assertTrue(
        m.evaluate(person("John Smith", "John Andrew Smith"))
            .reasonCodes()
            .contains(ReasonCode.MIDDLE_NAME_OMITTED));
    MatchResult unrelated = m.evaluate(person("William Oliver White", "Anna Marek Zielinski"));
    assertFalse(
        unrelated.reasonCodes().contains(ReasonCode.MIDDLE_NAME_OMITTED), unrelated.toString());
    assertTrue(unrelated.reasonCodes().contains(ReasonCode.TOKENS_UNMATCHED));
    MatchResult replaced = m.evaluate(person("John Peter Smith", "John Paul Smith"));
    assertFalse(
        replaced.reasonCodes().contains(ReasonCode.MIDDLE_NAME_OMITTED), replaced.toString());
  }

  @Test
  void policiesRejectNull() {
    assertThrows(
        IllegalArgumentException.class, () -> MatchConfig.defaults().withLegalFormMismatch(null));
    assertThrows(
        IllegalArgumentException.class,
        () -> MatchConfig.defaults().withUnmatchedBusinessWords(null));
  }
}
