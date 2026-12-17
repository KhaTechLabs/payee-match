package com.khatechlabs.payeematch.protocol.uk;

/**
 * Converts UK account numbers of non-standard length to the eight digits used for payments and
 * modulus checking.
 *
 * <p>Six and seven digit numbers are always padded with leading zeros. Nine and ten digit numbers
 * depend on the institution, so the caller chooses the rule; Vocalink's public modulus checking
 * specification lists which institution uses which.
 *
 * @author Navjyot Joshi
 */
public final class UkAccountNumbers {

  /** How to reduce a nine or ten digit account number to eight digits. */
  public enum LongNumberRule {
    /** Keep the first eight digits. */
    FIRST_EIGHT,
    /** Keep the last eight digits. */
    LAST_EIGHT,
    /**
     * Nine digits: the first digit replaces the last digit of the sort code, and the last eight
     * digits are the account number. Use {@link #standardiseWithSortCode}.
     */
    MOVE_FIRST_DIGIT_TO_SORT_CODE
  }

  /** A sort code and account number after conversion. */
  public record Standardised(SortCode sortCode, String accountNumber) {}

  private UkAccountNumbers() {}

  /**
   * Converts an account number of six to ten digits to eight digits. Spaces and hyphens are
   * ignored.
   *
   * @param rule how to treat nine and ten digit numbers; ignored for shorter ones, and {@link
   *     LongNumberRule#MOVE_FIRST_DIGIT_TO_SORT_CODE} is not allowed here
   * @throws IllegalArgumentException if the number is not six to ten digits, or needs a rule that
   *     was not given
   */
  public static String standardise(String accountNumber, LongNumberRule rule) {
    if (rule == LongNumberRule.MOVE_FIRST_DIGIT_TO_SORT_CODE) {
      throw new IllegalArgumentException(
          "this rule changes the sort code; use standardiseWithSortCode");
    }
    String d = digitsOnly(accountNumber);
    return switch (d.length()) {
      case 6 -> "00" + d;
      case 7 -> "0" + d;
      case 8 -> d;
      case 9, 10 -> {
        if (rule == null) {
          throw new IllegalArgumentException(
              "a nine or ten digit account number needs the institution's rule");
        }
        yield rule == LongNumberRule.FIRST_EIGHT ? d.substring(0, 8) : d.substring(d.length() - 8);
      }
      default -> throw new IllegalArgumentException("account number must be six to ten digits");
    };
  }

  /**
   * Converts a sort code and account number together, which only {@link
   * LongNumberRule#MOVE_FIRST_DIGIT_TO_SORT_CODE} needs; other rules leave the sort code unchanged.
   */
  public static Standardised standardiseWithSortCode(
      SortCode sortCode, String accountNumber, LongNumberRule rule) {
    if (rule != LongNumberRule.MOVE_FIRST_DIGIT_TO_SORT_CODE) {
      return new Standardised(sortCode, standardise(accountNumber, rule));
    }
    String d = digitsOnly(accountNumber);
    if (d.length() != 9) {
      return new Standardised(sortCode, standardise(accountNumber, null));
    }
    SortCode moved = new SortCode(sortCode.digits().substring(0, 5) + d.charAt(0));
    return new Standardised(moved, d.substring(1));
  }

  private static String digitsOnly(String accountNumber) {
    if (accountNumber == null) {
      throw new IllegalArgumentException("account number must be six to ten digits");
    }
    StringBuilder sb = new StringBuilder(accountNumber.length());
    for (int i = 0; i < accountNumber.length(); i++) {
      char ch = accountNumber.charAt(i);
      if (ch >= '0' && ch <= '9') {
        sb.append(ch);
      } else if (ch != ' ' && ch != '-') {
        throw new IllegalArgumentException("account number must contain only digits");
      }
    }
    return sb.toString();
  }
}
