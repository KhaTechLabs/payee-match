package com.khatechlabs.payeematch.protocol.eu;

import com.khatechlabs.payeematch.protocol.AccountIdentifier;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * An International Bank Account Number (ISO 13616) that passed the structural checks: a known
 * country, the length registered for that country and the mod-97 check digits. Held in electronic
 * form, upper case without spaces.
 *
 * <p>The country decides which rule pack applies to the names held for the account.
 *
 * @param value the IBAN in electronic form, for example {@code DE89370400440532013000}
 *
 * @author Navjyot Joshi
 */
public record Iban(String value) implements AccountIdentifier {

  /** IBAN length per country, from the public IBAN registry. */
  private static final Map<String, Integer> LENGTHS =
      Map.ofEntries(
          Map.entry("AD", 24),
          Map.entry("AE", 23),
          Map.entry("AL", 28),
          Map.entry("AT", 20),
          Map.entry("AZ", 28),
          Map.entry("BA", 20),
          Map.entry("BE", 16),
          Map.entry("BG", 22),
          Map.entry("BH", 22),
          Map.entry("BR", 29),
          Map.entry("BY", 28),
          Map.entry("CH", 21),
          Map.entry("CR", 22),
          Map.entry("CY", 28),
          Map.entry("CZ", 24),
          Map.entry("DE", 22),
          Map.entry("DK", 18),
          Map.entry("DO", 28),
          Map.entry("EE", 20),
          Map.entry("EG", 29),
          Map.entry("ES", 24),
          Map.entry("FI", 18),
          Map.entry("FO", 18),
          Map.entry("FR", 27),
          Map.entry("GB", 22),
          Map.entry("GE", 22),
          Map.entry("GI", 23),
          Map.entry("GL", 18),
          Map.entry("GR", 27),
          Map.entry("GT", 28),
          Map.entry("HR", 21),
          Map.entry("HU", 28),
          Map.entry("IE", 22),
          Map.entry("IL", 23),
          Map.entry("IQ", 23),
          Map.entry("IS", 26),
          Map.entry("IT", 27),
          Map.entry("JO", 30),
          Map.entry("KW", 30),
          Map.entry("KZ", 20),
          Map.entry("LB", 28),
          Map.entry("LC", 32),
          Map.entry("LI", 21),
          Map.entry("LT", 20),
          Map.entry("LU", 20),
          Map.entry("LV", 21),
          Map.entry("MC", 27),
          Map.entry("MD", 24),
          Map.entry("ME", 22),
          Map.entry("MK", 19),
          Map.entry("MR", 27),
          Map.entry("MT", 31),
          Map.entry("MU", 30),
          Map.entry("NL", 18),
          Map.entry("NO", 15),
          Map.entry("PK", 24),
          Map.entry("PL", 28),
          Map.entry("PS", 29),
          Map.entry("PT", 25),
          Map.entry("QA", 29),
          Map.entry("RO", 24),
          Map.entry("RS", 22),
          Map.entry("SA", 24),
          Map.entry("SC", 31),
          Map.entry("SE", 24),
          Map.entry("SI", 19),
          Map.entry("SK", 24),
          Map.entry("SM", 27),
          Map.entry("ST", 25),
          Map.entry("SV", 28),
          Map.entry("TL", 23),
          Map.entry("TN", 24),
          Map.entry("TR", 26),
          Map.entry("UA", 29),
          Map.entry("VA", 22),
          Map.entry("VG", 24),
          Map.entry("XK", 20));

  /**
   * Validates the electronic form.
   *
   * @throws IllegalArgumentException if the value is not a valid IBAN; the message never repeats
   *     the value
   */
  public Iban {
    String problem = problem(value);
    if (problem != null) {
      throw new IllegalArgumentException("Invalid IBAN: " + problem);
    }
  }

  /**
   * Reads an IBAN as typed or printed: spaces are removed and letters upper-cased.
   *
   * @throws IllegalArgumentException if it is not a valid IBAN
   */
  public static Iban parse(String text) {
    if (text == null) {
      throw new IllegalArgumentException("Invalid IBAN: missing");
    }
    return new Iban(electronic(text));
  }

  /** The IBAN if {@code text} is a valid one, as typed or printed. */
  public static Optional<Iban> tryParse(String text) {
    if (text == null) {
      return Optional.empty();
    }
    String e = electronic(text);
    return problem(e) == null ? Optional.of(new Iban(e)) : Optional.empty();
  }

  private static String electronic(String text) {
    StringBuilder sb = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (ch != ' ') {
        sb.append(ch);
      }
    }
    return sb.toString().toUpperCase(Locale.ROOT);
  }

  /** Why {@code e} is not a valid IBAN, or null if it is. */
  private static String problem(String e) {
    if (e == null) {
      return "missing";
    }
    if (e.length() < 5) {
      return "too short";
    }
    for (int i = 0; i < e.length(); i++) {
      char ch = e.charAt(i);
      boolean letter = ch >= 'A' && ch <= 'Z';
      boolean digit = ch >= '0' && ch <= '9';
      if ((i < 2 && !letter) || (i >= 2 && i < 4 && !digit) || (i >= 4 && !letter && !digit)) {
        return "wrong characters";
      }
    }
    Integer length = LENGTHS.get(e.substring(0, 2));
    if (length == null) {
      return "unknown country";
    }
    if (e.length() != length) {
      return "wrong length for its country";
    }
    if (mod97(e.substring(4) + e.substring(0, 4)) != 1) {
      return "wrong check digits";
    }
    return null;
  }

  /** ISO 7064 mod 97-10 over digits and letters (A=10 ... Z=35). */
  static int mod97(String text) {
    int rest = 0;
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (ch >= '0' && ch <= '9') {
        rest = (rest * 10 + (ch - '0')) % 97;
      } else {
        rest = (rest * 100 + (ch - 'A' + 10)) % 97;
      }
    }
    return rest;
  }

  /** The ISO 3166 country of the account, the first two letters. */
  @Override
  public String country() {
    return value.substring(0, 2);
  }

  /** The country-specific part after the check digits. */
  public String bban() {
    return value.substring(4);
  }

  /** The IBAN in groups of four, as printed: {@code DE89 3704 0044 0532 0130 00}. */
  public String printed() {
    StringBuilder sb = new StringBuilder(value.length() + value.length() / 4);
    for (int i = 0; i < value.length(); i++) {
      if (i > 0 && i % 4 == 0) {
        sb.append(' ');
      }
      sb.append(value.charAt(i));
    }
    return sb.toString();
  }

  /** The IBAN with all but the country, check digits and last four characters masked, for logs. */
  public String masked() {
    StringBuilder sb = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      sb.append(i < 4 || i >= value.length() - 4 ? value.charAt(i) : '*');
    }
    return sb.toString();
  }

  @Override
  public String toString() {
    return masked();
  }
}
