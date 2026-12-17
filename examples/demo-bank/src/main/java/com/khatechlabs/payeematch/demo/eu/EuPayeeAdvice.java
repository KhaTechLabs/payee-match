package com.khatechlabs.payeematch.demo.eu;

import com.khatechlabs.payeematch.demo.payments.PayeeAdvice.Action;
import com.khatechlabs.payeematch.demo.payments.PayeeCheckView;
import com.khatechlabs.payeematch.protocol.eu.VopMatchCode;
import com.khatechlabs.payeematch.requester.EuVerificationResult;

/**
 * Turns an EU verification result into what the payment screen shows before the customer pays.
 *
 * <p>The wording is only an example. The EPC rulebook and the Instant Payments Regulation set what
 * a payer must be told: that the name matches, the name held when it is close, a warning when it
 * does not match, and that the check could not be done when it could not. The payer may pay in
 * every case; the point to copy is one clear action per answer, with a check that could not be done
 * treated as a risk, not as a pass.
 *
 * @author Navjyot Joshi
 */
public final class EuPayeeAdvice {

  private EuPayeeAdvice() {}

  /** The view of {@code result} for the payment screen. */
  public static PayeeCheckView of(EuVerificationResult result, boolean nameCheck) {
    if (!result.answered()) {
      return view(
          result,
          Action.UNABLE,
          "We could not check the payee",
          "We could not check that the details match. The payee's bank did not answer in time."
              + " If you pay now, the money may go to an account that is not held by the person you"
              + " mean to pay. You can try again later.");
    }
    VopMatchCode code = result.code().orElseThrow();
    String what = nameCheck ? "name" : "identification code";
    return switch (code) {
      case MTCH ->
          view(
              result,
              Action.PROCEED,
              "The " + what + " matches",
              "The " + what + " matches the account. You can pay.");
      case CMTC ->
          view(
              result,
              Action.REVIEW,
              "The name is a close match",
              "The account holder's name is "
                  + result.matchedName().orElse("not given")
                  + ". If this is who you mean to pay, update the name and continue.");
      case NMTC ->
          view(
              result,
              Action.WARN,
              "The " + what + " does not match",
              "The "
                  + what
                  + " you entered does not match the account. If you pay anyway, the money may go to an"
                  + " account that is not held by the person you mean to pay, and you may not get it"
                  + " back.");
      case NOAP ->
          view(
              result,
              Action.UNABLE,
              "The payee could not be checked",
              "The payee's bank could not check this account. If you pay now, the money may go to an"
                  + " account that is not held by the person you mean to pay. Make sure you trust the"
                  + " details you have.");
    };
  }

  private static PayeeCheckView view(
      EuVerificationResult r, Action action, String headline, String message) {
    return new PayeeCheckView(
        action,
        headline,
        message,
        r.outcome().name(),
        r.code().map(Enum::name).orElse(null),
        r.matchedName().orElse(null),
        r.failure().map(Enum::name).orElse(null),
        r.requestId().toString());
  }
}
