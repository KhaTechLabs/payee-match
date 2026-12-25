package com.khatechlabs.payeematch.protocol.eu;

import java.util.Locale;
import java.util.Optional;

/**
 * A Business Identifier Code (ISO 9362) of a financial institution: four characters for the
 * institution, two letters for the country, two for the location and an optional three for the
 * branch. An eight-character BIC is the same as the eleven-character one ending in {@code XXX}.
 *
 * @param value the BIC as given, upper case, 8 or 11 characters
 *
 * @author Navjyot Joshi
 */
public record Bic(String value) {

  /**
   * Validates.
   *
   * @throws IllegalArgumentException if the value is not a well-formed BIC
   */
  public Bic {
    if (!isWellFormed(value)) {
      throw new IllegalArgumentException("Invalid BIC");
    }
  }

  /**
   * Reads a BIC, upper-casing it.
   *
   * @throws IllegalArgumentException if it is not a well-formed BIC
   */
  public static Bic parse(String text) {
    if (text == null) {
      throw new IllegalArgumentException("Invalid BIC");
    }
    return new Bic(text.toUpperCase(Locale.ROOT));
  }

  /** The BIC if {@code text} is a well-formed one. */
  public static Optional<Bic> tryParse(String text) {
    if (text == null) {
      return Optional.empty();
    }
    String upper = text.toUpperCase(Locale.ROOT);
    return isWellFormed(upper) ? Optional.of(new Bic(upper)) : Optional.empty();
  }

  /** The country of the institution. */
  public String country() {
    return value.substring(4, 6);
  }

  /** The eleven-character form: an eight-character BIC gets the branch code {@code XXX}. */
  public String bic11() {
    return value.length() == 11 ? value : value + "XXX";
  }

  /** Whether both name the same institution and branch, treating BICs of 8 and 11 alike. */
  public boolean sameAs(Bic other) {
    return other != null && bic11().equals(other.bic11());
  }

  private static boolean isWellFormed(String v) {
    if (v == null || (v.length() != 8 && v.length() != 11)) {
      return false;
    }
    for (int i = 0; i < v.length(); i++) {
      char ch = v.charAt(i);
      boolean letter = ch >= 'A' && ch <= 'Z';
      boolean digit = ch >= '0' && ch <= '9';
      if ((i >= 4 && i < 6) ? !letter : !(letter || digit)) {
        return false;
      }
    }
    return true;
  }

  @Override
  public String toString() {
    return value;
  }
}
