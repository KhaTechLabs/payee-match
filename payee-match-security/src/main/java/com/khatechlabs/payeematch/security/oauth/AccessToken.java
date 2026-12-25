package com.khatechlabs.payeematch.security.oauth;

import java.time.Instant;

/**
 * An OAuth access token and when it expires. {@link #toString()} hides the token value so it does
 * not reach logs.
 *
 * @param value the bearer token
 * @param expiresAt when the authorisation server says it expires
 *
 * @author Navjyot Joshi
 */
public record AccessToken(String value, Instant expiresAt) {

  /** Validates. */
  public AccessToken {
    if (value == null || value.isEmpty() || expiresAt == null) {
      throw new IllegalArgumentException("token value and expiry are required");
    }
  }

  /** The value for an HTTP {@code Authorization} header. */
  public String authorizationHeader() {
    return "Bearer " + value;
  }

  @Override
  public String toString() {
    return "AccessToken[expiresAt=" + expiresAt + "]";
  }
}
