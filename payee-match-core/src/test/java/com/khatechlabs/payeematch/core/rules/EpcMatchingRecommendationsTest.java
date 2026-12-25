package com.khatechlabs.payeematch.core.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.MatchOutcome;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.ReasonCode;
import com.khatechlabs.payeematch.core.RulePack;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The matching recommendations (EPC288-23 v2.0, section III) as test cases: the clean-up before
 * matching, the match rules and the close-match scenarios for natural and legal persons. The
 * responder may be stricter or looser; these are the cases the recommendations name.
 *
 * @author Navjyot Joshi
 */
class EpcMatchingRecommendationsTest {

  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder()
          .rulePack(RulePack.classpath("eu"))
          .config(MatchConfig.epcRecommendations())
          .build();

  /**
   * {@code want} is the outcome the recommendations name; CLOSE_MATCH here means "at least a close
   * match", because the recommendations give the minimum criteria and a responder may be more
   * generous.
   */
  private record Case(String why, AccountType type, String sent, String held, MatchOutcome want) {}

  private static Case person(String why, String sent, String held, MatchOutcome want) {
    return new Case(why, AccountType.PERSONAL, sent, held, want);
  }

  private static Case company(String why, String sent, String held, MatchOutcome want) {
    return new Case(why, AccountType.BUSINESS, sent, held, want);
  }

  private static void check(List<Case> cases) {
    List<String> wrong = new ArrayList<>();
    for (Case c : cases) {
      MatchOutcome got = MATCHER.evaluate(MatchRequest.of(c.sent, c.held, c.type, "DE")).outcome();
      boolean ok =
          c.want == MatchOutcome.CLOSE_MATCH ? got != MatchOutcome.NO_MATCH : got == c.want;
      if (!ok) {
        wrong.add(c.why + ": '" + c.sent + "' against '" + c.held + "' gave " + got);
      }
    }
    assertEquals(List.of(), wrong);
  }

  /** III.0: ignore case, convert to limited Latin, drop punctuation, drop honorifics, trim. */
  @Test
  void theCleanUpBeforeMatching() {
    check(
        List.of(
            person("case", "JEAN DUPONT", "Jean Dupont", MatchOutcome.MATCH),
            person("case", "jean dupont", "JEAN DUPONT", MatchOutcome.MATCH),
            person("limited Latin", "Jurgen Muller", "Jürgen Müller", MatchOutcome.MATCH),
            person("limited Latin, table form", "Hans Weis", "Hans Weiß", MatchOutcome.MATCH),
            person("punctuation", "Jean, Dupont.", "Jean Dupont", MatchOutcome.MATCH),
            person("apostrophe", "Sean OBrien", "Sean O'Brien", MatchOutcome.MATCH),
            person("hyphen", "Anne Marie Dupont", "Anne-Marie Dupont", MatchOutcome.MATCH),
            person("honorific", "Dr Jean Dupont", "Jean Dupont", MatchOutcome.MATCH),
            person("honorific held", "Jean Dupont", "Herr Jean Dupont", MatchOutcome.MATCH),
            person("spaces", "  Jean   Dupont ", "Jean Dupont", MatchOutcome.MATCH),
            company("digits are kept", "Studio 24 GmbH", "Studio 24 GmbH", MatchOutcome.MATCH),
            company(
                "different digits", "Studio 25 GmbH", "Studio 24 GmbH", MatchOutcome.NO_MATCH)));
  }

  /** III.1 a: a person matches on the exact first and last name; a joint holder is enough. */
  @Test
  void aMatchForANaturalPerson() {
    check(
        List.of(
            person("exact", "Jean Dupont", "Jean Dupont", MatchOutcome.MATCH),
            person("middle name held", "Jean Dupont", "Jean Pierre Dupont", MatchOutcome.MATCH),
            person("different first name", "Marc Dupont", "Jean Dupont", MatchOutcome.NO_MATCH),
            person("different surname", "Jean Martin", "Jean Dupont", MatchOutcome.NO_MATCH)));
  }

  /** III.2: close-match scenarios for natural persons. */
  @Test
  void closeMatchesForANaturalPerson() {
    check(
        List.of(
            person("spelling distance", "Jon Smith", "John Smith", MatchOutcome.CLOSE_MATCH),
            person("spelling distance", "Jean Dupond", "Jean Dupont", MatchOutcome.CLOSE_MATCH),
            person("two letters swapped", "Jhon Smith", "John Smith", MatchOutcome.CLOSE_MATCH),
            person("initial and surname", "J. Smith", "John Smith", MatchOutcome.CLOSE_MATCH),
            person("initial and surname", "J Dupont", "Jean Dupont", MatchOutcome.CLOSE_MATCH),
            person("phonetic", "Katrin Meier", "Catrin Meyer", MatchOutcome.CLOSE_MATCH),
            person("surname alone", "Dupont", "Jean Dupont", MatchOutcome.CLOSE_MATCH),
            person("unrelated", "Maria Rossi", "Jean Dupont", MatchOutcome.NO_MATCH)));
  }

