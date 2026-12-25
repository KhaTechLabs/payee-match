package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.VopAnswer;
import com.khatechlabs.payeematch.protocol.eu.VopErrorCode;
import com.khatechlabs.payeematch.protocol.eu.VopMatchCode;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * The result of a Verification Of Payee check sent to another PSP.
 *
 * <p>When the payee's PSP answered, {@link #answer()} holds its answer and {@link #failure()} is
 * empty. Otherwise the outcome is {@link CheckOutcome#NOT_POSSIBLE} and {@link #failure()} says
 * why; the payer should be told the name could not be checked, and may still choose to pay. {@link
 * #toString()} leaves out the matched name.
 *
 * @param answer the payee's PSP's answer
 * @param failure why no answer was obtained
 * @param errorCode the EPC error code the payee's PSP returned, if any
 * @param payeeBic the BIC of the PSP the check was for, if one was found
 * @param requestId the {@code X-Request-ID} sent with every attempt of this check
 * @param attempts HTTP requests sent; 0 if none was sent
 * @param elapsed time the check took
 *
 * @author Navjyot Joshi
 */
public record EuVerificationResult(
    Optional<VopAnswer> answer,
    Optional<VerificationFailure> failure,
    Optional<VopErrorCode> errorCode,
    Optional<Bic> payeeBic,
    UUID requestId,
    int attempts,
    Duration elapsed) {

  /** Validates. */
  public EuVerificationResult {
    answer = answer == null ? Optional.empty() : answer;
    failure = failure == null ? Optional.empty() : failure;
    errorCode = errorCode == null ? Optional.empty() : errorCode;
    payeeBic = payeeBic == null ? Optional.empty() : payeeBic;
    if (answer.isPresent() == failure.isPresent()) {
      throw new IllegalArgumentException("Exactly one of answer and failure must be given");
    }
    if (requestId == null || elapsed == null) {
      throw new IllegalArgumentException("requestId and elapsed are required");
    }
    if (attempts < 0) {
      throw new IllegalArgumentException("attempts must not be negative");
    }
  }

  static EuVerificationResult answered(
      VopAnswer answer, Bic bic, UUID requestId, int attempts, Duration elapsed) {
    return new EuVerificationResult(
        Optional.of(answer),
        Optional.empty(),
        Optional.empty(),
        Optional.of(bic),
        requestId,
        attempts,
        elapsed);
  }

  static EuVerificationResult failed(
      VerificationFailure failure,
      Optional<VopErrorCode> errorCode,
      Optional<Bic> bic,
      UUID requestId,
      int attempts,
      Duration elapsed) {
    return new EuVerificationResult(
        Optional.empty(), Optional.of(failure), errorCode, bic, requestId, attempts, elapsed);
  }

  /** Whether the payee's PSP answered. */
  public boolean answered() {
    return answer.isPresent();
  }

  /** The scheme-independent outcome; {@link CheckOutcome#NOT_POSSIBLE} without an answer. */
  public CheckOutcome outcome() {
    return answer.map(VopAnswer::outcome).orElse(CheckOutcome.NOT_POSSIBLE);
  }

  /**
   * The EPC result code ({@code MTCH}, {@code CMTC}, {@code NMTC} or {@code NOAP}), if answered.
   */
  public Optional<VopMatchCode> code() {
    return answer.map(VopAnswer::code);
  }

  /** The name the payee's PSP holds, given on a close match only. */
  public Optional<String> matchedName() {
    return answer.flatMap(VopAnswer::matchedName);
  }

  @Override
  public String toString() {
    return "EuVerificationResult[outcome="
        + outcome()
        + ", code="
        + code().map(Enum::name).orElse("-")
        + ", matchedName="
        + (matchedName().isPresent() ? "(present)" : "-")
        + ", failure="
        + failure.map(Enum::name).orElse("-")
        + ", errorCode="
        + errorCode.map(Enum::name).orElse("-")
        + ", payeeBic="
        + payeeBic.map(Bic::value).orElse("-")
        + ", requestId="
        + requestId
        + ", attempts="
        + attempts
        + ", elapsedMs="
        + elapsed.toMillis()
        + "]";
  }
}
