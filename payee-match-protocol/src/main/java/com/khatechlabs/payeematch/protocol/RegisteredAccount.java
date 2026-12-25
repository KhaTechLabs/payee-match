package com.khatechlabs.payeematch.protocol;

import com.khatechlabs.payeematch.core.AccountType;
import java.util.List;

/**
 * What the responding institution holds for an account: the data a name is checked against.
 *
 * @param name legal name of the holder; may embed a trading name ("A t/a B")
 * @param type personal or business; {@link AccountType#UNKNOWN} if the institution does not record
 *     it
 * @param status whether the name may be checked
 * @param tradingNames additional trading names
 * @param jointHolders additional holders of a joint account, when held separately
 *
 * @author Navjyot Joshi
 */
public record RegisteredAccount(
    String name,
    AccountType type,
    AccountStatus status,
    List<String> tradingNames,
    List<String> jointHolders) {

  /** Validates and copies. */
  public RegisteredAccount {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    type = type == null ? AccountType.UNKNOWN : type;
    status = status == null ? AccountStatus.ACTIVE : status;
    tradingNames = tradingNames == null ? List.of() : List.copyOf(tradingNames);
    jointHolders = jointHolders == null ? List.of() : List.copyOf(jointHolders);
  }

  /** An active account without separate trading names or joint holders. */
  public static RegisteredAccount of(String name, AccountType type) {
    return new RegisteredAccount(name, type, AccountStatus.ACTIVE, List.of(), List.of());
  }

  /** Returns a copy with a different status. */
  public RegisteredAccount withStatus(AccountStatus value) {
    return new RegisteredAccount(name, type, value, tradingNames, jointHolders);
  }
}
