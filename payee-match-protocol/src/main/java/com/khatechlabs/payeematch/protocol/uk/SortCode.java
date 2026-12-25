package com.khatechlabs.payeematch.protocol.uk;

/**
 * A UK sort code: six digits, identifying the institution and branch.
 *
 * @param digits the six digits without separators, for example {@code 123456}
 *
 * @author Navjyot Joshi
 */
public record SortCode(String digits) {

  /** Validates. */
  public SortCode {
    if (digits == null || digits.length() != 6 || !allDigits(digits)) {
      throw new IllegalArgumentException("sort code must be six digits");
    }
  }

  /**
   * Parses a sort code written as {@code 123456}, {@code 12-34-56} or {@code 12 34 56}.
   *
   * @throws IllegalArgumentException if the text is not a sort code
   */
  public static SortCode parse(String text) {
    if (text == null) {
      throw new IllegalArgumentException("sort code must be six digits");
    }
    String t = text.strip();
    if (t.length() == 8) {
      char sep = t.charAt(2);
      if ((sep == '-' || sep == ' ') && t.charAt(5) == sep) {
        t = t.substring(0, 2) + t.substring(3, 5) + t.substring(6);
      }
    }
    return new SortCode(t);
  }

  /** The digit at a position from 0 to 5. */
  int digit(int index) {
    return digits.charAt(index) - '0';
  }

  static boolean allDigits(String s) {
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch < '0' || ch > '9') {
        return false;
      }
    }
    return true;
  }

  /** The sort code in the usual {@code 12-34-56} form. */
  @Override
  public String toString() {
    return digits.substring(0, 2) + "-" + digits.substring(2, 4) + "-" + digits.substring(4);
  }
}
