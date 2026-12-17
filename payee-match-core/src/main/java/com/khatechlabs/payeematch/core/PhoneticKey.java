package com.khatechlabs.payeematch.core;

/**
 * A conservative sound-alike key for a folded, lower-case word. Two words with the same key differ
 * only by letters that sound the same: {@code ph} and {@code f}, {@code c} and {@code k}, {@code
 * ck} and {@code k}, {@code y} and {@code i}, {@code ai}, {@code ay} and {@code ei}, {@code th} and
 * {@code t}, {@code z} and {@code s}, {@code w} and {@code v}, a silent {@code h}, and doubled
 * letters. It is the EPC recommendation's "a letter (or 2) is replaced by another (or 2) with same
 * phonetics", not a general phonetic algorithm: it never joins words that differ in a consonant
 * that sounds different.
 *
 * @author Navjyot Joshi
 */
final class PhoneticKey {

  private PhoneticKey() {}

  /** The key of {@code word}, or the empty string if the word has non-ASCII letters or digits. */
  static String of(String word) {
    for (int i = 0; i < word.length(); i++) {
      char ch = word.charAt(i);
      if (ch < 'a' || ch > 'z') {
        return "";
      }
    }
    String s =
        word.replace("ph", "f")
            .replace("qu", "kw")
            .replace("ck", "k")
            .replace("th", "t")
            .replace("dt", "t");
    StringBuilder sb = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      char next = i + 1 < s.length() ? s.charAt(i + 1) : 0;
      char out;
      switch (ch) {
        case 'c' ->
            out = next == 'h' ? 'c' : (next == 'e' || next == 'i' || next == 'y') ? 's' : 'k';
        case 'q' -> out = 'k';
        case 'z' -> out = 's';
        case 'w' -> out = 'v';
        case 'y' -> out = 'i';
        case 'h' -> {
          char prev = sb.length() == 0 ? 0 : sb.charAt(sb.length() - 1);
          if (prev != 0 && prev != 'c' && prev != 's') {
            continue; // a silent h
          }
          out = 'h';
        }
        default -> out = ch;
      }
      if (sb.length() == 0 || sb.charAt(sb.length() - 1) != out) {
        sb.append(out);
      }
    }
    // ai, ay and ei are one sound (Maier, Mayer, Meier).
    return sb.toString().replace("ai", "ei");
  }
}
