package com.khatechlabs.payeematch.protocol;

import java.net.URI;
import java.util.Optional;

/**
 * An error in the shape of RFC 9457 problem details, independent of any JSON library. Codecs turn
 * scheme errors into this and back. The detail must never contain a payee name, because problem
 * responses end up in logs.
 *
 * @param type URI identifying the problem type; {@code about:blank} when only the status matters
 * @param title short summary of the problem type
 * @param status HTTP status code
 * @param detail explanation of this occurrence, if any
 * @param instance URI identifying this occurrence, if any
 *
 * @author Navjyot Joshi
 */
public record Problem(
    URI type, String title, int status, Optional<String> detail, Optional<URI> instance) {

  private static final URI BLANK = URI.create("about:blank");

  /** Validates. */
  public Problem {
    type = type == null ? BLANK : type;
    if (title == null || title.isBlank()) {
      throw new IllegalArgumentException("title must not be blank");
    }
    if (status < 400 || status > 599) {
      throw new IllegalArgumentException("status must be an HTTP error status");
    }
    detail = detail == null ? Optional.empty() : detail;
    instance = instance == null ? Optional.empty() : instance;
  }

  /** A problem identified by its status alone. */
  public static Problem of(int status, String title) {
    return new Problem(BLANK, title, status, Optional.empty(), Optional.empty());
  }

  /** A problem identified by its status, with a detail message. */
  public static Problem of(int status, String title, String detail) {
    return new Problem(BLANK, title, status, Optional.of(detail), Optional.empty());
  }
}
