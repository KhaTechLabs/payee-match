package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import java.util.Optional;

/**
 * Turns a {@link PayeeCheckRequest} into a request body and a response body back into a {@link
 * PayeeCheckResponse}.
 *
 * <p>The UK message format comes from the specification Pay.UK gives its participants, so it is not
 * part of this library. Most institutions implement {@link
 * com.khatechlabs.payeematch.protocol.SchemeCodec} for their message classes and wrap it in a
 * {@link JacksonClientWireCodec}. An aggregator with its own API is reached by implementing this
 * interface for that API.
 *
 * <p>Implementations must be thread-safe and must never put a name into an exception message.
 *
 * @author Navjyot Joshi
 */
public interface ClientWireCodec {

  /** Writes the request body. */
  byte[] encodeRequest(PayeeCheckRequest request);

  /**
   * Reads the body of a successful answer.
   *
   * @throws RuntimeException if the body is not a valid answer
   */
  PayeeCheckResponse decodeResponse(byte[] body);

  /** Reads the body of an error answer, if it can; never throws. */
  default Optional<Problem> decodeProblem(int status, byte[] body) {
    return Optional.empty();
  }

  /** Media type of request bodies. */
  default String requestContentType() {
    return "application/json";
  }
}
