package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.uk.SortCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the answers of a slower directory in memory.
 *
 * <p>Found participants are kept for {@link Builder#ttl}, sort codes without a participant for
 * {@link Builder#notFoundTtl}. When the underlying directory fails, an expired answer is used for
 * up to {@link Builder#staleIfError} longer, so a short directory outage does not stop checks. When
 * more than {@link Builder#maxEntries} sort codes are held, expired entries are dropped, and if
 * that is not enough the cache starts again empty. Thread-safe.
 *
 * <p>A shared cache (for example Redis) can be added by implementing {@link ParticipantDirectory}
 * over it and wrapping that in this class.
 *
 * @author Navjyot Joshi
 */
public final class CachingParticipantDirectory implements ParticipantDirectory {

  private record Entry(Optional<Participant> participant, Instant expiresAt) {
  }

  private final ParticipantDirectory delegate;
  private final Duration ttl;
  private final Duration notFoundTtl;
  private final Duration staleIfError;
  private final int maxEntries;
  private final Clock clock;
  private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

  private CachingParticipantDirectory(Builder b) {
    this.delegate = b.delegate;
    this.ttl = b.ttl;
    this.notFoundTtl = b.notFoundTtl;
    this.staleIfError = b.staleIfError;
    this.maxEntries = b.maxEntries;
    this.clock = b.clock;
  }

  /** Starts a builder around {@code delegate}. */
  public static Builder builder(ParticipantDirectory delegate) {
    return new Builder(delegate);
  }

  @Override
  public Optional<Participant> find(SortCode sortCode) {
    String key = sortCode.digits();
    Instant now = clock.instant();
    Entry cached = entries.get(key);
    if (cached != null && now.isBefore(cached.expiresAt())) {
      return cached.participant();
    }
    Optional<Participant> found;
    try {
      found = delegate.find(sortCode);
      if (found == null) {
        found = Optional.empty();
      }
    } catch (RuntimeException e) {
      // The directory is your code and may throw anything; fall back to a stale entry if one is
      // allowed.
      if (cached != null && now.isBefore(cached.expiresAt().plus(staleIfError))) {
        return cached.participant();
      }
      throw e;
    }
    if (entries.size() >= maxEntries && !entries.containsKey(key)) {
      entries.values().removeIf(v -> !now.isBefore(v.expiresAt()));
      if (entries.size() >= maxEntries) {
        entries.clear();
      }
    }
    entries.put(key, new Entry(found, now.plus(found.isPresent() ? ttl : notFoundTtl)));
    return found;
  }

  /** Forgets every cached answer. */
  public void clear() {
    entries.clear();
  }

  /** Builder for {@link CachingParticipantDirectory}. */
  public static final class Builder {

    private final ParticipantDirectory delegate;
    private Duration ttl = Duration.ofHours(1);
    private Duration notFoundTtl = Duration.ofMinutes(5);
    private Duration staleIfError = Duration.ofHours(24);
    private int maxEntries = 20_000;
    private Clock clock = Clock.systemUTC();

    private Builder(ParticipantDirectory delegate) {
      if (delegate == null) {
        throw new IllegalArgumentException("delegate must not be null");
      }
      this.delegate = delegate;
    }

    /** How long a found participant is kept; default 1 hour. */
    public Builder ttl(Duration value) {
      this.ttl = positive(value, "ttl");
      return this;
    }

    /** How long "no participant" is kept; default 5 minutes. */
    public Builder notFoundTtl(Duration value) {
      this.notFoundTtl = positive(value, "notFoundTtl");
      return this;
    }

    /** How long past expiry an answer may be used while the directory fails; default 24 hours. */
    public Builder staleIfError(Duration value) {
      if (value == null || value.isNegative()) {
        throw new IllegalArgumentException("staleIfError must not be negative");
      }
      this.staleIfError = value;
      return this;
    }

    /** Most sort codes held; default 20,000. */
    public Builder maxEntries(int value) {
      if (value < 1) {
        throw new IllegalArgumentException("maxEntries must be positive");
      }
      this.maxEntries = value;
      return this;
    }

    /** Clock for expiry; for tests. */
    public Builder clock(Clock value) {
      if (value == null) {
        throw new IllegalArgumentException("clock must not be null");
      }
      this.clock = value;
      return this;
    }

    /** Builds the directory. */
    public CachingParticipantDirectory build() {
      return new CachingParticipantDirectory(this);
    }

    private static Duration positive(Duration value, String name) {
      if (value == null || value.isNegative() || value.isZero()) {
        throw new IllegalArgumentException(name + " must be positive");
      }
      return value;
    }
  }
}
