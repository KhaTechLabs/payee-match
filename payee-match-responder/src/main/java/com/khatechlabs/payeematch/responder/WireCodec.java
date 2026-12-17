package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;

/**
 * Turns request bodies into {@link PayeeCheckRequest}s and answers into response bodies.
 *
 * <p>The UK message format comes from the specification Pay.UK gives its participants, so it is not
 * part of this library. Most institutions do not implement this interface: they declare a {@link
 * com.khatechlabs.payeematch.protocol.SchemeCodec} bean for their message classes and the starter
 * wraps it in a {@link JacksonWireCodec}. Implement it directly only for a format that is not JSON.
 *
 * <p>Implementations must be thread-safe and must never put a name into an exception message.
 *
 * @author Navjyot Joshi
 */
public interface WireCodec {

  /**
   * Reads a request body.
   *
   * @throws com.khatechlabs.payeematch.protocol.SchemeException if the body is not a valid request
   */
  PayeeCheckRequest decodeRequest(byte[] body);

  /** Writes the body of a successful answer. */
  byte[] encodeResponse(PayeeCheckResponse response);

  /** Writes the body of an error answer. */
  byte[] encodeProblem(Problem problem);

  /** Media type of successful answers. */
  default String responseContentType() {
    return "application/json";
  }

  /** Media type of error answers. */
  default String problemContentType() {
    return "application/problem+json";
  }
}
