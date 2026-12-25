package com.khatechlabs.payeematch.demo.payments;

/**
 * The answer the payment screen gets.
 *
 * @param action what the screen should do
 * @param headline short text for the customer
 * @param message longer text for the customer
 * @param outcome MATCH, CLOSE_MATCH, NO_MATCH or NOT_POSSIBLE
 * @param reasonCode the UK reason code, or the EU result code (MTCH, CMTC, NMTC, NOAP), if any
 * @param accountName the holder's name, only when the payee's institution returned it
 * @param failure why no answer came, if none did; for support staff, not for the customer
 * @param checkId id of the check, sent to the payee's institution; quote it in support cases
 *
 * @author Navjyot Joshi
 */
public record PayeeCheckView(
    PayeeAdvice.Action action,
    String headline,
    String message,
    String outcome,
    String reasonCode,
    String accountName,
    String failure,
    String checkId) {

  /** Shows whether a name is there, not the name, so a debug log of the answer holds no payee. */
  @Override
  public String toString() {
    return "PayeeCheckView[action="
        + action
        + ", outcome="
        + outcome
        + ", reasonCode="
        + reasonCode
        + ", accountName="
        + (accountName == null ? "none" : "(present)")
        + ", failure="
        + failure
        + ", checkId="
        + checkId
        + "]";
  }
}
