package com.khatechlabs.payeematch.demo.payments;

import com.khatechlabs.payeematch.requester.VerificationResult;

/**
 * Turns a check result into what the payment screen shows the customer before they pay.
 *
 * <p>The wording is Demo Bank's own and only an example. Pay.UK publishes guidance on what payers
 * should be told for each outcome; a participant follows that guidance and its own conduct rules.
 * The point to copy is the structure: one clear action per outcome, the returned name shown only
 * when the responder sent it, and a check that could not be done treated as a risk, not as a pass.
 *
 * @author Navjyot Joshi
 */
public final class PayeeAdvice {

  /** What the payment screen should do. */
  public enum Action {
    /** The name matches: continue as normal. */
    PROCEED,
    /** Close to the account holder's name, or the wrong account type: confirm before paying. */
    REVIEW,
    /** The name does not match: warn clearly before letting the customer go on. */
    WARN,
    /** The name could not be checked: tell the customer, who decides at their own risk. */
    UNABLE
  }

  private PayeeAdvice() {}

  /** The view of {@code result} for the payment screen. */
  public static PayeeCheckView of(VerificationResult result) {
    String code = result.reasonCode().orElse("");
    String name = result.accountName().orElse(null);
    return switch (result.outcome()) {
      case MATCH ->
          view(
              result, Action.PROCEED, "Name matches", "The name matches the account. You can pay.");
      case CLOSE_MATCH -> closeMatch(result, code, name);
      case NO_MATCH -> noMatch(result, code);
      case NOT_POSSIBLE ->
          view(
              result,
              Action.UNABLE,
              "We could not check the name",
              "The name could not be checked just now. You can try again later. If you pay now,"
                  + " make sure you trust the details you have.");
    };
  }

  private static PayeeCheckView closeMatch(VerificationResult r, String code, String name) {
    return switch (code) {
      case "BANM" ->
          view(
              r,
              Action.REVIEW,
              "This is a business account",
              "The name matches, but the account is a business account, not a personal one. Check"
                  + " you are paying the right person or business.");
      case "PANM" ->
          view(
              r,
              Action.REVIEW,
              "This is a personal account",
              "The name matches, but the account is a personal account, not a business one. Check"
                  + " you are paying the right person or business.");
      default ->
          view(
              r,
              Action.REVIEW,
              "The name is a close match",
              name == null
                  ? "The name is close to the account holder's name, but not exact. Check the"
                      + " details with who you are paying before you go on."
                  : "The account holder's name is "
                      + name
                      + ". If this is who you mean to pay, update the name and continue.");
    };
  }

  private static PayeeCheckView noMatch(VerificationResult r, String code) {
    return switch (code) {
      case "ANNM", "IVCR" ->
          view(
              r,
              Action.WARN,
              "The name does not match",
              "The name you entered does not match the account. Check the details with who you"
                  + " are paying. If you pay anyway and the money goes to the wrong account, you"
                  + " may not get it back.");
      case "AC01" ->
          view(
              r,
              Action.WARN,
              "Account not found",
              "There is no open account with this sort code and account number. Check the"
                  + " details with who you are paying.");
      case "OPTO" ->
          view(
              r,
              Action.UNABLE,
              "The name could not be checked",
              "The account holder has chosen not to take part in name checks. Make sure you"
                  + " trust the details you have before paying.");
      case "CASS" ->
          view(
              r,
              Action.UNABLE,
              "This account has moved",
              "The account has moved to another bank, so the name could not be checked. Ask who"
                  + " you are paying for their new details.");
      default ->
          view(
              r,
              Action.UNABLE,
              "The name could not be checked",
              "The payee's bank could not check this name. Make sure you trust the details you"
                  + " have before paying.");
    };
  }

  private static PayeeCheckView view(
      VerificationResult r, Action action, String headline, String message) {
    return new PayeeCheckView(
        action,
        headline,
        message,
        r.outcome().name(),
        r.reasonCode().orElse(null),
        r.accountName().orElse(null),
        r.failure().map(Enum::name).orElse(null),
        r.interactionId());
  }
}
