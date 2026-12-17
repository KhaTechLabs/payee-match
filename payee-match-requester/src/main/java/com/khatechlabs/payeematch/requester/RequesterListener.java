package com.khatechlabs.payeematch.requester;

/**
 * Told about every finished check, for metrics and audit. The result holds the registered name the
 * other institution returned, if any; do not log it. Its {@link VerificationResult#toString()}
 * leaves the name out.
 *
 * <p>Listeners run on the thread that finished the check, so they must be quick. An exception from
 * a listener is ignored.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface RequesterListener {

  /** Called once per check. */
  void onResult(VerificationResult result);
}
