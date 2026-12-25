package com.khatechlabs.payeematch.protocol.eu;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * A checked VOP request: the payee's IBAN with either the payee's name or an identification code,
 * and the two PSPs. Built by {@link EpcVopCodec} from a received message, or by a requester to
 * send.
 *
 * @param requestId the requesting PSP's reference (header {@code X-Request-ID})
 * @param timestamp when the requesting PSP sent it (header {@code X-Request-Timestamp}, AT-T056)
 * @param iban the payee's account (AT-C001)
 * @param name the payee's name (AT-E001); present exactly when {@code identifier} is not
 * @param identifier the payee's identification code (AT-E005, AT-E013), legal persons only
 * @param responder the responding PSP (AT-C002)
 * @param requester the requesting PSP (AT-D002)
 * @param accountInformation additional information about the account, such as a sub-account
 *     (AT-C007)
 *
 * @author Navjyot Joshi
 */
public record VopCheck(
    UUID requestId,
    OffsetDateTime timestamp,
    Iban iban,
    Optional<String> name,
    Optional<PartyIdentifier> identifier,
    Bic responder,
    Bic requester,
    Optional<String> accountInformation) {

  /** Validates. */
  public VopCheck {
    if (requestId == null || timestamp == null || iban == null) {
      throw new IllegalArgumentException("requestId, timestamp and iban must not be null");
    }
    if (responder == null || requester == null) {
      throw new IllegalArgumentException("responder and requester must not be null");
    }
    name = name == null ? Optional.empty() : name;
    identifier = identifier == null ? Optional.empty() : identifier;
    accountInformation = accountInformation == null ? Optional.empty() : accountInformation;
    if (name.isPresent() == identifier.isPresent()) {
      throw new IllegalArgumentException("Exactly one of name and identifier must be given");
    }
    if (name.isPresent() && name.get().isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
  }

  /** A name check, timestamped now. */
  public static VopCheck ofName(Iban iban, String name, Bic responder, Bic requester) {
    return new VopCheck(
        UUID.randomUUID(),
        OffsetDateTime.now(ZoneOffset.UTC),
        iban,
        Optional.of(name),
        Optional.empty(),
        responder,
        requester,
        Optional.empty());
  }

  /** An identification-code check, timestamped now. */
  public static VopCheck ofIdentifier(
      Iban iban, PartyIdentifier identifier, Bic responder, Bic requester) {
    return new VopCheck(
        UUID.randomUUID(),
        OffsetDateTime.now(ZoneOffset.UTC),
        iban,
        Optional.empty(),
        Optional.of(identifier),
        responder,
        requester,
        Optional.empty());
  }

  /** Returns a copy with additional account information (AT-C007). */
  public VopCheck withAccountInformation(String value) {
    return new VopCheck(
        requestId,
        timestamp,
        iban,
        name,
        identifier,
        responder,
        requester,
        Optional.ofNullable(value));
  }

  @Override
  public String toString() {
    return "VopCheck[" + requestId + " " + iban + (name.isPresent() ? " name" : " id") + "]";
  }
}
