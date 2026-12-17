package com.khatechlabs.payeematch.protocol.eu;

import java.util.Locale;

/**
 * A Legal Entity Identifier (ISO 17442): 18 letters or digits followed by two check digits, valid
 * when the whole code is 1 modulo 97.
 *
 * @author Navjyot Joshi
 */
public final class Lei {

  private Lei() {}

  /** Whether {@code text} is a well-formed LEI with correct check digits; case is ignored. */
  public static boolean isValid(String text) {
    if (text == null || text.length() != 20) {
      return false;
    }
    String upper = text.toUpperCase(Locale.ROOT);
    for (int i = 0; i < 20; i++) {
      char ch = upper.charAt(i);
      boolean letter = ch >= 'A' && ch <= 'Z';
      boolean digit = ch >= '0' && ch <= '9';
      if (i < 18 ? !(letter || digit) : !digit) {
        return false;
      }
    }
    return Iban.mod97(upper) == 1;
  }
}
