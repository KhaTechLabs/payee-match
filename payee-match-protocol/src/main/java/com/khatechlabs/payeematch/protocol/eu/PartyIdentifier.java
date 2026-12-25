package com.khatechlabs.payeematch.protocol.eu;

import java.util.Optional;

/**
 * An identification code of a legal person, sent instead of its name: an LEI, a BIC, or a code in a
 * named scheme such as a VAT or company registration number.
 *
 * @param kind how the scheme is named
 * @param scheme {@code LEI}, {@code BIC}, the ISO external code (for example {@code TXID}) or the
 *     proprietary scheme name; responding PSPs list the schemes they support in the EPC Directory
 *     Service
 * @param value the code as sent
 * @param issuer who assigned the code, if given
 *
 * @author Navjyot Joshi
 */
public record PartyIdentifier(Kind kind, String scheme, String value, Optional<String> issuer) {

  /** How the identification scheme is named. */
  public enum Kind {
    /** Legal Entity Identifier, sent as {@code lei}. */
    LEI,
    /** Business identifier code of the organisation, sent as {@code anyBIC}. */
    BIC,
    /** A scheme named by an ISO external code, sent as {@code schemeNameCode}. */
    SCHEME_CODE,
    /** A scheme named in free text, sent as {@code schemeNameProprietary}. */
    PROPRIETARY
  }

  /** Validates. */
  public PartyIdentifier {
    if (kind == null) {
      throw new IllegalArgumentException("kind must not be null");
    }
    if (scheme == null || scheme.isBlank()) {
      throw new IllegalArgumentException("scheme must not be blank");
    }
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("value must not be blank");
    }
    issuer = issuer == null ? Optional.empty() : issuer;
  }

  /** A Legal Entity Identifier. */
  public static PartyIdentifier lei(String value) {
    return new PartyIdentifier(Kind.LEI, "LEI", value, Optional.empty());
  }

  /** The BIC of the organisation. */
  public static PartyIdentifier bic(String value) {
    return new PartyIdentifier(Kind.BIC, "BIC", value, Optional.empty());
  }

  /** A code in a scheme named by an ISO external code, such as {@code TXID} for a tax number. */
  public static PartyIdentifier code(String schemeCode, String value) {
    return new PartyIdentifier(Kind.SCHEME_CODE, schemeCode, value, Optional.empty());
  }

  /** A code in a scheme named in free text. */
  public static PartyIdentifier proprietary(String schemeName, String value) {
    return new PartyIdentifier(Kind.PROPRIETARY, schemeName, value, Optional.empty());
  }

  /** Returns a copy naming the issuer. */
  public PartyIdentifier withIssuer(String value) {
    return new PartyIdentifier(kind, scheme, this.value, Optional.ofNullable(value));
  }

  /**
   * Whether this code and {@code other} are the same code in the same scheme, after the clean-up
   * the EPC matching recommendations ask for: case is ignored and everything but letters and digits
   * is removed ({@code DE 123.456.789} equals {@code de123456789}). There is no close match on a
   * code.
   */
  public boolean sameCodeAs(PartyIdentifier other) {
    return other != null
        && scheme.equalsIgnoreCase(other.scheme)
        && clean(value).equals(clean(other.value));
  }

  static String clean(String code) {
    StringBuilder sb = new StringBuilder(code.length());
    int i = 0;
    while (i < code.length()) {
      int cp = code.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isLetterOrDigit(cp)) {
        sb.appendCodePoint(Character.toLowerCase(cp));
      }
    }
    return sb.toString();
  }

  @Override
  public String toString() {
    return "PartyIdentifier[" + kind + " " + scheme + "]";
  }
}
