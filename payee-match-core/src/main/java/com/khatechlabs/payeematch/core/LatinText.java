package com.khatechlabs.payeematch.core;

import java.util.Locale;

/**
 * Writes a name in unaccented Latin letters, for a scheme that only carries a limited character set
 * (the EU Verification of Payee scheme exchanges basic Latin unless participants agree otherwise).
 * Uses the same folding and transliteration as the matcher, so a name converted here still matches
 * its original.
 *
 * @author Navjyot Joshi
 */
public final class LatinText {

  private LatinText() {}

  /**
   * The text with accents removed, letters that do not decompose written out (ß as ss, Ł as L, Æ as
   * AE) and words in Greek or Cyrillic transliterated. Capitals are kept: a word in capitals stays
   * in capitals, and a capitalised Greek or Cyrillic word starts with a capital. Everything other
   * than letters is left as it is.
   */
  public static String toLatin(String text) {
    String nfkc = TextNormalizer.nfkc(text);
    StringBuilder out = new StringBuilder(nfkc.length() + 8);
    int i = 0;
    while (i < nfkc.length()) {
      int cp = nfkc.codePointAt(i);
      if (!isWordPart(cp)) {
        out.appendCodePoint(cp);
        i += Character.charCount(cp);
        continue;
      }
      int end = i;
      while (end < nfkc.length() && isWordPart(nfkc.codePointAt(end))) {
        end += Character.charCount(nfkc.codePointAt(end));
      }
      out.append(word(nfkc.substring(i, end)));
      i = end;
    }
    return out.toString();
  }

  private static boolean isWordPart(int cp) {
    return Character.isLetter(cp) || Character.getType(cp) == Character.NON_SPACING_MARK;
  }

  private static String word(String word) {
    String lower = TextNormalizer.lower(word);
    String latin = TextNormalizer.transliterate(lower);
    if (latin == null) {
      return letterByLetter(word);
    }
    if (word.equals(word.toUpperCase(Locale.ROOT)) && word.codePointCount(0, word.length()) > 1) {
      return latin.toUpperCase(Locale.ROOT);
    }
    if (Character.isUpperCase(word.codePointAt(0)) && !latin.isEmpty()) {
      return Character.toUpperCase(latin.charAt(0)) + latin.substring(1);
    }
    return latin;
  }

  /**
   * Folds each letter on its own, keeping its case, so "McDonald" and "Ærø" keep their capitals.
   */
  private static String letterByLetter(String word) {
    StringBuilder sb = new StringBuilder(word.length() + 2);
    int i = 0;
    while (i < word.length()) {
      int cp = word.codePointAt(i);
      i += Character.charCount(cp);
      if (cp < 0x80) {
        sb.append((char) cp);
        continue;
      }
      String letter = new String(Character.toChars(cp));
      String folded = TextNormalizer.fold(TextNormalizer.lower(letter));
      sb.append(Character.isUpperCase(cp) ? folded.toUpperCase(Locale.ROOT) : folded);
    }
    return sb.toString();
  }
}
