package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.SchemeException;

/**
 * The problems the responder itself reports. Details never contain names or message bodies.
 *
 * @author Navjyot Joshi
 */
final class ResponderProblems {

  private ResponderProblems() {}

  static SchemeException malformed(String detail) {
    return new SchemeException(Problem.of(400, "Bad request", detail));
  }

  static Problem invalidSignature(String detail) {
    return Problem.of(400, "Invalid signature", detail);
  }

  static Problem unauthorized(String detail) {
    return Problem.of(401, "Unauthorized", detail);
  }

  static Problem forbidden(String detail) {
    return Problem.of(403, "Forbidden", detail);
  }

  static Problem tooLarge(long limit) {
    return Problem.of(413, "Request too large", "Body is larger than " + limit + " bytes");
  }

  static Problem tooManyRequests() {
    return Problem.of(429, "Too many requests");
  }

  static Problem internalError() {
    return Problem.of(500, "Internal error", "The check could not be performed");
  }

  static Problem unavailable(String detail) {
    return Problem.of(503, "Service unavailable", detail);
  }
}
