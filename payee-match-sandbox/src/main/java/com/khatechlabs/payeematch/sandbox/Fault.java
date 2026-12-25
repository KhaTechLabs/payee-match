package com.khatechlabs.payeematch.sandbox;

import java.time.Duration;
import java.util.Optional;

/**
 * Something the sandbox does instead of, or before, answering normally, to test how a requester
 * copes.
 *
 * @param kind what happens
 * @param delay how long to wait first; zero unless {@link Kind#DELAY}
 * @param status the HTTP status to answer with; 0 unless {@link Kind#STATUS}
 * @param retryAfter the {@code Retry-After} to send with the status, if any
 *
 * @author Navjyot Joshi
 */
public record Fault(Kind kind, Duration delay, int status, Optional<Duration> retryAfter) {

  /** What a fault does. */
  public enum Kind {
    /** Waits, then answers normally. */
    DELAY,
    /** Answers with an HTTP error status and a problem body. */
    STATUS,
    /** Answers 200 with a signed body that is not valid JSON. */
    MALFORMED_BODY,
    /** Answers normally, but signs a different body. */
    BAD_SIGNATURE,
    /** Closes the connection without answering. */
    CLOSE_CONNECTION
  }

  /** Validates. */
  public Fault {
    if (kind == null) {
      throw new IllegalArgumentException("kind must not be null");
    }
    delay = delay == null ? Duration.ZERO : delay;
    retryAfter = retryAfter == null ? Optional.empty() : retryAfter;
    if (delay.isNegative()) {
      throw new IllegalArgumentException("delay must not be negative");
    }
    if (kind == Kind.STATUS && (status < 400 || status > 599)) {
      throw new IllegalArgumentException("status must be 4xx or 5xx");
    }
  }

  /** Waits {@code delay}, then answers normally. */
  public static Fault delay(Duration delay) {
    return new Fault(Kind.DELAY, delay, 0, Optional.empty());
  }

  /** Answers with {@code status}. */
  public static Fault status(int status) {
    return new Fault(Kind.STATUS, Duration.ZERO, status, Optional.empty());
  }

  /** Answers with {@code status} and a {@code Retry-After} header. */
  public static Fault status(int status, Duration retryAfter) {
    return new Fault(Kind.STATUS, Duration.ZERO, status, Optional.of(retryAfter));
  }

  /** Answers 200 with a signed body that is not valid JSON. */
  public static Fault malformedBody() {
    return new Fault(Kind.MALFORMED_BODY, Duration.ZERO, 0, Optional.empty());
  }

  /** Answers normally with a signature over a different body. */
  public static Fault badSignature() {
    return new Fault(Kind.BAD_SIGNATURE, Duration.ZERO, 0, Optional.empty());
  }

  /** Closes the connection without answering. */
  public static Fault closeConnection() {
    return new Fault(Kind.CLOSE_CONNECTION, Duration.ZERO, 0, Optional.empty());
  }
}
