package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import java.util.List;

/**
 * An EU account held by the sandbox. All names are made up.
 *
 * @param iban the account
 * @param holder what the sandbox holds for the account
 * @param identifiers identification codes held for the payee, checked when a request sends a code
 *     instead of a name
 * @param note what the account is for, for example {@code closed}; may be empty
 *
 * @author Navjyot Joshi
 */
public record SandboxEuAccount(
    Iban iban, RegisteredAccount holder, List<PartyIdentifier> identifiers, String note) {

  /** Validates and copies. */
  public SandboxEuAccount {
    if (iban == null || holder == null) {
      throw new IllegalArgumentException("iban and holder are required");
    }
    identifiers = identifiers == null ? List.of() : List.copyOf(identifiers);
    note = note == null ? "" : note.strip();
  }
}
