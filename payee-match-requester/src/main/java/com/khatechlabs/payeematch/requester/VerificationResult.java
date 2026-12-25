package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import java.time.Duration;
import java.util.Optional;

/**
 * The result of a payee check sent to another institution.
 *
 * <p>When the other institution answered, {@link #failure()} is empty and the outcome, reason code
 * and account name are its answer. Otherwise the outcome is {@link CheckOutcome#NOT_POSSIBLE} and
 * {@link #failure()} says why. {@link #toString()} leaves out the account name.
 *
 * @param outcome the result
 * @param reasonCode the scheme's reason code, if the answer had one
 * @param accountName registered name to show the payer, if the answer had one
 * @param failure why no answer was obtained; empty if the institution answered
 * @param problem the error the institution returned, if any (type, title and status only)
 * @param participantId the institution the check was sent to, if one was found
 * @param interactionId identifier sent with every attempt of this check, for tracing
 * @param attempts HTTP requests sent; 0 if none was sent
 * @param elapsed time the check took
 * @param fromCache whether the result came from the verified-pair cache
 *
 * @author Navjyot Joshi
 */
public record VerificationResult(
    CheckOutcome outcome,
    Optional<String> reasonCode,
    Optional<String> accountName,
    Optional<VerificationFailure> failure,
    Optional<Problem> problem,
    Optional<String> participantId,
    String interactionId,
    int attempts,
    Duration elapsed,
    boolean fromCache) {

  /** Validates. */
  public VerificationResult {
    if (outcome == null || interactionId == null || elapsed == null) {
      throw new IllegalArgumentException("outcome, interactionId and elapsed are required");
    }
    reasonCode = reasonCode == null ? Optional.empty() : reasonCode;
    accountName = accountName == null ? Optional.empty() : accountName;
    failure = failure == null ? Optional.empty() : failure;
    problem = problem == null ? Optional.empty() : problem;
    participantId = participantId == null ? Optional.empty() : participantId;
    if (failure.isPresent() && outcome != CheckOutcome.NOT_POSSIBLE) {
      throw new IllegalArgumentException("a failed check must have outcome NOT_POSSIBLE");
    }
    if (attempts < 0) {
      throw new IllegalArgumentException("attempts must not be negative");
    }
  }

  /** A result from the institution's answer. */
  public static VerificationResult answered(
      PayeeCheckResponse response,
      String participantId,
      String interactionId,
      int attempts,
      Duration elapsed) {
    return new VerificationResult(
        response.outcome(),
        response.reasonCode(),
        response.accountName(),
        Optional.empty(),
        Optional.empty(),
        Optional.ofNullable(participantId),
        interactionId,
        attempts,
        elapsed,
        false);
  }

  /** A "not possible" result. */
  public static VerificationResult failed(
      VerificationFailure failure,
      Optional<Problem> problem,
      Optional<String> participantId,
      String interactionId,
      int attempts,
      Duration elapsed) {
    if (failure == null) {
      throw new IllegalArgumentException("failure must not be null");
    }
    return new VerificationResult(
        CheckOutcome.NOT_POSSIBLE,
        Optional.empty(),
        Optional.empty(),
        Optional.of(failure),
        problem,
        participantId,
        interactionId,
        attempts,
        elapsed,
        false);
  }

  /** Whether the other institution answered. */
  public boolean answered() {
    return failure.isEmpty();
  }

  /** The answer as a scheme-independent response. */
  public PayeeCheckResponse response() {
    return new PayeeCheckResponse(outcome, reasonCode, accountName);
  }

  /** This result as served from the verified-pair cache. */
  VerificationResult fromCache(String newInteractionId, Duration newElapsed) {
    return new VerificationResult(
        outcome,
        reasonCode,
        accountName,
        failure,
        problem,
        participantId,
        newInteractionId,
        0,
        newElapsed,
        true);
  }

  @Override
  public String toString() {
    return "VerificationResult[outcome="
        + outcome
        + ", reasonCode="
        + reasonCode.orElse("-")
        + ", accountName="
        + (accountName.isPresent() ? "(present)" : "-")
        + ", failure="
        + failure.map(Enum::name).orElse("-")
        + ", problemStatus="
        + problem.map(p -> String.valueOf(p.status())).orElse("-")
        + ", participant="
        + participantId.orElse("-")
        + ", interactionId="
        + interactionId
        + ", attempts="
        + attempts
        + ", elapsedMs="
        + elapsed.toMillis()
        + ", fromCache="
        + fromCache
        + "]";
  }
}
