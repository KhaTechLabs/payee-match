package com.khatechlabs.payeematch.protocol.eu;

import com.khatechlabs.payeematch.protocol.CheckOutcome;

/**
 * Result codes of a VOP response, for a name ({@code partyNameMatch}) or an identification code
 * ({@code partyIdMatch}).
 *
 * @author Navjyot Joshi
 */
public enum VopMatchCode {
  /** Match. */
  MTCH(CheckOutcome.MATCH),
  /** Close match: the name closely resembles the account holder's name, which is returned. */
  CMTC(CheckOutcome.CLOSE_MATCH),
  /** No match. */
  NMTC(CheckOutcome.NO_MATCH),
  /**
   * Verification not possible for any reason, or for an identification code, a code type the
   * responding PSP supports but does not hold for this payee.
   */
  NOAP(CheckOutcome.NOT_POSSIBLE);

  private final CheckOutcome outcome;

  VopMatchCode(CheckOutcome outcome) {
    this.outcome = outcome;
  }

  /** The scheme-independent outcome. */
  public CheckOutcome outcome() {
    return outcome;
  }
}
