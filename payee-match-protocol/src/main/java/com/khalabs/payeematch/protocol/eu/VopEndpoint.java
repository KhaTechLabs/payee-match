package com.khalabs.payeematch.protocol.eu;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;

/**
 * One API address of a participant as the EPC Directory Service lists it.
 *
 * @param uri the full address, path included, used as given
 * @param environment live or test
 * @param apiVersion the version of the API the address serves
 * @param priority 1 is the primary address, 2 and up are backups
 * @param validFrom when this record starts to be valid
 * @param validUntil when it stops, if it does
 * @author Navjyot Joshi
 */
public record VopEndpoint(
    URI uri,
    EdsEnvironment environment,
    int apiVersion,
    int priority,
    Instant validFrom,
    Optional<Instant> validUntil) {

  /** The only API version there is so far. */
  public static final int CURRENT_VERSION = 1;

  /** A live, primary address of the current version, valid at all times. */
  public static VopEndpoint live(URI uri) {
    return new VopEndpoint(
        uri, EdsEnvironment.LIVE, CURRENT_VERSION, 1, Instant.MIN, Optional.empty());
  }

  /** Validates. */
  public VopEndpoint {
    if (uri == null || environment == null || validFrom == null) {
      throw new IllegalArgumentException("uri, environment and validFrom are required");
    }
    if (priority < 1) {
      throw new IllegalArgumentException("priority starts at 1");
    }
    validUntil = validUntil == null ? Optional.empty() : validUntil;
  }

  /** Whether the record is valid at {@code now}. */
  public boolean isValidAt(Instant now) {
    return !now.isBefore(validFrom) && validUntil.map(u -> now.isBefore(u)).orElse(true);
  }
}
