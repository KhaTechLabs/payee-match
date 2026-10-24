package com.khalabs.payeematch.requester;

import java.util.concurrent.CompletableFuture;

/**
 * Checks payees with the EU PSPs that hold their accounts, under the EPC Verification Of Payee
 * scheme.
 *
 * <p>A failure to reach the payee's PSP is not an exception: the result's outcome is then {@link
 * com.khalabs.payeematch.protocol.CheckOutcome#NOT_POSSIBLE} and {@link
 * EuVerificationResult#failure()} says why. Implementations are thread-safe.
 *
 * @author Navjyot Joshi
 */
public interface EuPayeeVerificationClient {

  /** Checks one payee; blocks until there is a result. */
  EuVerificationResult verify(EuPayeeCheck check);

  /** Checks one payee without blocking the caller. */
  CompletableFuture<EuVerificationResult> verifyAsync(EuPayeeCheck check);
}
