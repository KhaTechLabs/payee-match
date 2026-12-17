package com.khatechlabs.payeematch.protocol.uk;

import com.khatechlabs.payeematch.protocol.RegisteredAccount;

/**
 * What the responding institution found when it looked up the account in a request.
 *
 * @author Navjyot Joshi
 */
public sealed interface AccountLookup
    permits AccountLookup.Found,
        AccountLookup.NotFound,
        AccountLookup.SecondaryReferenceNotFound,
        AccountLookup.SortCodeNotServed {

  /** The account exists. */
  record Found(RegisteredAccount account) implements AccountLookup {
    /** Validates. */
    public Found {
      if (account == null) {
        throw new IllegalArgumentException("account must not be null");
      }
    }
  }

  /** No account with this sort code and account number. */
  record NotFound() implements AccountLookup {}

  /** The account needs a secondary reference and none matched. */
  record SecondaryReferenceNotFound() implements AccountLookup {}

  /** This responder does not serve the sort code. */
  record SortCodeNotServed() implements AccountLookup {}

  /** The account exists. */
  static AccountLookup found(RegisteredAccount account) {
    return new Found(account);
  }

  /** No account with this sort code and account number. */
  static AccountLookup notFound() {
    return new NotFound();
  }

  /** The account needs a secondary reference and none matched. */
  static AccountLookup secondaryReferenceNotFound() {
    return new SecondaryReferenceNotFound();
  }

  /** This responder does not serve the sort code. */
  static AccountLookup sortCodeNotServed() {
    return new SortCodeNotServed();
  }
}
