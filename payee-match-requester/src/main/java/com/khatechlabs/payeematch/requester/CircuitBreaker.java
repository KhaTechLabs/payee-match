package com.khatechlabs.payeematch.requester;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Stops calling a participant after several failures in a row, then lets one trial call through
 * after a pause. A success closes it again; a failed trial opens it for another pause.
 *
 * @author Navjyot Joshi
 */
final class CircuitBreaker {

  private final int threshold;
  private final Duration openFor;
  private final Clock clock;

  private int consecutiveFailures;
  private Instant openUntil;
  private boolean trialInFlight;

  CircuitBreaker(int threshold, Duration openFor, Clock clock) {
    this.threshold = threshold;
    this.openFor = openFor;
    this.clock = clock;
  }

  /** Whether a call may be made now. */
  synchronized boolean tryAcquire() {
    if (openUntil == null) {
      return true;
    }
    if (clock.instant().isBefore(openUntil) || trialInFlight) {
      return false;
    }
    trialInFlight = true;
    return true;
  }

  /** The call reached the participant and it worked. */
  synchronized void onSuccess() {
    consecutiveFailures = 0;
    openUntil = null;
    trialInFlight = false;
  }

  /** The call failed in a way that suggests the participant is down. */
  synchronized void onFailure() {
    consecutiveFailures++;
    if (trialInFlight || consecutiveFailures >= threshold) {
      openUntil = clock.instant().plus(openFor);
    }
    trialInFlight = false;
  }

  /** The call ended without telling anything about the participant's health. */
  synchronized void onNeutral() {
    trialInFlight = false;
  }

  synchronized boolean isOpen() {
    return openUntil != null;
  }
}
