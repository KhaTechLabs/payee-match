package com.khalabs.payeematch.protocol.eu;

import com.khalabs.payeematch.core.LatinText;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Map;

/**
 * The basic Latin character set every PSP in the EPC Verification Of Payee scheme must accept:
 * letters a to z in both cases, digits, space and {@code / - ? : ( ) . , ' +}. Other characters may
 * only be exchanged by prior agreement between PSPs.
 *
 * @author Navjyot Joshi
 */
public final class SepaCharacters {

  private SepaCharacters() {}

  /** Whether every character of {@code text} is in the basic set. */
  public static boolean isBasic(String text) {
    for (int i = 0; i < text.length(); i++) {
      if (!isBasic(text.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static boolean isBasic(char ch) {
    return (ch >= 'a' && ch <= 'z')
        || (ch >= 'A' && ch <= 'Z')
        || (ch >= '0' && ch <= '9')
        || " /-?:().,'+".indexOf(ch) >= 0;
  }

  private static final Map<Integer, String> TABLE = load();

  private static Map<Integer, String> load() {
    Map<Integer, String> table = new HashMap<>();
    try (InputStream in = SepaCharacters.class.getResourceAsStream("sepa-conversion-table.tsv")) {
      if (in == null) {
        throw new IllegalStateException("sepa-conversion-table.tsv is missing");
      }
      BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.isEmpty() || line.charAt(0) == '#') {
          continue;
        }
        int tab = line.indexOf('\t');
        StringBuilder replacement = new StringBuilder();
        for (String code : line.substring(tab + 1).split(" ", -1)) {
          replacement.appendCodePoint(Integer.parseInt(code, 16));
        }
        table.put(Integer.parseInt(line.substring(0, tab), 16), replacement.toString());
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return Map.copyOf(table);
  }

  /**
   * What one character becomes in the basic set, following the EPC217-08 SEPA Conversion Table and
   * the conversions API specification 3.1 adds for JSON ({@code "} {@code <} {@code >} {@code @}
   * become a full stop, {@code &} becomes {@code +}, {@code _} becomes a hyphen). A character the
   * table does not list is transliterated if it is a letter and otherwise replaced by a space.
   */
  static String convert(int cp) {
    if (cp < 0x80 && isBasic((char) cp)) {
      return String.valueOf((char) cp);
    }
    switch (cp) {
      case '&':
        return "+";
      case '"':
        return ".";
      default:
        break;
    }
    String mapped = TABLE.get(cp);
    if (mapped != null) {
      return mapped;
    }
    if (cp == 0x2018 || cp == 0x2019) {
      return "'";
    }
    if (cp >= 0x2010 && cp <= 0x2015) {
      return "-";
    }
    String latin = LatinText.toLatin(new String(Character.toChars(cp)));
    return isBasic(latin) ? latin : " ";
  }

  /**
   * Composes decomposed letters (e and a combining accent) into the single characters the table
   * lists, leaving the few table characters that composition would change, such as U+0344, as they
   * are.
   */
  private static String compose(String name) {
    StringBuilder sb = new StringBuilder(name.length());
    for (int i = 0; i < name.length(); ) {
      int cp = name.codePointAt(i);
      i += Character.charCount(cp);
      String one = new String(Character.toChars(cp));
      if (TABLE.containsKey(cp) && !Normalizer.isNormalized(one, Normalizer.Form.NFC)) {
        sb.append(TABLE.get(cp));
      } else {
        sb.append(one);
      }
    }
    return Normalizer.normalize(sb, Normalizer.Form.NFC);
  }

  /**
   * Converts a name to the basic set for sending, character by character with the EPC217-08 SEPA
   * Conversion Table: accents are removed, ß, Æ and Œ written as s, A and O as the table says,
   * Greek and Cyrillic transliterated, {@code &} written as {@code +} and symbols the table does
   * not keep written as a full stop. Runs of spaces are collapsed, the result is trimmed and cut to
   * {@code max} characters.
   *
   * @return the converted name, empty if nothing of it is left
   */
  public static String toBasic(String name, int max) {
    String text = compose(name);
    StringBuilder sb = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      i += Character.charCount(cp);
      String out = convert(cp);
      for (int k = 0; k < out.length(); k++) {
        char ch = out.charAt(k);
        if (ch == ' ' && (sb.length() == 0 || sb.charAt(sb.length() - 1) == ' ')) {
          continue;
        }
        sb.append(ch);
      }
    }
    int end = sb.length();
    while (end > 0 && sb.charAt(end - 1) == ' ') {
      end--;
    }
    return sb.substring(0, Math.min(end, max)).stripTrailing();
  }
}
