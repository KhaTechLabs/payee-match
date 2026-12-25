package com.khatechlabs.payeematch.core.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.MatchOutcome;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.ReasonCode;
import com.khatechlabs.payeematch.core.RulePack;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The EU rule pack loads cleanly on top of the UK pack and recognises legal forms, titles, short
 * names and trading-name markers as they are written in practice.
 *
 * @author Navjyot Joshi
 */
class EuRulePackTest {

  private static final RulePack EU = RulePack.classpath("eu");
  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder().rulePack(EU).config(MatchConfig.epcRecommendations()).build();

  private static MatchResult business(String submitted, String registered) {
    return MATCHER.evaluate(MatchRequest.of(submitted, registered, AccountType.BUSINESS, "DE"));
  }

  private static MatchResult person(String submitted, String registered) {
    return MATCHER.evaluate(MatchRequest.of(submitted, registered, AccountType.PERSONAL, "FR"));
  }

  private static void assertResult(
      MatchOutcome outcome, ReasonCode reason, MatchResult result, String label) {
    assertEquals(outcome, result.outcome(), label + ": " + result);
    assertTrue(result.reasonCodes().contains(reason), label + ": " + result);
  }

  @Test
  void servesEuropeanCountriesAndLeavesGreatBritainToTheUkPack() {
    assertTrue(EU.countries().containsAll(List.of("DE", "FR", "IE", "BG", "GR", "PL", "SE", "NO")));
    assertFalse(EU.countries().contains("GB"));
    assertEquals("0.1.0+uk@0.1.0", EU.version());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "GmbH",
        "Ges.m.b.H.",
        "UG (haftungsbeschränkt)",
        "AG",
        "KG",
        "GmbH & Co. KG",
        "OHG",
        "e.V.",
        "e.K.",
        "eG",
        "KGaA",
        "SE",
        "SARL",
        "S.à r.l.",
        "SAS",
        "S.A.",
        "EURL",
        "SNC",
        "B.V.",
        "N.V.",
        "BVBA",
        "V.O.F.",
        "C.V.",
        "S.r.l.",
        "S.p.A.",
        "S.a.s.",
        "S.c.a r.l.",
        "S.L.",
        "S.L.U.",
        "Sociedad Anónima",
        "Lda.",
        "Unipessoal Lda",
        "Sp. z o.o.",
        "sp.k.",
        "sp.j.",
        "s.r.o.",
        "spol. s r.o.",
        "a.s.",
        "v.o.s.",
        "k.s.",
        "Kft.",
        "Zrt.",
        "Nyrt.",
        "Bt.",
        "d.o.o.",
        "d.d.",
        "j.d.o.o.",
        "ООД",
        "ЕООД",
        "АД",
        "ЕАД",
        "Α.Ε.",
        "Ε.Π.Ε.",
        "Ι.Κ.Ε.",
        "SIA",
        "UAB",
        "OÜ",
        "AS",
        "A/S",
        "ApS",
        "AB",
        "AB (publ)",
        "Oy",
        "Oyj",
        "ehf.",
        "hf.",
        "Teoranta",
        "DAC",
        "CLG",
        "p.l.c.",
        "Ltd",
        "ASBL",
        "VZW",
        "EIRL",
        "PFA",
        "Aktiengesellschaft",
        "Gesellschaft mit beschränkter Haftung",
        "Société à responsabilité limitée",
        "Spółka z ograniczoną odpowiedzialnością",
        "Korlátolt Felelősségű Társaság"
      })
  void recognisesLegalFormsAsWritten(String form) {
    MatchResult r = business("Acme Nordwind", "Acme Nordwind " + form);
    assertResult(MatchOutcome.MATCH, ReasonCode.SUFFIX_NORMALIZED, r, form);
    assertFalse(r.reasonCodes().contains(ReasonCode.TOKENS_UNMATCHED), form + ": " + r);
  }

  @Test
  void theSameKindOfFormInAnotherLanguageMatches() {
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.SUFFIX_NORMALIZED,
        business("Mueller GmbH", "Müller Gesellschaft mit beschränkter Haftung"),
        "GmbH in full");
    assertResult(
        MatchOutcome.MATCH, ReasonCode.SUFFIX_NORMALIZED, business("Acme NV", "Acme SA"), "NV/SA");
    assertResult(
        MatchOutcome.MATCH, ReasonCode.SUFFIX_NORMALIZED, business("Acme Oy", "Acme Ab"), "Oy/Ab");
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.TRANSLITERATED,
        business("Alfa OOD", "АЛФА ООД"),
        "Cyrillic form");
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.SUFFIX_NORMALIZED,
        business("Alfa SA", "ΑΛΦΑ Α.Ε."),
        "Greek form");
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.SUFFIX_NORMALIZED,
        business("Kovacs Kft.", "Kovács Korlátolt Felelősségű Társaság"),
        "Hungarian form");
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.SUFFIX_NORMALIZED,
        business("John Smith Limited", "John Smith Ltd"),
        "UK entries still apply");
  }

  @Test
  void differentKindsOfFormAreAMismatch() {
    assertResult(
        MatchOutcome.CLOSE_MATCH,
        ReasonCode.LEGAL_FORM_MISMATCH,
        business("Acme GmbH", "Acme AG"),
        "GmbH/AG");
    assertResult(
        MatchOutcome.CLOSE_MATCH,
        ReasonCode.LEGAL_FORM_MISMATCH,
        business("Acme SARL", "Acme SAS"),
        "SARL/SAS");
    assertResult(
        MatchOutcome.CLOSE_MATCH,
        ReasonCode.LEGAL_FORM_MISMATCH,
        business("Acme KG", "Acme GmbH"),
        "KG/GmbH");
  }

  @Test
  void europeanTitlesAreIgnored() {
    for (String titled :
        new String[] {
          "Herr Hans Müller", "Frau Dr. Hans Müller", "Monsieur Hans Müller", "Sig. Hans Müller",
          "Sr. Hans Müller", "Dhr. Hans Müller", "Ing. Hans Müller", "Dipl.-Ing. Hans Müller",
          "Mgr. Hans Müller", "Pani Hans Müller", "Fru Hans Müller"
        }) {
      assertResult(
          MatchOutcome.MATCH, ReasonCode.TITLE_STRIPPED, person(titled, "Hans Mueller"), titled);
    }
  }

  @Test
  void continentalShortNamesAreACloseMatch() {
    assertResult(
        MatchOutcome.CLOSE_MATCH,
        ReasonCode.NICKNAME_MATCH,
        person("Paco García", "Francisco García"),
        "Paco");
    assertResult(
        MatchOutcome.CLOSE_MATCH,
        ReasonCode.NICKNAME_MATCH,
        person("Sepp Huber", "Josef Huber"),
        "Sepp");
    assertResult(
        MatchOutcome.CLOSE_MATCH,
        ReasonCode.NICKNAME_MATCH,
        person("Kostas Nikolaou", "Κωνσταντίνος Νικολάου"),
        "Kostas");
  }

  @Test
  void theFullNameOfOneJointHolderMatches() {
    for (String[] pair :
        new String[][] {
          {"Jean Dupont", "Jean et Marie Dupont"},
          {"Marie Dupont", "Jean et Marie Dupont"},
          {"Anna Müller", "Hans und Anna Müller"},
          {"Jan de Vries", "Jan en Els de Vries"},
          {"Lars Nilsson", "Lars och Eva Nilsson"},
          {"Éva Kovács", "Kovács Péter és Kovács Éva"},
          {"Ivan Petrov", "Иван и Мария Петрови"}
        }) {
      MatchResult r = person(pair[0], pair[1]);
      assertTrue(r.outcome() != MatchOutcome.NO_MATCH, pair[0] + ": " + r);
      assertTrue(r.reasonCodes().contains(ReasonCode.JOINT_HOLDER_MATCH), pair[0] + ": " + r);
    }
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.JOINT_HOLDER_MATCH,
        person("Jean Dupont", "Jean et Marie Dupont"),
        "et");
    MatchResult other = person("Paul Dupont", "Jean et Marie Dupont");
    assertTrue(other.outcome() != MatchOutcome.MATCH, other.toString());
    // A one-letter conjunction is not a joint marker: this is one person with two surnames.
    MatchResult twoSurnames = person("José Ortega y Gasset", "José Ortega y Gasset");
    assertResult(MatchOutcome.MATCH, ReasonCode.EXACT_NORMALIZED, twoSurnames, "y");
  }

  @Test
  void dutchTradingNameMarkerSplitsTheName() {
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.TRADING_NAME_MATCH,
        business("Bakkerij Zonneveld", "J. de Vries h.o.d.n. Bakkerij Zonneveld"),
        "hodn");
  }

  @Test
  void leadingFirmWordsAndAbbreviationsAreRead() {
    assertResult(
        MatchOutcome.MATCH,
        ReasonCode.EXACT_NORMALIZED,
        business("Ets Dupont Freres", "Dupont Freres"),
        "Ets");
    // EPC288-23 lists "commonly accepted abbreviations" as a close match, not a match.
    assertResult(
        MatchOutcome.CLOSE_MATCH,
        ReasonCode.ABBREVIATION_EXPANDED,
        business("Gebr. Müller Bau", "Gebrüder Müller Bau"),
        "Gebr.");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Jana Novák|Jana Nováková",
        "Jana Nováková|Jana Novák",
        "Eva Svoboda|Eva Svobodová",
        "Zuzana Horvath|Zuzana Horváthová",
        "Ona Kazlauskas|Ona Kazlauskienė",
        "Ona Kazlauskaitė|Ona Kazlauskienė",
        "Rūta Petraitis|Rūta Petraitytė",
        "Ilze Ozols|Ilze Ozola",
        "Anna Maria Wolny|Anna Maria Wolna"
      })
  void theOtherGenderedFormOfASurnameIsACloseMatch(String pair) {
    int bar = pair.indexOf('|');
    MatchResult result = person(pair.substring(0, bar), pair.substring(bar + 1));
    assertResult(MatchOutcome.CLOSE_MATCH, ReasonCode.SURNAME_GENDER_FORM, result, pair);
  }

  @Test
  void theSurnameFormRuleNeedsEveryOtherWordTheSame() {
    // A different given name as well: probably a husband and wife.
    assertEquals(MatchOutcome.NO_MATCH, person("Jan Novák", "Jana Nováková").outcome());
    // Only the last word: an ending that also tells given names apart is not read there.
    assertFalse(
        person("Ivan Ivanov", "Ivana Ivanov")
            .reasonCodes()
            .contains(ReasonCode.SURNAME_GENDER_FORM));
    // Not for businesses.
    assertFalse(
        business("Stavby Novák", "Stavby Nováková")
            .reasonCodes()
            .contains(ReasonCode.SURNAME_GENDER_FORM));
    // Too short a stem.
    assertFalse(
        person("Eva Ka", "Eva Kaová").reasonCodes().contains(ReasonCode.SURNAME_GENDER_FORM));
  }
}
