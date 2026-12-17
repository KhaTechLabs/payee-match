package com.khatechlabs.payeematch.protocol.eu;

import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import java.util.List;

/**
 * What the responding PSP found when it looked up the IBAN of a VOP request.
 *
 * @author Navjyot Joshi
 */
public sealed interface VopAccountLookup permits VopAccountLookup.Found, VopAccountLookup.NotFound {

  /**
   * The account exists.
   *
   * @param account the names held for the account and its status
   * @param identifiers the identification codes held for the payee (LEI, VAT number...), checked
   *     when a request sends a code instead of a name
   */
  record Found(RegisteredAccount account, List<PartyIdentifier> identifiers)
      implements VopAccountLookup {
    /** Validates and copies. */
    public Found {
      if (account == null) {
        throw new IllegalArgumentException("account must not be null");
      }
      identifiers = identifiers == null ? List.of() : List.copyOf(identifiers);
    }
  }

  /** The IBAN is not an account held by this PSP. */
  record NotFound() implements VopAccountLookup {}

  /** The account exists; no identification codes are held. */
  static VopAccountLookup found(RegisteredAccount account) {
    return new Found(account, List.of());
  }

  /** The account exists, with the identification codes held for the payee. */
  static VopAccountLookup found(RegisteredAccount account, List<PartyIdentifier> identifiers) {
    return new Found(account, identifiers);
  }

  /** The IBAN is not an account held by this PSP. */
  static VopAccountLookup notFound() {
    return new NotFound();
  }
}
