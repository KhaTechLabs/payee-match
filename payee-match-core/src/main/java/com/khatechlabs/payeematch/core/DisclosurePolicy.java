package com.khatechlabs.payeematch.core;

/**
 * Controls whether the registered account name may be returned to the payer on a close match.
 * Disclosure is a data-protection decision owned by the adopting institution.
 *
 * @param personalCloseMatch disclose the registered name on a close match for personal accounts
 * @param businessCloseMatch disclose the registered name on a close match for business accounts
 *
 * @author Navjyot Joshi
 */
public record DisclosurePolicy(boolean personalCloseMatch, boolean businessCloseMatch) {

  /** Discloses on close matches for both account types. */
  public static DisclosurePolicy defaults() {
    return new DisclosurePolicy(true, true);
  }

  /** Never discloses the registered name. */
  public static DisclosurePolicy never() {
    return new DisclosurePolicy(false, false);
  }

  boolean allows(MatchOutcome outcome, AccountType type) {
    if (outcome != MatchOutcome.CLOSE_MATCH) {
      return false;
    }
    return type == AccountType.PERSONAL ? personalCloseMatch : businessCloseMatch;
  }
}
