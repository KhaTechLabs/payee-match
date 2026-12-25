package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;

/**
 * Checks payee names with the institutions that hold the accounts.
 *
 * <p>A failure to reach the other institution is not an exception: the result's outcome is then
 * {@link com.khatechlabs.payeematch.protocol.CheckOutcome#NOT_POSSIBLE} and {@link
 * VerificationResult#failure()} says why. Exceptions are kept for mistakes in the call itself, such
 * as an account of the wrong scheme. Implementations are thread-safe.
 *
 * @author Navjyot Joshi
 */
public interface PayeeVerificationClient {

  /** Checks one name; blocks until there is a result. */
  VerificationResult verify(PayeeCheckRequest request);

  /** Checks one name without blocking the caller. */
  CompletableFuture<VerificationResult> verifyAsync(PayeeCheckRequest request);

  /**
   * Checks many names, at most {@code maxConcurrent} at a time, and returns the results in the
   * order of {@code requests}. Blocks until all are done.
   *
   * @throws java.util.concurrent.CompletionException if a check failed with an exception rather
   *     than a result
   */
  default List<VerificationResult> verifyBatch(
      List<PayeeCheckRequest> requests, int maxConcurrent) {
    if (requests == null) {
      throw new IllegalArgumentException("requests must not be null");
    }
    if (maxConcurrent < 1) {
      throw new IllegalArgumentException("maxConcurrent must be positive");
    }
    Semaphore permits = new Semaphore(maxConcurrent);
    List<CompletableFuture<VerificationResult>> futures = new ArrayList<>(requests.size());
    for (PayeeCheckRequest request : requests) {
      permits.acquireUninterruptibly();
      CompletableFuture<VerificationResult> f;
      try {
        f = verifyAsync(request);
      } catch (RuntimeException e) {
        // Report the failure through the future, as verifyAsync promises.
        f = CompletableFuture.failedFuture(e);
      }
      CompletableFuture<VerificationResult> unused = f.whenComplete((r, e) -> permits.release());
      futures.add(f);
    }
    List<VerificationResult> results = new ArrayList<>(futures.size());
    for (CompletableFuture<VerificationResult> f : futures) {
      results.add(f.join());
    }
    return results;
  }
}
