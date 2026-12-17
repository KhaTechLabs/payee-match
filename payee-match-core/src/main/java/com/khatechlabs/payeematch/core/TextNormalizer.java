package com.khatechlabs.payeematch.core;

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
    if (isAscii(s)) {
      return s;
    }
    return Normalizer.normalize(abbreviationMarks(s), Normalizer.Form.NFKC);
  }

  private static final char FEMININE_ORDINAL = 'ª';

  /**
   * Treats the feminine ordinal sign after a letter as the full stop of an abbreviation, as in the
   * Spanish and Portuguese Mª and M.ª for María: Mª becomes M. and M.ª becomes M., so the word
   * reads as an initial. Left alone after a digit (1ª), where Unicode compatibility makes it the
   * letter a.
   */
  private static String abbreviationMarks(String s) {
    if (s.indexOf(FEMININE_ORDINAL) < 0) {
      return s;
    }
    StringBuilder sb = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      char before = i > 0 ? s.charAt(i - 1) : ' ';
      if (c != FEMININE_ORDINAL) {
        sb.append(c);
      } else if (Character.isLetter(before) && before != FEMININE_ORDINAL) {
        sb.append('.');
      } else if (before != '.') {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  static String lower(String s) {
    return s.toLowerCase(Locale.ROOT);
  }

  /**
   * Folds a lower-case string to a comparison form: strips combining marks and maps letters that
   * Unicode does not decompose (l-stroke, o-stroke, sharp s, ligatures and similar).
   */
  static String fold(String lower) {
    if (isAscii(lower)) {
      return lower;
    }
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

  /**
   * Folded comparison form of one lower-case word: its Latin transliteration when the word is
   * written wholly in Greek or Cyrillic, otherwise {@link #fold}.
   */
  static String normalize(String lowerWord) {
    String latin = transliterate(lowerWord);
    return latin != null ? latin : fold(lowerWord);
  }

  /**
   * The word with umlauts and similar letters written out as two letters, folded: ä, ö and ü as ae,
   * oe and ue, ø as oe, å as aa, and æ as a (whose folded form is already ae). Version 1 of the EPC
   * matching recommendations listed these equivalences; version 2.0 leaves them to the responder,
   * and this engine accepts them. Returns null when the word has none.
   */
  static String expand(String lowerWord) {
    if (isAscii(lowerWord)) {
      return null;
    }
    StringBuilder sb = null;
    for (int i = 0; i < lowerWord.length(); i++) {
      char ch = lowerWord.charAt(i);
      String two =
          switch (ch) {
            case 'ä' -> "ae";
            case 'ö', 'ø' -> "oe";
            case 'ü' -> "ue";
            case 'å' -> "aa";
            case 'æ' -> "a";
            default -> null;
          };
      if (two != null && sb == null) {
        sb = new StringBuilder(lowerWord.length() + 2).append(lowerWord, 0, i);
      }
      if (sb != null) {
        if (two != null) {
          sb.append(two);
        } else {
          sb.append(ch);
        }
      }
    }
    return sb == null ? null : fold(sb.toString());
  }

  /**
   * Latin transliteration of a lower-case word written wholly in Greek or wholly in Cyrillic, or
   * null for any other word. A word that mixes scripts is never transliterated, so that a Cyrillic
   * letter hidden in a Latin word still shows up as a lookalike.
   *
   * <p>Greek follows ELOT 743 (the Greek passport system) with its common digraphs: ου as ou, αυ
   * and ευ as av and ev, γγ as ng. Cyrillic follows the Bulgarian official system (ж zh, ц ts, щ
   * sht, ъ a, ю yu, я ya) with the extra letters of other Cyrillic alphabets. Other systems spell
   * some letters differently (Sergey, Sergej); such differences are left to the spelling tolerance.
   */
  static String transliterate(String lowerWord) {
    if (isAscii(lowerWord)) {
      return null;
    }
    Character.UnicodeScript script = null;
    for (int i = 0; i < lowerWord.length(); ) {
      int cp = lowerWord.codePointAt(i);
      i += Character.charCount(cp);
      if (!Character.isLetter(cp)) {
        continue;
      }
      Character.UnicodeScript s = Character.UnicodeScript.of(cp);
      if (s != Character.UnicodeScript.GREEK && s != Character.UnicodeScript.CYRILLIC) {
        return null;
      }
      if (script != null && script != s) {
        return null;
      }
      script = s;
    }
    if (script == null) {
      return null;
    }
    return script == Character.UnicodeScript.GREEK ? greek(lowerWord) : cyrillic(lowerWord);
  }

  private static String cyrillic(String word) {
    StringBuilder sb = new StringBuilder(word.length() + 4);
    for (int i = 0; i < word.length(); i++) {
      char ch = word.charAt(i);
      String latin = cyrillicLetter(ch);
      if (latin != null) {
        sb.append(latin);
        continue;
      }
      // A letter with an accent the table does not list (Ӂ) is read as its base letter (Ж).
      String decomposed = Normalizer.normalize(String.valueOf(ch), Normalizer.Form.NFD);
      for (int k = 0; k < decomposed.length(); k++) {
        char part = decomposed.charAt(k);
        if (Character.getType(part) == Character.NON_SPACING_MARK) {
          continue;
        }
        String base = cyrillicLetter(part);
        sb.append(base != null ? base : String.valueOf(part));
      }
    }
    return fold(sb.toString());
  }

  private static String cyrillicLetter(char ch) {
    return switch (ch) {
      case 'а' -> "a";
      case 'б' -> "b";
      case 'в' -> "v";
      case 'г', 'ґ' -> "g";
      case 'д' -> "d";
      case 'е', 'э' -> "e";
      case 'ж' -> "zh";
      case 'з' -> "z";
      case 'и', 'і' -> "i";
      case 'й', 'ь', 'ы' -> "y";
      case 'к' -> "k";
      case 'л' -> "l";
      case 'м' -> "m";
      case 'н' -> "n";
      case 'о' -> "o";
      case 'п' -> "p";
      case 'р' -> "r";
      case 'с' -> "s";
      case 'т' -> "t";
      case 'у', 'ў' -> "u";
      case 'ф' -> "f";
      case 'х' -> "h";
      case 'ц' -> "ts";
      case 'ч' -> "ch";
      case 'ш' -> "sh";
      case 'щ' -> "sht";
      case 'ъ' -> "a";
      case 'ю' -> "yu";
      case 'я' -> "ya";
      case 'ё' -> "yo";
      case 'є' -> "ye";
      case 'ї' -> "yi";
      case 'ђ' -> "dj";
      case 'ј' -> "j";
      case 'љ' -> "lj";
      case 'њ' -> "nj";
      case 'ћ' -> "c";
      case 'џ', 'ѕ' -> "dz";
      case 'ѓ' -> "gj";
      case 'ќ' -> "kj";
      default -> null;
    };
  }

  private static String greek(String word) {
    // Accents are dropped, but a diaeresis is remembered: it stops a vowel pair being a digraph.
    String decomposed = Normalizer.normalize(word, Normalizer.Form.NFD);
    StringBuilder bases = new StringBuilder(decomposed.length());
    StringBuilder diaeresis = new StringBuilder(decomposed.length());
    for (int i = 0; i < decomposed.length(); i++) {
      char ch = decomposed.charAt(i);
      if (Character.getType(ch) == Character.NON_SPACING_MARK) {
        if (ch == '̈' && diaeresis.length() > 0) {
          diaeresis.setCharAt(diaeresis.length() - 1, 'y');
        }
        continue;
      }
      bases.append(ch);
      diaeresis.append('n');
    }
    StringBuilder sb = new StringBuilder(bases.length() + 4);
    int n = bases.length();
    for (int i = 0; i < n; i++) {
      char ch = bases.charAt(i);
      char next = i + 1 < n ? bases.charAt(i + 1) : 0;
      boolean plainUpsilonNext = next == 'υ' && diaeresis.charAt(i + 1) == 'n';
      if (ch == 'ο' && plainUpsilonNext) {
        sb.append("ou");
        i++;
      } else if ((ch == 'α' || ch == 'ε' || ch == 'η') && plainUpsilonNext) {
        sb.append(greekLetter(ch)).append('v');
        i++;
      } else if (ch == 'γ' && (next == 'γ' || next == 'ξ' || next == 'χ')) {
        sb.append('n');
      } else {
        String latin = greekLetter(ch);
        sb.append(latin != null ? latin : String.valueOf(ch));
      }
    }
    return fold(sb.toString());
  }

  private static String greekLetter(char ch) {
    return switch (ch) {
      case 'α' -> "a";
      case 'β' -> "v";
      case 'γ' -> "g";
      case 'δ' -> "d";
      case 'ε' -> "e";
      case 'ζ' -> "z";
      case 'η', 'ι' -> "i";
      case 'θ' -> "th";
      case 'κ' -> "k";
      case 'λ' -> "l";
      case 'μ' -> "m";
      case 'ν' -> "n";
      case 'ξ' -> "x";
      case 'ο', 'ω' -> "o";
      case 'π' -> "p";
      case 'ρ' -> "r";
      case 'σ', 'ς' -> "s";
      case 'τ' -> "t";
      case 'υ' -> "y";
      case 'φ' -> "f";
      case 'χ' -> "ch";
      case 'ψ' -> "ps";
      default -> null;
    };
  }

  /**
   * Whether two lower-case words are the same once each umlaut and similar letter may be read as
   * either of its accepted spellings, letter by letter: ä as a or ae, ö and ø as o or oe, ü as u or
   * ue, å as a or aa, æ as a or ae, ß as ss. This accepts mixed spellings that one fixed
   * alternative form cannot, such as Froevaenget for Frøvænget. Other letters are compared folded.
   */
  static boolean umlautEquivalent(String a, String b) {
    if (isAscii(a) && isAscii(b)) {
      return false;
    }
    int specials = 0;
    for (int i = 0; i < a.length(); i++) {
      specials += spellings(a.charAt(i)) != null ? 1 : 0;
    }
    for (int i = 0; i < b.length(); i++) {
      specials += spellings(b.charAt(i)) != null ? 1 : 0;
    }
    if (specials == 0 || Math.abs(a.length() - b.length()) > specials) {
      return false;
    }
    // The spellings only add or drop vowels (and write ß as ss), so equivalent words have the same
    // consonants. Checking that first is cheap and settles almost every pair.
    if (!sameConsonants(a, b)) {
      return false;
    }
    return equivalentFrom(a, b);
  }

  /** Whether the word has a letter with two accepted spellings; see {@link #umlautEquivalent}. */
  static boolean hasTwoSpellings(String lower) {
    for (int i = 0; i < lower.length(); i++) {
      if (spellings(lower.charAt(i)) != null) {
        return true;
      }
    }
    return false;
  }

  private static final String[] SPELL_AE = {"ae", "a"};
  private static final String[] SPELL_OE = {"oe", "o"};
  private static final String[] SPELL_UE = {"ue", "u"};
  private static final String[] SPELL_AA = {"aa", "a"};
  private static final String[] SPELL_SS = {"ss"};

  /** Base letter of each character up to U+017F whose fold is one letter; 0 where it is not. */
  private static final char[] BASE = baseLetters();

  private static char[] baseLetters() {
    char[] out = new char[0x180];
    for (char c = 0x80; c < 0x180; c++) {
      String f = fold(String.valueOf(c));
      if (f.length() == 1) {
        out[c] = f.charAt(0);
      }
    }
    return out;
  }

  /**
   * The folded letter of {@code c} where it is one letter, else {@code c} itself; no allocation.
   */
  private static char base(char c) {
    if (c < 0x80) {
      return c;
    }
    char b = c < 0x180 ? BASE[c] : 0;
    return b != 0 ? b : c;
  }

  private static boolean sameConsonants(String a, String b) {
    int[] pa = {0, 0};
    int[] pb = {0, 0};
    while (true) {
      char x = nextConsonant(a, pa);
      char y = nextConsonant(b, pb);
      if (x != y) {
        return false;
      }
      if (x == 0) {
        return true;
      }
    }
  }

  /**
   * The next consonant of {@code s} from position {@code p[0]}, folded; ß gives two s ({@code p[1]}
   * holds the one still to come). 0 at the end.
   */
  private static char nextConsonant(String s, int[] p) {
    if (p[1] > 0) {
      p[1]--;
      return 's';
    }
    while (p[0] < s.length()) {
      char c = s.charAt(p[0]++);
      if (c == 'ß') {
        p[1] = 1;
        return 's';
      }
      if (spellings(c) != null) {
        continue;
      }
      char b = base(c);
      if (b != 'a' && b != 'e' && b != 'i' && b != 'o' && b != 'u' && b != 'y') {
        return b;
      }
    }
    return 0;
  }

  /**
   * Table of which prefixes of {@code a} and {@code b} can be read as the same, filled forwards, so
   * the work is bounded by the product of the lengths. Trying the spellings by backtracking instead
   * takes exponential time on words such as "åååå..." against "aaaa...x".
   */
  private static boolean equivalentFrom(String a, String b) {
    int n = a.length();
    int m = b.length();
    int w = m + 1;
    boolean[] reach = new boolean[(n + 1) * w];
    reach[0] = true;
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < m; j++) {
        if (!reach[i * w + j]) {
          continue;
        }
        char x = a.charAt(i);
        char y = b.charAt(j);
        String[] xs = spellings(x);
        String[] ys = spellings(y);
        if (xs == null && ys == null) {
          if (base(x) == base(y)) {
            reach[(i + 1) * w + j + 1] = true;
          }
          continue;
        }
        if (xs != null && ys != null && x == y) {
          reach[(i + 1) * w + j + 1] = true;
          continue;
        }
        if (xs != null) {
          for (String s : xs) {
            if (b.startsWith(s, j)) {
              reach[(i + 1) * w + j + s.length()] = true;
            }
          }
        }
        if (ys != null) {
          for (String s : ys) {
            if (a.startsWith(s, i)) {
              reach[(i + s.length()) * w + j + 1] = true;
            }
          }
        }
      }
    }
    return reach[n * w + m];
  }

  /**
   * Whether the folded word {@code typed} is {@code folded} with some of its a, o and u written out
   * as ae, aa, oe or ue: {@code beschraenkter} for the legal-form word {@code beschrankter}, folded
   * from beschränkter. Rule-pack words are stored folded, so an umlaut written out in a typed word
   * can only be recognised this way.
   */
  static boolean writtenOut(String typed, String folded) {
    if (typed.length() <= folded.length() || typed.length() > folded.length() * 2) {
      return false;
    }
    return writtenOutFrom(typed, folded);
  }

  /** As {@link #equivalentFrom}: a table filled forwards, bounded by the product of the lengths. */
  private static boolean writtenOutFrom(String typed, String folded) {
    int n = typed.length();
    int m = folded.length();
    boolean[][] reach = new boolean[n + 1][m + 1];
    reach[0][0] = true;
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < m; j++) {
        if (!reach[i][j] || typed.charAt(i) != folded.charAt(j)) {
          continue;
        }
        char f = folded.charAt(j);
        reach[i + 1][j + 1] = true;
        char next = i + 1 < n ? typed.charAt(i + 1) : 0;
        if (((f == 'a' || f == 'o' || f == 'u') && next == 'e') || (f == 'a' && next == 'a')) {
          reach[i + 2][j + 1] = true;
        }
      }
    }
    return reach[n][m];
  }

  /** The accepted plain spellings of an umlaut or similar letter, or null for any other letter. */
  private static String[] spellings(char ch) {
    return switch (ch) {
      case 'ä', 'æ' -> SPELL_AE;
      case 'ö', 'ø' -> SPELL_OE;
      case 'ü' -> SPELL_UE;
      case 'å' -> SPELL_AA;
      case 'ß' -> SPELL_SS;
      default -> null;
    };
  }

  /**
   * Whether a word mixes Latin letters with Greek or Cyrillic ones. No real word does: it is a
   * lookalike letter planted in a word, such as a Cyrillic а in a Latin name.
   */
  static boolean isMixedScript(String word) {
    if (!hasGreekOrCyrillic(word)) {
      return false; // the usual case, decided without looking up scripts
    }
    boolean latin = false;
    boolean other = false;
    int i = 0;
    while (i < word.length()) {
      int cp = word.codePointAt(i);
      i += Character.charCount(cp);
      if (!Character.isLetter(cp)) {
        continue;
      }
      Character.UnicodeScript script = Character.UnicodeScript.of(cp);
      latin |= script == Character.UnicodeScript.LATIN;
      other |=
          script == Character.UnicodeScript.GREEK || script == Character.UnicodeScript.CYRILLIC;
    }
    return latin && other;
  }

  /**
   * Whether the text has a character in a Greek or Cyrillic block: U+0370 to U+052F, U+1C80 to
   * U+1C8F, U+1D26 to U+1D2B, U+1F00 to U+1FFF, U+2DE0 to U+2DFF, U+A640 to U+A69F.
   */
  private static boolean hasGreekOrCyrillic(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if ((c >= 0x370 && c <= 0x52F)
          || (c >= 0x1C80 && c <= 0x1C8F)
          || (c >= 0x1D26 && c <= 0x1D2B)
          || (c >= 0x1F00 && c <= 0x1FFF)
          || (c >= 0x2DE0 && c <= 0x2DFF)
          || (c >= 0xA640 && c <= 0xA69F)) {
        return true;
      }
    }
    return false;
  }

  /** ASCII text is unchanged by NFKC, decomposition and the fold table. */
  private static boolean isAscii(String s) {
    for (int i = 0; i < s.length(); i++) {
      if (s.charAt(i) >= 0x80) {
        return false;
      }
    }
    return true;
  }

  /** Number of words {@link #pieces} would return, without building them. */
  static int countWords(String text) {
    int count = 0;
    boolean inWord = false;
    int i = 0;
    while (i < text.length()) {
      int cp = text.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isLetterOrDigit(cp)) {
        if (!inWord) {
          count++;
          inWord = true;
        }
      } else if (!isApostrophe(cp)) {
        inWord = false;
        if (cp == '&') {
          count++;
        }
      }
    }
    return count;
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
      case 0x0167 -> "t"; // t-stroke (Sami)
      default -> null;
    };
  }

  /**
   * The word as the EPC217-08 SEPA conversion table writes it, in lower case, letters and digits
   * only: ß as s, Æ as a. The table is read for the letter as typed, because it lists a capital and
   * its small letter separately (and not always alike). A letter the table does not list is folded
   * as usual. A word with a letter that is not Latin is returned as it is, so that a lookalike
   * letter never makes it equal to a Latin word.
   */
  static String tableForm(String raw) {
    if (isAscii(raw)) {
      return lower(raw);
    }
    StringBuilder sb = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); ) {
      int cp = raw.codePointAt(i);
      i += Character.charCount(cp);
      Character.UnicodeScript script = Character.UnicodeScript.of(cp);
      if (script != Character.UnicodeScript.LATIN && script != Character.UnicodeScript.COMMON) {
        // The table turns Cyrillic and Greek lookalikes into Latin letters; a word with one is not
        // the same as the Latin word it imitates.
        return lower(raw);
      }
      String out = SepaConversionTable.replacement(cp);
      if (out == null) {
        out = fold(lower(new String(Character.toChars(cp))));
      }
      for (int k = 0; k < out.length(); k++) {
        char ch = out.charAt(k);
        if (Character.isLetterOrDigit(ch)) {
          sb.append(Character.toLowerCase(ch));
        }
      }
    }
    return sb.toString();
  }

  /**
   * Splits into word tokens, keeping original case. Letters and digits are kept, apostrophes are
   * dropped without splitting ("Joe's" becomes "Joes"), an ampersand becomes the word "and" and
   * every other character separates tokens.
   */
  static List<String> tokenize(String text) {
    List<String> out = new ArrayList<>();
    for (Piece piece : pieces(text)) {
      out.add(piece.text());
    }
    return out;
  }

  /** A word and whether a hyphen directly joined it to the previous word. */
  record Piece(String text, boolean joinedToPrevious) {}

  /** Like {@link #tokenize} but remembers hyphen joins: "Smith-Jones" gives two joined pieces. */
  static List<Piece> pieces(String text) {
    List<Piece> out = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    boolean curJoined = false;
    boolean pendingJoin = false;
    int i = 0;
    while (i < text.length()) {
      int cp = text.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isLetterOrDigit(cp)) {
        if (cur.length() == 0) {
          curJoined = pendingJoin;
          pendingJoin = false;
        }
        cur.appendCodePoint(cp);
      } else if (!isApostrophe(cp)) {
        boolean endedWord = cur.length() > 0;
        if (endedWord) {
          out.add(new Piece(cur.toString(), curJoined));
          cur.setLength(0);
        }
        if (isHyphen(cp)) {
          pendingJoin = endedWord || pendingJoin;
        } else {
          pendingJoin = false;
          if (cp == '&') {
            out.add(new Piece("and", false));
          }
        }
      }
    }
    if (cur.length() > 0) {
      out.add(new Piece(cur.toString(), curJoined));
    }
    return out;
  }

  private static boolean isHyphen(int cp) {
    return cp == '-' || (cp >= 0x2010 && cp <= 0x2013);
  }

  private static boolean isApostrophe(int cp) {
    return cp == '\'' || cp == 0x2019 || cp == 0x2018 || cp == '`' || cp == 0x00B4;
  }

  /**
   * Folded lower-case tokens of a text, transliterated when Greek or Cyrillic; used to normalise
   * rule-pack entries.
   */
  static List<String> normalizedTokens(String text) {
    List<String> result = new ArrayList<>();
    for (String raw : tokenize(nfkc(text))) {
      result.add(normalize(lower(raw)));
    }
    return result;
  }

  /**
   * Visual skeleton of a raw (case-preserved) token, used to detect lookalike spoofing. Capital I,
   * digit one and Cyrillic or Greek lookalikes map to the Latin letter they imitate.
   */
  static String skeleton(String rawToken) {
    return skeleton(rawToken, lower(rawToken), false);
  }

  /** Stands for a capital I in a skeleton pattern: either the letter i or an imitation of l. */
  static final char CAPITAL_I = '*';

  /**
   * Whether two skeleton patterns look the same: equal length, and equal at every position, where
   * {@link #CAPITAL_I} on either side also matches i, l or another capital I.
   */
  static boolean looksAlike(String a, String b) {
    if (a.length() != b.length()) {
      return false;
    }
    for (int k = 0; k < a.length(); k++) {
      char x = a.charAt(k);
      char y = b.charAt(k);
      if (x != y && !(x == CAPITAL_I && isIOrL(y)) && !(y == CAPITAL_I && isIOrL(x))) {
        return false;
      }
    }
    return true;
  }

  private static boolean isIOrL(char c) {
    return c == 'i' || c == 'l' || c == CAPITAL_I;
  }

  /**
   * As {@link #skeleton(String)} when the caller already holds the lower-cased token, which is the
   * skeleton itself for plain ASCII words without confusable characters.
   *
   * <p>A capital I is ambiguous: in {@code BarcIays} it imitates l, but in a name held in capitals
   * such as {@code BRICKLEY} or {@code INSTALLS} it is just the letter i, and one word can hold
   * both ({@code ImperiaI}). With {@code capitalIAsWildcard} a capital I becomes {@link
   * #CAPITAL_I}, which {@link #looksAlike} matches with either i or l at that position.
   *
   * @param capitalIAsWildcard write a capital I as {@link #CAPITAL_I} instead of as l
   */
  static String skeleton(String rawToken, String lowerToken, boolean capitalIAsWildcard) {
    if (isAscii(rawToken)) {
      if (!hasAsciiConfusable(rawToken)) {
        return lowerToken;
      }
      char[] out = rawToken.toCharArray();
      for (int k = 0; k < out.length; k++) {
        char ch = out[k];
        if (ch == 'I' && capitalIAsWildcard) {
          out[k] = CAPITAL_I;
        } else if (ch == 'I' || ch == '1' || ch == '|') {
          out[k] = 'l';
        } else if (ch == '0') {
          out[k] = 'o';
        } else if (ch >= 'A' && ch <= 'Z') {
          out[k] = (char) (ch + 32);
        }
      }
      return new String(out);
    }
    StringBuilder sb = new StringBuilder(rawToken.length());
    int i = 0;
    while (i < rawToken.length()) {
      int cp = rawToken.codePointAt(i);
      i += Character.charCount(cp);
      if (cp == 'I' && capitalIAsWildcard) {
        sb.append(CAPITAL_I);
        continue;
      }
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

  private static boolean hasAsciiConfusable(String s) {
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch == 'I' || ch == '1' || ch == '|' || ch == '0') {
        return true;
      }
    }
    return false;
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
