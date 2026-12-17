package com.khatechlabs.payeematch.responder;

import java.util.Optional;

/**
 * Decides whether a request may proceed, for rate limiting per requester. Requests turned away are
 * answered with status 429. The default lets every request through.
 *
 * <p>Implementations must be thread-safe and must not block.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface RequestGate {

  /**
   * Whether the request may proceed.
   *
   * @param clientId the requester, when known: from the access token in {@code direct} mode, or
   *     from the header the gateway sets in {@code proxy} mode
   */
  boolean tryEnter(Optional<String> clientId);

  /** Lets every request through. */
  static RequestGate open() {
    return clientId -> true;
  }
}
