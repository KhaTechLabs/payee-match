package com.khatechlabs.payeematch.security.jws;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A {@link ReplayCache} for a single instance. Entries are dropped once they expire. When the cache
 * is full of unexpired entries it refuses new ones (returns false), so it fails closed rather than
 * forgetting signatures that could still be replayed.
 *
 * <p>Size it for the peak request rate times how long a signature stays valid: at least {@code
 * requests per second × (maxAge + clockSkew)} in seconds. For example 500 requests a second with
 * the default 5 minutes and 30 seconds needs 165,000 entries. Each entry takes roughly 200 bytes.
 *
 * <p>Expired entries are removed a few at a time on each call, oldest first, so a full cache does
 * not cost a scan of every entry. Thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class InMemoryReplayCache implements ReplayCache {

  /** Expired entries removed per call at most, so one caller never pays for a long backlog. */
  private static final int EVICTIONS_PER_CALL = 64;

  private record Entry(String id, Instant expiresAt) {
  }

  private final Map<String, Instant> seen = new HashMap<>();
  private final ArrayDeque<Entry> order = new ArrayDeque<>();
  private final int maxEntries;
  private final Clock clock;

  /** A cache holding at most {@code maxEntries} unexpired signatures. */
  public InMemoryReplayCache(int maxEntries, Clock clock) {
    if (maxEntries < 1) {
      throw new IllegalArgumentException("maxEntries must be positive");
    }
    this.maxEntries = maxEntries;
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public synchronized boolean firstSeen(String id, Instant expiresAt) {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(expiresAt, "expiresAt");
    Instant now = clock.instant();
    evictExpired(now, seen.size() >= maxEntries ? Integer.MAX_VALUE : EVICTIONS_PER_CALL);
    Instant previous = seen.get(id);
    if (previous != null && previous.isAfter(now)) {
      return false;
    }
    if (previous == null && seen.size() >= maxEntries) {
      return false;
    }
    seen.put(id, expiresAt);
    order.addLast(new Entry(id, expiresAt));
    return true;
  }

  /** Number of signatures held, expired ones included until they are removed. */
  public synchronized int size() {
    return seen.size();
  }

  /**
   * Removes expired entries from the front of the queue. Entries are queued in arrival order, and
   * expiry times follow arrival order to within the clock skew, so the front holds the oldest. An
   * entry that is not yet expired stops the sweep; entries behind it wait for the next call.
   */
  private void evictExpired(Instant now, int limit) {
    for (int i = 0; i < limit && !order.isEmpty(); i++) {
      Entry head = order.peekFirst();
      if (head.expiresAt().isAfter(now)) {
        return;
      }
      order.pollFirst();
      // Only remove the mapping if it still belongs to this queue entry.
      seen.remove(head.id(), head.expiresAt());
    }
  }
}
