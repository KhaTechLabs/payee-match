package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * {@link NameComparator#joinSplitWords(List, List)} rules most runs of words out by first letter and
 * length. These shortcuts must never change the answer, so it is checked against a plain version
 * without them.
 *
 * @author Navjyot Joshi
 */
class JoinWordsTest {

  // Letters with two spellings and the letters they are written out with, a Greek and a Cyrillic
  // letter, and a few plain ones, so that short random words often fit.
  private static final String[] LETTERS = {"a", "e", "o", "s", "u", "b", "\u00e4", "\u00f6", "\u00fc", "\u00e5", "\u00e6", "\u00f8", "\u00df", "\u00e9", "\u03b1", "\u0430"};

  @Test
  void shortcutsNeverChangeTheAnswer() {
    Random random = new Random(42);
    RulePack pack = RulePack.classpath("eu");
    for (boolean sepa : new boolean[]{false, true}) {
      int joined = 0;
      int spelledAnotherWay = 0;
      for (int i = 0; i < 40_000; i++) {
        List<String> split = new ArrayList<>();
        List<String> other = new ArrayList<>();
        StringBuilder whole = new StringBuilder();
        int count = 2 + random.nextInt(4);
        for (int w = 0; w < count; w++) {
          StringBuilder word = new StringBuilder();
          for (int k = 1 + random.nextInt(2); k > 0; k--) {
            String letter = LETTERS[random.nextInt(LETTERS.length)];
            word.append(letter);
            whole.append(random.nextInt(4) == 0 ? LETTERS[random.nextInt(LETTERS.length)] : letter);
          }
          split.add(word.toString());
          if (w == count - 1 || random.nextInt(3) == 0) {
            other.add(whole.toString());
            whole.setLength(0);
          }
        }
        List<Token> tokens = tokens(split, pack, sepa);
        List<Token> otherTokens = tokens(other, pack, sepa);
        List<Token> expected = plainJoin(tokens, otherTokens);
        assertEquals(expected, NameComparator.joinSplitWords(tokens, otherTokens), split + " / " + other);
        if (expected != null) {
          joined++;
          List<String> norms = otherTokens.stream().map(Token::norm).toList();
          spelledAnotherWay += expected.stream().map(Token::norm).allMatch(norms::contains) ? 0 : 1;
        }
      }
      assertTrue(joined > 1_000, "too few names with words to join: " + joined);
      assertTrue(spelledAnotherWay > 100, "too few with another spelling: " + spelledAnotherWay);
    }
  }

  private static List<Token> plainJoin(List<Token> tokens, List<Token> other) {
    List<Token> out = new ArrayList<>();
    int i = 0;
    while (i < tokens.size()) {
      Token next = tokens.get(i);
      int used = 1;
      for (int length = Math.min(3, tokens.size() - i); length >= 2 && used == 1; length--) {
        Token run = tokens.get(i);
        for (int k = 1; k < length; k++) {
          run = NameComparator.join(run, tokens.get(i + k));
        }
        for (Token word : other) {
          boolean sameStart = !tokens.get(i).norm().isEmpty() && !word.norm().isEmpty() && tokens.get(i).norm().charAt(0) == word.norm().charAt(0);
          if (sameStart && run.sameFolded(word)) {
            next = run;
            used = length;
          }
        }
      }
      out.add(next);
      i += used;
    }
    return out.size() == tokens.size() ? null : out;
  }

  // One word at a time, because the parser itself joins single letters written apart.
  private static List<Token> tokens(List<String> words, RulePack pack, boolean sepa) {
    List<Token> out = new ArrayList<>();
    for (String word : words) {
      out.addAll(NameParser.parse(word, true, pack, sepa, false).tokens());
    }
    return out;
  }
}
