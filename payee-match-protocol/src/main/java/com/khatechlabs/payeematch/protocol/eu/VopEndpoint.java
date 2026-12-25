package com.khatechlabs.payeematch.protocol.eu;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * One API address of a participant as the EPC Directory Service lists it.
 *
 * @param uri the full address, path included, used as given
 * @param environment live or test
 * @param apiVersion the version of the API the address serves
 * @param priority 1 is the primary address, 2 and up are backups
 * @param validFrom when this record starts to be valid
 * @param validUntil when it stops, if it does
 * @param accountHoldingBics the BICs of the banks whose accounts this address answers for; empty
 *     means the address serves every BIC of the participant
 *
 * @author Navjyot Joshi
 */
public record VopEndpoint(
    URI uri,
    EdsEnvironment environment,
    int apiVersion,
    int priority,
    Instant validFrom,
    Optional<Instant> validUntil,
    Set<Bic> accountHoldingBics) {

  /** The only API version there is so far. */
  public static final int CURRENT_VERSION = 1;

  /** A live, primary address of the current version, valid at all times. */
  public static VopEndpoint live(URI uri) {
    return new VopEndpoint(
        uri, EdsEnvironment.LIVE, CURRENT_VERSION, 1, Instant.MIN, Optional.empty());
  }

  /** An address that serves every BIC of its participant. */
  public VopEndpoint(
      URI uri,
      EdsEnvironment environment,
      int apiVersion,
      int priority,
      Instant validFrom,
      Optional<Instant> validUntil) {
    this(uri, environment, apiVersion, priority, validFrom, validUntil, Set.of());
  }

  /** Validates and copies. */
  public VopEndpoint {
    if (uri == null || environment == null || validFrom == null) {
      throw new IllegalArgumentException("uri, environment and validFrom are required");
    }
    if (priority < 1) {
      throw new IllegalArgumentException("priority starts at 1");
    }
    validUntil = validUntil == null ? Optional.empty() : validUntil;
    accountHoldingBics = accountHoldingBics == null ? Set.of() : Set.copyOf(accountHoldingBics);
  }

  /** Whether the record is valid at {@code now}. */
  public boolean isValidAt(Instant now) {
    return !now.isBefore(validFrom) && validUntil.map(u -> now.isBefore(u)).orElse(true);
  }

  /** Whether the address answers for the account of a bank with this BIC. */
  public boolean serves(Bic bic) {
    return accountHoldingBics.isEmpty() || accountHoldingBics.stream().anyMatch(b -> b.sameAs(bic));
  }
}
