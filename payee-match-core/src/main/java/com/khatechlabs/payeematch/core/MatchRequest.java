package com.khatechlabs.payeematch.core;

import java.util.List;

/**
 * One comparison: the name supplied by the payer against what the receiving bank holds.
 *
 * @param submittedName name typed by the payer
 * @param registeredName legal name on the account; may embed a trading name ("A t/a B")
 * @param accountType personal, business or unknown; null means {@link AccountType#UNKNOWN}
 * @param country ISO 3166 alpha-2 code selecting the rule pack, for example GB
 * @param tradingNames additional registered trading names
 * @param jointHolders additional holders of a joint account, when held separately
 *
 * @author Navjyot Joshi
 */
public record MatchRequest(
    String submittedName,
    String registeredName,
    AccountType accountType,
    String country,
    List<String> tradingNames,
    List<String> jointHolders) {

  /** Validates and defensively copies the request. */
  public MatchRequest {
    if (submittedName == null || submittedName.isBlank()) {
      throw new IllegalArgumentException("submittedName must not be blank");
    }
    if (registeredName == null || registeredName.isBlank()) {
      throw new IllegalArgumentException("registeredName must not be blank");
    }
    accountType = accountType == null ? AccountType.UNKNOWN : accountType;
    if (country == null || country.isBlank()) {
      throw new IllegalArgumentException("country must not be blank");
    }
    tradingNames = tradingNames == null ? List.of() : List.copyOf(tradingNames);
    jointHolders = jointHolders == null ? List.of() : List.copyOf(jointHolders);
  }

  /** Request of unknown account type, without separate trading names or joint holders. */
  public static MatchRequest of(String submittedName, String registeredName, String country) {
    return of(submittedName, registeredName, AccountType.UNKNOWN, country);
  }

  /** Request without separately held trading names or joint holders. */
  public static MatchRequest of(
      String submittedName, String registeredName, AccountType accountType, String country) {
    return new MatchRequest(
        submittedName, registeredName, accountType, country, List.of(), List.of());
  }

  /** Returns a copy with additional trading names. */
  public MatchRequest withTradingNames(List<String> names) {
    return new MatchRequest(
        submittedName, registeredName, accountType, country, names, jointHolders);
  }

  /** Returns a copy with additional joint holders. */
  public MatchRequest withJointHolders(List<String> holders) {
    return new MatchRequest(
        submittedName, registeredName, accountType, country, tradingNames, holders);
  }
}
