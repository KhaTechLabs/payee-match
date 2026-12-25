package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import java.util.Optional;

/**
 * A Verification Of Payee check to send: the payee's IBAN with the payee's name or, for a legal
 * person, an identification code.
 *
 * <pre>{@code
 * EuPayeeCheck.name(Iban.parse("DE89 3704 0044 0532 0130 00"), "Jürgen Müller")
 * EuPayeeCheck.identifier(iban, PartyIdentifier.lei("5299009N8OZ9BFHT6V31")).atBic(bic)
 * }</pre>
 *
 * @param iban the payee's account
 * @param name the payee's name as the payer gave it; present exactly when {@code identifier} is not
 * @param identifier the payee's identification code
 * @param payeeBic the BIC of the payee's PSP, when the payer gave it; otherwise the client's {@link
 *     IbanBicResolver} finds it
 * @param accountInformation additional information about the account, such as a sub-account
 *     (AT-C007)
 *
 * @author Navjyot Joshi
 */
public record EuPayeeCheck(
    Iban iban,
    Optional<String> name,
    Optional<PartyIdentifier> identifier,
    Optional<Bic> payeeBic,
    Optional<String> accountInformation) {

  /** Validates. */
  public EuPayeeCheck {
    if (iban == null) {
      throw new IllegalArgumentException("iban must not be null");
    }
    name = name == null ? Optional.empty() : name;
    identifier = identifier == null ? Optional.empty() : identifier;
    payeeBic = payeeBic == null ? Optional.empty() : payeeBic;
    accountInformation = accountInformation == null ? Optional.empty() : accountInformation;
    if (name.isPresent() == identifier.isPresent()) {
      throw new IllegalArgumentException("Exactly one of name and identifier must be given");
    }
    if (name.isPresent() && name.get().isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
  }

  /** A name check. */
  public static EuPayeeCheck name(Iban iban, String name) {
    return new EuPayeeCheck(
        iban, Optional.ofNullable(name), Optional.empty(), Optional.empty(), Optional.empty());
  }

  /** An identification-code check. */
  public static EuPayeeCheck identifier(Iban iban, PartyIdentifier identifier) {
    return new EuPayeeCheck(
        iban,
        Optional.empty(),
        Optional.ofNullable(identifier),
        Optional.empty(),
        Optional.empty());
  }

  /** Returns a copy sent to the PSP with this BIC. */
  public EuPayeeCheck atBic(Bic bic) {
    return new EuPayeeCheck(iban, name, identifier, Optional.ofNullable(bic), accountInformation);
  }

  /** Returns a copy with additional account information (AT-C007). */
  public EuPayeeCheck withAccountInformation(String value) {
    return new EuPayeeCheck(iban, name, identifier, payeeBic, Optional.ofNullable(value));
  }

  @Override
  public String toString() {
    return "EuPayeeCheck[" + iban + (name.isPresent() ? " name" : " id") + "]";
  }
}
