package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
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
  void boundedEditDistanceAgreesWithTheFullTable() {
    Random random = new Random(7);
    for (int run = 0; run < 200_000; run++) {
      String a = randomWord(random);
      String b = random.nextInt(4) == 0 ? mutate(a, random) : randomWord(random);
      int full = fullTable(a, b);
      for (int limit = 0; limit <= 3; limit++) {
        assertEquals(
            Math.min(full, limit + 1),
            EditDistance.distance(a, b, limit),
            a + " / " + b + " limit " + limit);
      }
    }
  }

  private static String randomWord(Random random) {
    StringBuilder sb = new StringBuilder();
    int length = random.nextInt(9);
    for (int i = 0; i < length; i++) {
      sb.append((char) ('a' + random.nextInt(3)));
    }
    return sb.toString();
  }

  private static String mutate(String word, Random random) {
    StringBuilder sb = new StringBuilder(word);
    for (int edits = random.nextInt(3) + 1; edits > 0; edits--) {
      int at = sb.length() == 0 ? 0 : random.nextInt(sb.length());
      switch (random.nextInt(4)) {
        case 0 -> sb.insert(at, (char) ('a' + random.nextInt(3)));
        case 1 -> {
          if (sb.length() > 0) {
            sb.deleteCharAt(at);
          }
        }
        case 2 -> {
          if (sb.length() > 0) {
            sb.setCharAt(at, (char) ('a' + random.nextInt(3)));
          }
        }
        default -> {
          if (at + 1 < sb.length()) {
            char c = sb.charAt(at);
            sb.setCharAt(at, sb.charAt(at + 1));
            sb.setCharAt(at + 1, c);
          }
        }
      }
    }
    return sb.toString();
  }

  /** Textbook optimal-string-alignment distance over the whole table, as a reference. */
  private static int fullTable(String a, String b) {
    int[][] d = new int[a.length() + 1][b.length() + 1];
    for (int i = 0; i <= a.length(); i++) {
      d[i][0] = i;
    }
    for (int j = 0; j <= b.length(); j++) {
      d[0][j] = j;
    }
    for (int i = 1; i <= a.length(); i++) {
      for (int j = 1; j <= b.length(); j++) {
        int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
        if (i > 1
            && j > 1
            && a.charAt(i - 1) == b.charAt(j - 2)
            && a.charAt(i - 2) == b.charAt(j - 1)) {
          d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
        }
      }
    }
    return d[a.length()][b.length()];
  }

  @Test
  void jaroWinklerKnownValues() {
    assertEquals(1.0, JaroWinkler.similarity("same", "same"), 1e-9);
    assertEquals(0.9611, JaroWinkler.similarity("martha", "marhta"), 1e-3);
    assertEquals(0.0, JaroWinkler.similarity("abc", "xyz"), 1e-9);
  }

  @Test
  void foldHandlesUndecomposableLetters() {
    assertEquals("lukasz", TextNormalizer.fold((char) 0x142 + "ukasz"));
    assertEquals("bjorn", TextNormalizer.fold("bj" + (char) 0xf6 + "rn"));
    assertEquals("strasse", TextNormalizer.fold("stra" + (char) 0xdf + "e"));
    assertEquals(
        "jose garcia", TextNormalizer.fold("jos" + (char) 0xe9 + " garc" + (char) 0xed + "a"));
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
    assertEquals("barclays", TextNormalizer.skeleton("BarcIays"));
    assertEquals(
        TextNormalizer.skeleton("paypal"),
        TextNormalizer.skeleton(String.valueOf((char) 0x440) + "aypal"));
    // A capital I can be the letter i (a name in capitals) or an imitation of l, even in one word.
    assertEquals("*mper*a*", TextNormalizer.skeleton("IMPERIAI", "imperiai", true));
    assertTrue(TextNormalizer.looksAlike("*mperia*", "imperial"));
    assertTrue(TextNormalizer.looksAlike("*mper*a*", "*mperial"));
    assertFalse(TextNormalizer.looksAlike("*mperial", "imperiai"));
    assertFalse(TextNormalizer.looksAlike("*an", "lane"));
    assertTrue(TextNormalizer.looksAlike("*an", "ian"));
    assertFalse(TextNormalizer.looksAlike("*an", "oan"));
    assertFalse(TextNormalizer.looksAlike("oan", "*an"));
    // The same in a word with a non-Latin letter, and capitals around a digit.
    String cyrillic = "I" + (char) 0x430;
    assertEquals("*a", TextNormalizer.skeleton(cyrillic, TextNormalizer.lower(cyrillic), true));
    assertEquals("la", TextNormalizer.skeleton(cyrillic, TextNormalizer.lower(cyrillic), false));
    assertEquals("aoz", TextNormalizer.skeleton("A0Z"));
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

  @Test
  void piecesRememberHyphenJoins() {
    assertEquals(
        List.of(
            new TextNormalizer.Piece("Mary", false),
            new TextNormalizer.Piece("Jane", true),
            new TextNormalizer.Piece("Smith", false),
            new TextNormalizer.Piece("Jones", true)),
        TextNormalizer.pieces("Mary-Jane Smith-Jones"));
    assertEquals(
        List.of(new TextNormalizer.Piece("Smith", false), new TextNormalizer.Piece("Jones", false)),
        TextNormalizer.pieces("Smith - Jones"));
    assertEquals(
        List.of(new TextNormalizer.Piece("Smith", false)), TextNormalizer.pieces("-Smith"));
    assertEquals(
        List.of(new TextNormalizer.Piece("A", false), new TextNormalizer.Piece("B", true)),
        TextNormalizer.pieces("A" + new String(Character.toChars(0x2010)) + "B"));
  }
}