  /** III.2 d: a letter (or two) replaced by another (or two) with the same sound. */
  @Test
  void soundAlikeNamesAreACloseMatchAndNeverAMatch() {
    check(
        List.of(
            person("ph and f", "Stefan Meier", "Stephan Meier", MatchOutcome.CLOSE_MATCH),
            person("ph and f", "Stefen Meier", "Stephen Meier", MatchOutcome.CLOSE_MATCH),
            person("ph and f", "Filip Schmidt", "Philip Schmidt", MatchOutcome.CLOSE_MATCH),
            person("c and k", "Klaus Meier", "Claus Meier", MatchOutcome.CLOSE_MATCH),
            person("dt and tt", "Anna Schmitt", "Anna Schmidt", MatchOutcome.CLOSE_MATCH),
            person("ei and ay", "Anna Mayer", "Anna Meier", MatchOutcome.CLOSE_MATCH),
            person("th and t", "Tomas Berg", "Thomas Berg", MatchOutcome.CLOSE_MATCH),
            person("silent h", "Johan Berg", "Johann Berg", MatchOutcome.CLOSE_MATCH),
            person("qu and kw", "Kwentin Berg", "Quentin Berg", MatchOutcome.CLOSE_MATCH),
            // never a Match, and no closer than a close match
            person("not a match", "Stefan Meier", "Stephan Meier", MatchOutcome.CLOSE_MATCH)));
    for (String[] pair :
        new String[][] {{"Stefan Meier", "Stephan Meier"}, {"Filip Schmidt", "Philip Schmidt"}}) {
      var r = MATCHER.evaluate(MatchRequest.of(pair[0], pair[1], AccountType.PERSONAL, "DE"));
      assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
      assertTrue(r.reasonCodes().contains(ReasonCode.PHONETIC_MATCH), r.toString());
    }
  }

  @Test
  void differentNamesDoNotSoundAlike() {
    check(
        List.of(
            person("different first names", "David Smith", "Michael Smith", MatchOutcome.NO_MATCH),
            person(
                "different first names", "Stefan Meier", "Stephanie Meier", MatchOutcome.NO_MATCH),
            person("different first names", "Marcus Berg", "Markus Lang", MatchOutcome.NO_MATCH),
            person("different consonant", "Peter Berg", "Pedro Berg", MatchOutcome.NO_MATCH),
            person("short words", "Jo Berg", "Joh Berg", MatchOutcome.NO_MATCH)));
  }

  @Test
  void aSoundAlikeCompanyIsCloseOnlyWithTheSameLegalForm() {
    check(
        List.of(
            company(
                "same legal form", "Stefan Bau GmbH", "Stephan Bau GmbH", MatchOutcome.CLOSE_MATCH),
            company(
                "different legal form", "Stefan Bau AG", "Stephan Bau GmbH", MatchOutcome.NO_MATCH),
            company("no legal form", "Stefan Bau", "Stephan Bau", MatchOutcome.NO_MATCH)));
  }

  /** III.1 b and III.2: legal persons. */
  @Test
  void aMatchAndCloseMatchesForALegalPerson() {
    check(
        List.of(
            company("exact", "Acme Handels GmbH", "Acme Handels GmbH", MatchOutcome.MATCH),
            company("legal form dropped", "Acme Handels", "Acme Handels GmbH", MatchOutcome.MATCH),
            company(
                "spelling distance",
                "Acme Handel GmbH",
                "Acme Handels GmbH",
                MatchOutcome.CLOSE_MATCH),
            company(
                "two letters swapped",
                "Acem Handels GmbH",
                "Acme Handels GmbH",
                MatchOutcome.CLOSE_MATCH),
            company(
                "words in another order",
                "Handels Acme GmbH",
                "Acme Handels GmbH",
                MatchOutcome.CLOSE_MATCH),
            company(
                "abbreviation",
                "Acme Intl Ltd",
                "Acme International Ltd",
                MatchOutcome.CLOSE_MATCH),
            company("phonetic", "Meier Bau GmbH", "Meyer Bau GmbH", MatchOutcome.CLOSE_MATCH),
            company("unrelated", "Zeta Bau GmbH", "Acme Handels GmbH", MatchOutcome.NO_MATCH)));
  }

  /** A commonly accepted abbreviation is a close match in the EPC preset, never a match. */
  @Test
  void anAbbreviationIsAtMostACloseMatchInTheEpcPreset() {
    var r =
        MATCHER.evaluate(
            MatchRequest.of("Acme Intl Ltd", "Acme International Ltd", AccountType.BUSINESS, "DE"));
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome());
    assertTrue(r.reasonCodes().contains(ReasonCode.ABBREVIATION_EXPANDED));

    // Other presets keep the abbreviation as the same word, so the UK is not affected.
    PayeeMatcher plain =
        PayeeMatcher.builder()
            .rulePack(RulePack.classpath("eu"))
            .config(MatchConfig.defaults())
            .build();
    assertEquals(
        MatchOutcome.MATCH,
        plain
            .evaluate(
                MatchRequest.of(
                    "Acme Intl Ltd", "Acme International Ltd", AccountType.BUSINESS, "DE"))
            .outcome());
    assertEquals(false, MatchConfig.defaults().abbreviationIsCloseMatch());
    assertEquals(true, MatchConfig.epcRecommendations().abbreviationIsCloseMatch());
  }
}
