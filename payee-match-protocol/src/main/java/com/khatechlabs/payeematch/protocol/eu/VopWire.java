package com.khatechlabs.payeematch.protocol.eu;

import java.util.List;

/**
 * The JSON messages of the EPC Verification Of Payee inter-PSP API (EPC103-24 v1.1.1), as plain
 * records whose component names are the JSON field names. Any JSON library that maps records
 * (Jackson does) reads and writes them as they are; absent fields are {@code null}. A mapper should
 * leave out null fields when writing and reject unknown fields when reading, since the
 * specification answers an unknown field with a format error.
 *
 * <p>These records hold the message as received, unchecked. {@link EpcVopCodec} validates them and
 * turns them into {@link VopCheck} and {@link VopAnswer}.
 *
 * @author Navjyot Joshi
 */
public final class VopWire {

  /** Path of the API, relative to the responding PSP's base URI from the EPC Directory Service. */
  public static final String PATH = "/vop/v1/payee-verifications";

  /** Request header: the requesting PSP's reference of the request, a UUID. */
  public static final String REQUEST_ID = "X-Request-ID";

  /** Request header: when the requesting PSP sent the request (AT-T056). */
  public static final String REQUEST_TIMESTAMP = "X-Request-Timestamp";

  /** Response header: when the responding PSP sent the response (AT-T061). */
  public static final String RESPONSE_TIMESTAMP = "X-Response-Timestamp";

  /** Media type of an error response. */
  public static final String PROBLEM_JSON = "application/problem+json";

  private VopWire() {}

  /**
   * A VOP request.
   *
   * @param party the payee: a name or an identification code, not both
   * @param partyAccount the payee's account
   * @param partyAgent the responding PSP (AT-C002)
   * @param requestingAgent the requesting PSP (AT-D002)
   * @param unstructuredRemittanceInformation at most one entry: additional information about the
   *     account, such as a sub-account held by the payee at an e-money institution (AT-C007)
   */
  public record Request(
      Party party,
      PartyAccount partyAccount,
      Agent partyAgent,
      Agent requestingAgent,
      List<String> unstructuredRemittanceInformation) {}

  /**
   * The payee.
   *
   * @param name the payee's name (AT-E001), at most 140 characters
   * @param identification an identification code instead of the name (AT-E005), legal persons only
   */
  public record Party(String name, Identification identification) {}

  /**
   * Identification of a legal person.
   *
   * @param organisationId the organisation's identifier
   */
  public record Identification(OrganisationId organisationId) {}

  /**
   * One of an LEI, a BIC or one other identifier.
   *
   * @param lei Legal Entity Identifier
   * @param anyBIC business identifier code of the organisation
   * @param others exactly one other identifier, such as a VAT number
   */
  public record OrganisationId(String lei, String anyBIC, List<GenericOrganisationId> others) {}

  /**
   * An identifier in a named scheme.
   *
   * @param identification the code, at most 256 characters (AT-E005)
   * @param schemeNameCode the scheme as an ISO external code (AT-E013); this or the proprietary
   *     name is required
   * @param schemeNameProprietary the scheme as free text, at most 35 characters
   * @param issuer who assigned the code, at most 35 characters
   */
  public record GenericOrganisationId(
      String identification, String schemeNameCode, String schemeNameProprietary, String issuer) {}

  /**
   * The payee's account.
   *
   * @param iban the IBAN (AT-C001)
   */
  public record PartyAccount(String iban) {}

  /**
   * A PSP.
   *
   * @param financialInstitutionId its identification
   */
  public record Agent(FinancialInstitutionId financialInstitutionId) {}

  /**
   * A PSP's identification.
   *
   * @param bicfi its BIC
   */
  public record FinancialInstitutionId(String bicfi) {}

  /**
   * A successful VOP response (HTTP 200).
   *
   * @param partyNameMatch the result for a name (AT-R001); this or {@code partyIdMatch}
   * @param partyIdMatch the result for an identification code (AT-R011)
   * @param matchedName the payee's name as held by the responding PSP (AT-R010), if and only if the
   *     name result is a close match; at most 140 characters
   */
  public record Response(String partyNameMatch, String partyIdMatch, String matchedName) {}

  /**
   * An error response body, RFC 7807 problem details with the EPC message code.
   *
   * @param type URI reference identifying the problem type
   * @param code the EPC message code, see {@link VopErrorCode}
   * @param title short human-readable summary, at most 70 characters
   * @param status the HTTP status
   * @param detail explanation of this occurrence, at most 500 characters; never contains a name
   * @param instance JSON pointer to the part of the request at fault, at most 256 characters
   */
  public record ProblemBody(
      String type, String code, String title, Integer status, String detail, String instance) {}
}
