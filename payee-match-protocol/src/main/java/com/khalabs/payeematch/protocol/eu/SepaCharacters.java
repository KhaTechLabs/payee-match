package com.khalabs.payeematch.protocol.eu;

import com.khalabs.payeematch.core.LatinText;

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

  /**
   * Converts a name to the basic set for sending: accents are removed, letters such as ß, Ł and Æ
   * written out, Greek and Cyrillic transliterated, an ampersand written as {@code +}, apostrophe
   * and hyphen lookalikes made plain, and any other character replaced by a space. Runs of spaces
   * are collapsed, the result is trimmed and cut to {@code max} characters.
   *
   * @return the converted name, empty if nothing of it is left
   */
  public static String toBasic(String name, int max) {
    String latin = LatinText.toLatin(name);
    StringBuilder sb = new StringBuilder(latin.length());
    boolean space = true;
    for (int i = 0; i < latin.length(); i++) {
      char ch = latin.charAt(i);
      char out;
      if (ch == '&') {
        out = '+';
      } else if (ch == '‘' || ch == '’' || ch == '`' || ch == '´') {
        out = '\'';
      } else if (ch >= '‐' && ch <= '―') {
        out = '-';
      } else if (isBasic(ch)) {
        out = ch;
      } else {
        out = ' ';
      }
      if (out == ' ') {
        if (!space) {
          sb.append(' ');
        }
        space = true;
      } else {
        sb.append(out);
        space = false;
      }
    }
    int end = sb.length();
    while (end > 0 && sb.charAt(end - 1) == ' ') {
      end--;
    }
    String result = sb.substring(0, Math.min(end, max));
    return result.stripTrailing();
  }
}
