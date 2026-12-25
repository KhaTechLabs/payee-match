package com.khatechlabs.payeematch.security.eidas;

import java.util.Locale;
import java.util.Optional;

/**
 * The PSP identifier an eIDAS certificate for PSD2 carries in its subject's organizationIdentifier
 * (ETSI TS 119 495, GEN-5.2.1-3): {@code PSD}, the country of the national competent authority, the
 * authority's short identifier and the PSP's authorisation number at that authority, as in {@code
 * PSDDE-BAFIN-123456}. In the EPC Verification Of Payee scheme the authorisation number (NAN) is
 * checked against the requesting BIC in the EPC Directory Service.
 *
 * @param country ISO 3166 country of the authority, for example {@code DE}
 * @param authority the authority's identifier, for example {@code BAFIN}
 * @param authorisationNumber the PSP's authorisation number as the authority writes it
 *
 * @author Navjyot Joshi
 */
public record Psd2Identifier(String country, String authority, String authorisationNumber) {

  /** Validates and upper-cases. */
  public Psd2Identifier {
    if (country == null || !country.matches("[A-Za-z]{2}")) {
      throw new IllegalArgumentException("country must be two letters");
    }
    if (authority == null || !authority.matches("[A-Za-z]{2,8}")) {
      throw new IllegalArgumentException("authority must be 2 to 8 letters");
    }
    if (authorisationNumber == null || authorisationNumber.isBlank()) {
      throw new IllegalArgumentException("authorisationNumber must not be blank");
    }
    country = country.toUpperCase(Locale.ROOT);
    authority = authority.toUpperCase(Locale.ROOT);
    authorisationNumber = authorisationNumber.toUpperCase(Locale.ROOT);
  }

  /**
   * Reads an organizationIdentifier value; empty if it is not a PSD2 identifier (another kind of
   * organisation identifier, such as {@code VATDE-123456789}, or a malformed one).
   */
  public static Optional<Psd2Identifier> parse(String value) {
    if (value == null || value.length() < 9 || !value.regionMatches(true, 0, "PSD", 0, 3)) {
      return Optional.empty();
    }
    if (value.charAt(5) != '-') {
      return Optional.empty();
    }
    int second = value.indexOf('-', 6);
    if (second < 0 || second == value.length() - 1) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          new Psd2Identifier(
              value.substring(3, 5), value.substring(6, second), value.substring(second + 1)));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  /** The identifier as written in a certificate, for example {@code PSDDE-BAFIN-123456}. */
  @Override
  public String toString() {
    return "PSD" + country + "-" + authority + "-" + authorisationNumber;
  }
}
