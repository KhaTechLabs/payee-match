package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * What happened to one request, for audit logs and metrics. It never contains a name: the account
 * appears only as a keyed hash, and only when a key is configured.
 *
 * @param receivedAt when the request arrived
 * @param clientId the requester, when known
 * @param status HTTP status of the answer
 * @param outcome the check's outcome; empty when the request failed before a check was made
 * @param reasonCode the scheme reason code sent, if any
 * @param accountReference keyed hash of sort code and account number, if enabled
 * @param problem title of the problem sent, for failed requests
 * @param elapsed time spent answering
 *
 * @author Navjyot Joshi
 */
public record CheckRecord(
    Instant receivedAt,
    Optional<String> clientId,
    int status,
    Optional<CheckOutcome> outcome,
    Optional<String> reasonCode,
    Optional<String> accountReference,
    Optional<String> problem,
    Duration elapsed) {

  /** Validates. */
  public CheckRecord {
    if (receivedAt == null || elapsed == null) {
      throw new IllegalArgumentException("receivedAt and elapsed are required");
    }
    clientId = clientId == null ? Optional.empty() : clientId;
    outcome = outcome == null ? Optional.empty() : outcome;
    reasonCode = reasonCode == null ? Optional.empty() : reasonCode;
    accountReference = accountReference == null ? Optional.empty() : accountReference;
    problem = problem == null ? Optional.empty() : problem;
  }
}
