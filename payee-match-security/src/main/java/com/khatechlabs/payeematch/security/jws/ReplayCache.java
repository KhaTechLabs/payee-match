package com.khatechlabs.payeematch.security.jws;

import java.time.Instant;

/**
 * Remembers signatures already accepted, so a captured message cannot be replayed. Use a shared
 * implementation (for example backed by Redis) when several instances serve the same endpoint.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface ReplayCache {

  /**
   * Records {@code id} until {@code expiresAt}.
   *
   * @return true if the id was not seen before; false if it is a replay
   */
  boolean firstSeen(String id, Instant expiresAt);
}
