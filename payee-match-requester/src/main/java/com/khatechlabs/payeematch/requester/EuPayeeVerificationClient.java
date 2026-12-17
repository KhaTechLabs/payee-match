package com.khatechlabs.payeematch.requester;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Checks payees with the EU PSPs that hold their accounts, under the EPC Verification Of Payee
 * scheme.
 *
 * <p>A failure to reach the payee's PSP is not an exception: the result's outcome is then {@link
 * com.khatechlabs.payeematch.protocol.CheckOutcome#NOT_POSSIBLE} and {@link
 * EuVerificationResult#failure()} says why. Implementations are thread-safe.
 *
 * @author Navjyot Joshi
 */
public interface EuPayeeVerificationClient {

  /** The most checks {@link #verifyAll} takes in one call. */
  int MAX_BULK = 1_000;

  /** Checks one payee; blocks until there is a result. */
  EuVerificationResult verify(EuPayeeCheck check);

  /** Checks one payee without blocking the caller. */
  CompletableFuture<EuVerificationResult> verifyAsync(EuPayeeCheck check);

  /**
   * Checks several payees for one payer's bulk request. The scheme has no bulk message between PSPs
   * (rulebook 3.2): every IBAN is a request of its own, with its own request id, sent to the PSP
   * that holds the account. This sends them side by side and waits for all.
   *
   * <p>The results are in the order of {@code checks}. A payee that could not be checked gives a
   * result with its failure, as {@link #verify} does, and does not stop the others.
   *
   * @throws IllegalArgumentException if {@code checks} is null, holds a null, or is longer than
   *     {@link #MAX_BULK}
   */
  default List<EuVerificationResult> verifyAll(List<EuPayeeCheck> checks) {
    if (checks == null) {
      throw new IllegalArgumentException("checks must not be null");
    }
    if (checks.size() > MAX_BULK) {
      throw new IllegalArgumentException("A bulk request holds at most " + MAX_BULK + " checks");
    }
    for (EuPayeeCheck c : checks) {
      if (c == null) {
        throw new IllegalArgumentException("checks must not hold a null");
      }
    }
    List<CompletableFuture<EuVerificationResult>> pending = new ArrayList<>(checks.size());
    for (EuPayeeCheck c : checks) {
      pending.add(verifyAsync(c));
    }
    List<EuVerificationResult> results = new ArrayList<>(checks.size());
    for (CompletableFuture<EuVerificationResult> f : pending) {
      results.add(f.join());
    }
    return List.copyOf(results);
  }
}
