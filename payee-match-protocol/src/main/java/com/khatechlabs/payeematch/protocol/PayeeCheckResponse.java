package com.khatechlabs.payeematch.protocol;

import java.util.Optional;

/**
 * A scheme-independent answer to a {@link PayeeCheckRequest}.
 *
 * @param outcome the result
 * @param reasonCode the scheme's reason code (for example {@code MBAM} in UK Confirmation of
 *     Payee), or empty when the scheme sends none
 * @param accountName registered name to show the payer, present only when the scheme and the
 *     responder's disclosure policy allow it
 *
 * @author Navjyot Joshi
 */
public record PayeeCheckResponse(
    CheckOutcome outcome, Optional<String> reasonCode, Optional<String> accountName) {

  /** Validates. */
  public PayeeCheckResponse {
    if (outcome == null) {
      throw new IllegalArgumentException("outcome must not be null");
    }
    reasonCode = reasonCode == null ? Optional.empty() : reasonCode;
    accountName = accountName == null ? Optional.empty() : accountName;
  }
}
