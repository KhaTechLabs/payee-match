package com.khatechlabs.payeematch.protocol.uk;

import com.khatechlabs.payeematch.protocol.CheckOutcome;

/**
 * UK Confirmation of Payee reason codes, with the outcome each goes with and whether the registered
 * name is returned.
 *
 * <p>The codes are those used across the UK scheme as documented publicly by participants; the
 * descriptions are this project's own. Pay.UK's scheme rules are authoritative; check them against
 * the specification you receive as a participant.
 *
 * @author Navjyot Joshi
 */
public enum UkCopReasonCode {
  /** The name does not match. */
  ANNM(CheckOutcome.NO_MATCH, false),
  /** The name is a close match; the registered name is returned. */
  MBAM(CheckOutcome.CLOSE_MATCH, true),
  /** The name matches, but the account is a business account and the payer said personal. */
  BANM(CheckOutcome.CLOSE_MATCH, false),
  /** The name matches, but the account is a personal account and the payer said business. */
  PANM(CheckOutcome.CLOSE_MATCH, false),
  /**
   * The name is a close match and the account is a business account although the payer said
   * personal; the registered name is returned.
   */
  BAMM(CheckOutcome.CLOSE_MATCH, true),
  /**
   * The name is a close match and the account is a personal account although the payer said
   * business; the registered name is returned.
   */
  PAMM(CheckOutcome.CLOSE_MATCH, true),
  /** The account does not exist; the account number is probably wrong. */
  AC01(CheckOutcome.NO_MATCH, false),
  /** No account could be found from the secondary reference. */
  IVCR(CheckOutcome.NO_MATCH, false),
  /** The responder does not support name checks for this kind of account. */
  ACNS(CheckOutcome.NO_MATCH, false),
  /** The account holder has opted out of name checks. */
  OPTO(CheckOutcome.NO_MATCH, false),
  /** The account has been switched to another provider. */
  CASS(CheckOutcome.NO_MATCH, false),
  /** The sort code is not served by this responder. */
  SCNS(CheckOutcome.NO_MATCH, false);

  private final CheckOutcome outcome;
  private final boolean returnsName;

  UkCopReasonCode(CheckOutcome outcome, boolean returnsName) {
    this.outcome = outcome;
    this.returnsName = returnsName;
  }

  /** The outcome this code accompanies. */
  public CheckOutcome outcome() {
    return outcome;
  }

  /** Whether the registered name is returned with this code. */
  public boolean returnsName() {
    return returnsName;
  }
}
