package com.khalabs.payeematch.security.jws;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A {@link ReplayCache} for a single instance. Entries are dropped once they expire. When the cache
 * is full of unexpired entries it refuses new ones (returns false), so it fails closed rather than
 * forgetting signatures that could still be replayed.
 *
 * @author Navjyot Joshi
 */
public final class InMemoryReplayCache implements ReplayCache {

  private final ConcurrentHashMap<String, Instant> seen = new ConcurrentHashMap<>();
  private final int maxEntries;
  private final Clock clock;

  /** A cache holding at most {@code maxEntries} unexpired signatures. */
  public InMemoryReplayCache(int maxEntries, Clock clock) {
    if (maxEntries < 1) {
      throw new IllegalArgumentException("maxEntries must be positive");
    }
    this.maxEntries = maxEntries;
    this.clock = clock;
  }

  @Override
  public boolean firstSeen(String id, Instant expiresAt) {
    if (seen.size() >= maxEntries) {
      Instant now = clock.instant();
      seen.values().removeIf(expiry -> !expiry.isAfter(now));
      if (seen.size() >= maxEntries) {
        return false;
      }
    }
    return seen.putIfAbsent(id, expiresAt) == null;
  }
}
