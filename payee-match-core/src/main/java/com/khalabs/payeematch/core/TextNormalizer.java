package com.khalabs.payeematch.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Unicode-aware text normalisation. Deterministic and locale independent.
 *
 * @author Navjyot Joshi
 */
final class TextNormalizer {

  private TextNormalizer() {}

  static String nfkc(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFKC);
  }

  static String lower(String s) {
    return s.toLowerCase(Locale.ROOT);
  }

  /**
   * Folds a lower-case string to a comparison form: strips combining marks and maps letters that
   * Unicode does not decompose (l-stroke, o-stroke, sharp s, ligatures and similar).
   */
  static String fold(String lower) {
    String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD);
    StringBuilder sb = new StringBuilder(decomposed.length());
    int i = 0;
    while (i < decomposed.length()) {
      int cp = decomposed.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.getType(cp) == Character.NON_SPACING_MARK) {
        continue;
      }
      String special = special(cp);
      if (special != null) {
        sb.append(special);
      } else {
        sb.appendCodePoint(cp);
      }
    }
    return sb.toString();
  }

  private static String special(int cp) {
    return switch (cp) {
      case 0x00DF -> "ss"; // sharp s
      case 0x00F8 -> "o"; // o-stroke
      case 0x0111 -> "d"; // d-stroke
      case 0x00F0 -> "d"; // eth
      case 0x00FE -> "th"; // thorn
      case 0x00E6 -> "ae"; // ae ligature
      case 0x0153 -> "oe"; // oe ligature
      case 0x0142 -> "l"; // l-stroke
      case 0x0131 -> "i"; // dotless i
      case 0x0127 -> "h"; // h-stroke
      default -> null;
    };
  }

  /**
   * Splits into word tokens, keeping original case. Letters and digits are kept, apostrophes are
   * dropped without splitting ("Joe's" becomes "Joes"), an ampersand becomes the word "and" and
   * every other character separates tokens.
   */
  static List<String> tokenize(String text) {
    List<String> out = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    int i = 0;
    while (i < text.length()) {
      int cp = text.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isLetterOrDigit(cp)) {
        cur.appendCodePoint(cp);
      } else if (!isApostrophe(cp)) {
        flush(cur, out);
        if (cp == '&') {
          out.add("and");
        }
      }
    }
    flush(cur, out);
    return out;
  }

  private static void flush(StringBuilder cur, List<String> out) {
    if (cur.length() > 0) {
      out.add(cur.toString());
      cur.setLength(0);
    }
  }

  private static boolean isApostrophe(int cp) {
    return cp == '\'' || cp == 0x2019 || cp == 0x2018 || cp == '`' || cp == 0x00B4;
  }

  /** Folded lower-case tokens of a text; used to normalise rule-pack entries. */
  static List<String> normalizedTokens(String text) {
    List<String> result = new ArrayList<>();
    for (String raw : tokenize(nfkc(text))) {
      result.add(fold(lower(raw)));
    }
    return result;
  }

  /**
   * Visual skeleton of a raw (case-preserved) token, used to detect lookalike spoofing. Capital I,
   * digit one and Cyrillic or Greek lookalikes map to the Latin letter they imitate.
   */
  static String skeleton(String rawToken) {
    StringBuilder sb = new StringBuilder(rawToken.length());
    int i = 0;
    while (i < rawToken.length()) {
      int cp = rawToken.codePointAt(i);
      i += Character.charCount(cp);
      if (cp == 'I' || cp == '1' || cp == '|') {
        sb.append('l');
        continue;
      }
      if (cp == '0') {
        sb.append('o');
        continue;
      }
      int lc = Character.toLowerCase(cp);
      sb.append(lookalike(lc));
    }
    return fold(lower(sb.toString()));
  }

  private static String lookalike(int lc) {
    return switch (lc) {
      case 0x0430 -> "a"; // Cyrillic a
      case 0x0435 -> "e"; // Cyrillic ie
      case 0x043E -> "o"; // Cyrillic o
      case 0x0440 -> "p"; // Cyrillic er
      case 0x0441 -> "c"; // Cyrillic es
      case 0x0445 -> "x"; // Cyrillic ha
      case 0x0443 -> "y"; // Cyrillic u
      case 0x0456 -> "i"; // Cyrillic Ukrainian i
      case 0x0458 -> "j"; // Cyrillic je
      case 0x0455 -> "s"; // Cyrillic dze
      case 0x03BF -> "o"; // Greek omicron
      case 0x03B1 -> "a"; // Greek alpha
      case 0x03BD -> "v"; // Greek nu
      case 0x03C1 -> "p"; // Greek rho
      default -> new String(Character.toChars(lc));
    };
  }
}
