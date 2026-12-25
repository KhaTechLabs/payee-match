package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;

/**
 * An account held by the sandbox. All names are made up.
 *
 * @param account sort code, account number and, for building society accounts, the secondary
 *     reference a request must carry
 * @param holder what the sandbox holds for the account
 * @param note what the account is for, for example {@code opted out}; may be empty
 *
 * @author Navjyot Joshi
 */
public record SandboxAccount(UkAccount account, RegisteredAccount holder, String note) {

  /** Validates. */
  public SandboxAccount {
    if (account == null || holder == null) {
      throw new IllegalArgumentException("account and holder are required");
    }
    note = note == null ? "" : note.strip();
  }
}
