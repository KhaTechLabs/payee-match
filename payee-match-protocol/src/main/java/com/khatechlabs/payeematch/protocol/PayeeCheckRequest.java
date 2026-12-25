package com.khatechlabs.payeematch.protocol;

import com.khatechlabs.payeematch.core.AccountType;

/**
 * A scheme-independent payee name check: the account the payer wants to pay and the name and
 * account type the payer gave.
 *
 * @param account the payee's account
 * @param name name typed by the payer
 * @param accountType account type the payer chose; {@link AccountType#UNKNOWN} if not given
 *
 * @author Navjyot Joshi
 */
public record PayeeCheckRequest(AccountIdentifier account, String name, AccountType accountType) {

  /** Validates. */
  public PayeeCheckRequest {
    if (account == null) {
      throw new IllegalArgumentException("account must not be null");
    }
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    accountType = accountType == null ? AccountType.UNKNOWN : accountType;
  }
}
