package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Remembers recent answers for an account and name, so a payer who checks the same payee again (for
 * example an accounts-payable run that pays the same supplier every week) is not checked again
 * within a short time. Off unless given to {@link UkCopClient.Builder#verifiedPairCache}.
 *
 * <p>The key is an HMAC-SHA256 of the account, the name after light normalisation (Unicode NFKC,
 * lower case, single spaces) and the account type; neither the account nor the name is stored as a
 * key. The cached answer does hold the registered name the other institution returned, if any, so
 * the cache is personal data under GDPR: keep the time to live short, and check that reusing
 * answers fits the scheme's rules before turning it on. Only answers with an outcome in {@link
 * Builder#outcomes} are kept, by default only {@link CheckOutcome#MATCH}; "not possible" results
 * are never kept. Thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class VerifiedPairCache {

  private static final int MIN_KEY_BYTES = 32;

  private record Cached(VerificationResult result, Instant expiresAt) {}

  private final byte[] key;
  private final Duration ttl;
  private final Set<CheckOutcome> outcomes;
  private final Clock clock;
  private final LinkedHashMap<String, Cached> entries;

  private VerifiedPairCache(Builder b) {
    this.key = b.key;
    this.ttl = b.ttl;
    this.outcomes = EnumSet.copyOf(b.outcomes);
    this.clock = b.clock;
    int max = b.maxEntries;
    this.entries =
        new LinkedHashMap<>(16, 0.75f, true) {
          private static final long serialVersionUID = 1L;

          @Override
          protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
            return size() > max;
          }
        };
  }

  /**
   * Starts a builder with the secret for the cache keys: at least 32 random bytes, kept like any
   * other secret.
   */
  public static Builder builder(byte[] key) {
    return new Builder(key);
  }

  /** Forgets every cached answer. */
  public void clear() {
    synchronized (entries) {
      entries.clear();
    }
  }

  /** Number of answers held. */
  public int size() {
    synchronized (entries) {
      return entries.size();
    }
  }

  Optional<VerificationResult> get(PayeeCheckRequest request) {
    String k = keyOf(request);
    Instant now = clock.instant();
    synchronized (entries) {
      Cached e = entries.get(k);
      if (e == null) {
        return Optional.empty();
      }
      if (!now.isBefore(e.expiresAt())) {
        entries.remove(k);
        return Optional.empty();
      }
      return Optional.of(e.result());
    }
  }

  void put(PayeeCheckRequest request, VerificationResult result) {
    if (!result.answered() || result.fromCache() || !outcomes.contains(result.outcome())) {
      return;
    }
    String k = keyOf(request);
    Cached e = new Cached(result, clock.instant().plus(ttl));
    synchronized (entries) {
      entries.put(k, e);
    }
  }

  static String normalise(String name) {
    String n = Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    return String.join(" ", n.strip().split("\\s+"));
  }

  private String keyOf(PayeeCheckRequest request) {
    StringBuilder s = new StringBuilder();
    if (request.account() instanceof UkAccount uk) {
      s.append("GB:")
          .append(uk.sortCode().digits())
          .append(':')
          .append(uk.accountNumber())
          .append(':')
          .append(uk.secondaryReference().orElse(""));
    } else {
      s.append(request.account().country()).append(':').append(request.account());
    }
    s.append('\n').append(normalise(request.name())).append('\n').append(request.accountType());
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      byte[] digest = mac.doFinal(s.toString().getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    } catch (InvalidKeyException e) {
      throw new IllegalStateException("Invalid cache key", e);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is not available", e);
    }
  }

  /** Builder for {@link VerifiedPairCache}. */
  public static final class Builder {

    private final byte[] key;
    private Duration ttl = Duration.ofHours(24);
    private int maxEntries = 10_000;
    private Set<CheckOutcome> outcomes = EnumSet.of(CheckOutcome.MATCH);
    private Clock clock = Clock.systemUTC();

    private Builder(byte[] key) {
      if (key == null || key.length < MIN_KEY_BYTES) {
        throw new IllegalArgumentException("key must be at least " + MIN_KEY_BYTES + " bytes");
      }
      this.key = Arrays.copyOf(key, key.length);
    }

    /** How long an answer is reused; default 24 hours. */
    public Builder ttl(Duration value) {
      if (value == null || value.isNegative() || value.isZero()) {
        throw new IllegalArgumentException("ttl must be positive");
      }
      this.ttl = value;
      return this;
    }

    /** Most answers held; the least recently used go first. Default 10,000. */
    public Builder maxEntries(int value) {
      if (value < 1) {
        throw new IllegalArgumentException("maxEntries must be positive");
      }
      this.maxEntries = value;
      return this;
    }

    /** Outcomes worth keeping; default only MATCH. NOT_POSSIBLE is never kept. */
    public Builder outcomes(Set<CheckOutcome> values) {
      if (values == null || values.isEmpty()) {
        throw new IllegalArgumentException("outcomes must not be empty");
      }
      this.outcomes = EnumSet.copyOf(values);
      this.outcomes.remove(CheckOutcome.NOT_POSSIBLE);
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

    /** Builds the cache. */
    public VerifiedPairCache build() {
      return new VerifiedPairCache(this);
    }
  }
}
