package com.khatechlabs.payeematch.requester;

import java.net.URI;
import java.util.Locale;

/**
 * An institution that answers payee checks, and the address of its endpoint.
 *
 * @param id stable identifier of the institution, for example its scheme participant id; used to
 *     keep circuit breakers and access tokens apart
 * @param endpoint absolute {@code https} (or, for tests and internal gateways, {@code http}) URI to
 *     send checks to
 *
 * @author Navjyot Joshi
 */
public record Participant(String id, URI endpoint) {

  /** Validates. */
  public Participant {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("id must not be blank");
    }
    if (endpoint == null || !endpoint.isAbsolute() || endpoint.getHost() == null) {
      throw new IllegalArgumentException("endpoint must be an absolute URI with a host");
    }
    String scheme = endpoint.getScheme().toLowerCase(Locale.ROOT);
    if (!scheme.equals("https") && !scheme.equals("http")) {
      throw new IllegalArgumentException("endpoint must use https or http");
    }
  }

  /** A participant from an endpoint string. */
  public static Participant of(String id, String endpoint) {
    return new Participant(id, URI.create(endpoint));
  }
}
