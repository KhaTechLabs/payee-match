package com.khalabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit tests of the building blocks: distance metrics, text normalisation, rule packs and parsing.
 *
 * @author Navjyot Joshi
 */
class PrimitivesTest {

  @Test
  void editDistanceCountsTranspositionAsOne() {
    assertEquals(0, EditDistance.distance("john", "john"));
    assertEquals(1, EditDistance.distance("john", "jhon"));
    assertEquals(1, EditDistance.distance("smith", "smyth"));
    assertEquals(3, EditDistance.distance("kitten", "sitting"));
    assertEquals(4, EditDistance.distance("", "abcd"));
  }

  @Test
  void jaroWinklerKnownValues() {
    assertEquals(1.0, JaroWinkler.similarity("same", "same"), 1e-9);
    assertEquals(0.9611, JaroWinkler.similarity("martha", "marhta"), 1e-3);
    assertEquals(0.0, JaroWinkler.similarity("abc", "xyz"), 1e-9);
  }

  @Test
  void foldHandlesUndecomposableLetters() {
    assertEquals("lukasz", TextNormalizer.fold("łukasz"));
    assertEquals("bjorn", TextNormalizer.fold("björn"));
    assertEquals("strasse", TextNormalizer.fold("straße"));
    assertEquals("jose garcia", TextNormalizer.fold("josé garcía"));
  }

  @Test
  void tokenizeDropsApostropheAndExpandsAmpersand() {
    assertEquals(List.of("Joes", "Cafe"), TextNormalizer.tokenize("Joe's Cafe"));
    assertEquals(List.of("Smith", "and", "Sons"), TextNormalizer.tokenize("Smith & Sons"));
    assertEquals(List.of("J", "A", "Smith"), TextNormalizer.tokenize("J. A. Smith"));
    assertEquals(List.of("Mueller", "Schmidt"), TextNormalizer.tokenize("Mueller-Schmidt"));
  }

  @Test
  void skeletonMapsLookalikes() {
    assertEquals(TextNormalizer.skeleton("Barclays"), TextNormalizer.skeleton("BarcIays"));
    assertEquals(TextNormalizer.skeleton("paypal"), TextNormalizer.skeleton("рaypal"));
  }

  @Test
  void rulePackLoadsAndAllowsOverlappingNicknames() {
    assertThrows(IllegalArgumentException.class, () -> RulePack.classpath("does-not-exist"));
    RulePack uk = RulePack.classpath("uk");
    assertEquals("uk@0.1.0", uk.ruleSetVersion());
    assertTrue(uk.countries().contains("GB"));
    assertTrue(uk.sharesNicknameGroup("bob", "robert"));
    assertTrue(uk.sharesNicknameGroup("harry", "henry"));
    assertTrue(uk.sharesNicknameGroup("harry", "harold"));
    assertFalse(uk.sharesNicknameGroup("henry", "harold"));
  }

  @Test
  void parserStripsLegalFormAndHonorific() {
    RulePack uk = RulePack.classpath("uk");
    ParsedName business = NameParser.parse("The ACME Technologies Limited", false, uk);
    assertEquals("ltd", business.legalForm());
    assertEquals(
        List.of("acme", "technologies"), business.tokens().stream().map(Token::norm).toList());

    ParsedName person = NameParser.parse("Dr. Jane Doe", true, uk);
    assertTrue(person.honorificStripped());
    assertEquals(List.of("jane", "doe"), person.tokens().stream().map(Token::norm).toList());
  }
}
