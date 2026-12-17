package com.khatechlabs.payeematch.protocol.eu;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Converts between the EPC Verification Of Payee messages ({@link VopWire}) and the checked {@link
 * VopCheck} and {@link VopAnswer}, applying the rules of the EPC VOP inter-PSP API specification
 * (EPC103-24 v1.1.1). Stateless and thread-safe.
 *
 * <p>A received request that breaks a rule is rejected with a {@link VopException} carrying {@link
 * VopErrorCode#FORMAT_ERROR} (or {@link VopErrorCode#TIMESTAMP_INVALID}) and a JSON pointer to the
 * field at fault, so the responder can return the error response the specification asks for. Error
 * details never repeat names, IBANs or codes.
 *
 * @author Navjyot Joshi
 */
public final class EpcVopCodec {

  private static final int NAME_MAX = 140;
  private static final int ID_MAX = 256;
  private static final int SCHEME_MAX = 35;
  private static final int SCHEME_CODE_MAX = 4;
  private static final int INFO_MAX = 140;

  private EpcVopCodec() {}

  /**
   * Reads and checks a received request (responder side).
   *
   * @param requestId the {@code X-Request-ID} header
   * @param timestamp the {@code X-Request-Timestamp} header; only its format is checked here
   * @param body the parsed body
   * @throws VopException if a header or the body breaks a rule of the specification
   */
  public static VopCheck decodeRequest(String requestId, String timestamp, VopWire.Request body) {
    UUID id = requestId(requestId);
    var time = VopTimestamp.parse(timestamp);
    if (body == null) {
      throw format("Request body missing", "");
    }
    VopWire.Party party = required(body.party(), "/party");
    boolean hasName = party.name() != null;
    boolean hasId = party.identification() != null;
    if (hasName && hasId) {
      throw format("Name and identification code are mutually exclusive", "/party");
    }
    if (!hasName && !hasId) {
      throw format("Either a name or an identification code is required", "/party");
    }
    Optional<String> name = Optional.empty();
    Optional<PartyIdentifier> identifier = Optional.empty();
    if (hasName) {
      text(party.name(), NAME_MAX, "/party/name");
      name = Optional.of(party.name());
    } else {
      identifier = Optional.of(identifier(party.identification()));
    }
    VopWire.PartyAccount account = required(body.partyAccount(), "/partyAccount");
    Iban iban =
        Iban.tryParse(required(account.iban(), "/partyAccount/iban"))
            .filter(i -> i.value().equals(account.iban()))
            .orElseThrow(() -> format("Invalid IBAN", "/partyAccount/iban"));
    Bic responder = agent(body.partyAgent(), "/partyAgent");
    Bic requester = agent(body.requestingAgent(), "/requestingAgent");
    Optional<String> info = Optional.empty();
    List<String> remittance = body.unstructuredRemittanceInformation();
    if (remittance != null) {
      if (remittance.size() > 1) {
        throw format("At most one entry is allowed", "/unstructuredRemittanceInformation");
      }
      if (remittance.size() == 1) {
        text(remittance.get(0), INFO_MAX, "/unstructuredRemittanceInformation/0");
        info = Optional.of(remittance.get(0));
      }
    }
    return new VopCheck(id, time, iban, name, identifier, responder, requester, info);
  }

  /** Builds the response body for an answer (responder side). */
  public static VopWire.Response encodeResponse(VopAnswer answer) {
    return new VopWire.Response(
        answer.nameMatch().map(Enum::name).orElse(null),
        answer.idMatch().map(Enum::name).orElse(null),
        answer.matchedName().orElse(null));
  }

  /** Builds the body of a request to send (requester side); headers come from the check. */
  public static VopWire.Request encodeRequest(VopCheck check) {
    VopWire.Party party;
    if (check.name().isPresent()) {
      party = new VopWire.Party(check.name().get(), null);
    } else {
      PartyIdentifier pid = check.identifier().get();
      VopWire.OrganisationId org =
          switch (pid.kind()) {
            case LEI -> new VopWire.OrganisationId(pid.value(), null, null);
            case BIC -> new VopWire.OrganisationId(null, pid.value(), null);
            case SCHEME_CODE ->
                new VopWire.OrganisationId(
                    null,
                    null,
                    List.of(
                        new VopWire.GenericOrganisationId(
                            pid.value(), pid.scheme(), null, pid.issuer().orElse(null))));
            case PROPRIETARY ->
                new VopWire.OrganisationId(
                    null,
                    null,
                    List.of(
                        new VopWire.GenericOrganisationId(
                            pid.value(), null, pid.scheme(), pid.issuer().orElse(null))));
          };
      party = new VopWire.Party(null, new VopWire.Identification(org));
    }
    return new VopWire.Request(
        party,
        new VopWire.PartyAccount(check.iban().value()),
        agent(check.responder()),
        agent(check.requester()),
        check.accountInformation().map(List::of).orElse(null));
  }

  /** The {@code X-Request-ID} header value of a check. */
  public static String requestIdHeader(VopCheck check) {
    return check.requestId().toString();
  }

  /** The {@code X-Request-Timestamp} header value of a check. */
  public static String timestampHeader(VopCheck check) {
    return VopTimestamp.format(check.timestamp().toInstant());
  }

  /**
   * Reads and checks a response from a responding PSP (requester side).
   *
   * @throws VopException with {@link VopErrorCode#FORMAT_ERROR} if the response breaks a rule, for
   *     example a close match without a name
   */
  public static VopAnswer decodeResponse(VopWire.Response body) {
    if (body == null) {
      throw format("Response body missing", "");
    }
    try {
      return new VopAnswer(
          code(body.partyNameMatch(), "/partyNameMatch"),
          code(body.partyIdMatch(), "/partyIdMatch"),
          Optional.ofNullable(body.matchedName()));
    } catch (IllegalArgumentException e) {
      throw format("Invalid response: " + e.getMessage(), "");
    }
  }

  /**
   * Whether {@code value} is a VOP text of at most {@code max} characters: at least one character,
   * no leading whitespace and no control characters.
   */
  static boolean isText(String value, int max) {
    if (value == null || value.isEmpty() || Character.isWhitespace(value.codePointAt(0))) {
      return false;
    }
    if (value.codePointCount(0, value.length()) > max) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      if (Character.isISOControl(value.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static Optional<VopMatchCode> code(String value, String pointer) {
    if (value == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(VopMatchCode.valueOf(value));
    } catch (IllegalArgumentException e) {
      throw format("Unknown result code", pointer);
    }
  }

  private static UUID requestId(String header) {
    try {
      if (header != null && header.length() == 36) {
        return UUID.fromString(header);
      }
    } catch (IllegalArgumentException e) {
      // Reported below.
    }
    throw format("X-Request-ID header missing or not a UUID", null);
  }

  private static PartyIdentifier identifier(VopWire.Identification identification) {
    String base = "/party/identification/organisationId";
    VopWire.OrganisationId org = required(identification.organisationId(), base);
    int given =
        (org.lei() != null ? 1 : 0)
            + (org.anyBIC() != null ? 1 : 0)
            + (org.others() != null ? 1 : 0);
    if (given != 1) {
      throw format("Exactly one of lei, anyBIC and others is required", base);
    }
    if (org.lei() != null) {
      if (!Lei.isValid(org.lei()) || !org.lei().equals(org.lei().toUpperCase(Locale.ROOT))) {
        throw format("Invalid LEI", base + "/lei");
      }
      return PartyIdentifier.lei(org.lei());
    }
    if (org.anyBIC() != null) {
      if (Bic.tryParse(org.anyBIC()).filter(b -> b.value().equals(org.anyBIC())).isEmpty()) {
        throw format("Invalid BIC", base + "/anyBIC");
      }
      return PartyIdentifier.bic(org.anyBIC());
    }
    if (org.others().size() != 1) {
      throw format("Exactly one entry is required", base + "/others");
    }
    String at = base + "/others/0";
    VopWire.GenericOrganisationId other = required(org.others().get(0), at);
    String code0 = required(other.identification(), at + "/identification");
    text(code0, ID_MAX, at + "/identification");
    reference(code0, at + "/identification");
    boolean code = other.schemeNameCode() != null;
    boolean proprietary = other.schemeNameProprietary() != null;
    if (code == proprietary) {
      throw format("Exactly one of schemeNameCode and schemeNameProprietary is required", at);
    }
    if (other.issuer() != null) {
      text(other.issuer(), SCHEME_MAX, at + "/issuer");
    }
    PartyIdentifier pid;
    if (code) {
      if (!isSchemeCode(other.schemeNameCode())) {
        throw format("Invalid scheme code", at + "/schemeNameCode");
      }
      pid = PartyIdentifier.code(other.schemeNameCode(), other.identification());
    } else {
      text(other.schemeNameProprietary(), SCHEME_MAX, at + "/schemeNameProprietary");
      pid = PartyIdentifier.proprietary(other.schemeNameProprietary(), other.identification());
    }
    return pid.withIssuer(other.issuer());
  }

  private static boolean isSchemeCode(String value) {
    if (value.isEmpty() || value.length() > SCHEME_CODE_MAX) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (!((ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9'))) {
        return false;
      }
    }
    return true;
  }

  private static Bic agent(VopWire.Agent agent, String pointer) {
    VopWire.Agent a = required(agent, pointer);
    VopWire.FinancialInstitutionId fi =
        required(a.financialInstitutionId(), pointer + "/financialInstitutionId");
    String at = pointer + "/financialInstitutionId/bicfi";
    String bicfi = required(fi.bicfi(), at);
    // The Rulebook (AT-C002, AT-D002) and the API specification (BICFI pattern) allow only the
    // eleven-character form on the wire.
    return Bic.tryParse(bicfi)
        .filter(b -> b.value().length() == 11 && b.value().equals(bicfi))
        .orElseThrow(() -> format("Invalid BIC: eleven upper-case characters are required", at));
  }

  private static VopWire.Agent agent(Bic bic) {
    return new VopWire.Agent(new VopWire.FinancialInstitutionId(bic.bic11()));
  }

  /**
   * An identification code is a reference field: basic Latin only, not starting or ending with a
   * slash and without two slashes in a row (EPC217-08 section 6.3).
   */
  private static void reference(String value, String pointer) {
    if (!SepaCharacters.isBasic(value)
        || value.startsWith("/")
        || value.endsWith("/")
        || value.contains("//")) {
      throw format(
          "Must use basic Latin characters and neither start or end with / nor contain //",
          pointer);
    }
  }

  private static void text(String value, int max, String pointer) {
    if (!isText(value, max)) {
      throw format(
          "Must be 1 to " + max + " characters, without leading whitespace or control characters",
          pointer);
    }
  }

  private static <T> T required(T value, String pointer) {
    if (value == null) {
      throw format("Missing mandatory field", pointer);
    }
    return value;
  }

  private static VopException format(String detail, String pointer) {
    return new VopException(VopErrorCode.FORMAT_ERROR, detail, pointer);
  }
}
