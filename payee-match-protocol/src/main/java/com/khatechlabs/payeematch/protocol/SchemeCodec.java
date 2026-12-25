package com.khatechlabs.payeematch.protocol;

/**
 * Converts between a scheme's wire messages and the scheme-independent request and response.
 *
 * <p>The type parameters are the scheme's own message classes. For UK Confirmation of Payee these
 * are the classes an institution generates from the specification it receives from Pay.UK, which is
 * not public and therefore not part of this library. Implement this interface once for those
 * classes; the responder and requester modules use it to stay independent of the wire format.
 *
 * <p>Implementations must be thread-safe and must not log names.
 *
 * @param <Q> the scheme's request message
 * @param <S> the scheme's response message
 *
 * @author Navjyot Joshi
 */
public interface SchemeCodec<Q, S> {

  /**
   * Reads an incoming request (responder side).
   *
   * @throws SchemeException if the message is invalid; its problem is returned to the caller
   */
  PayeeCheckRequest decodeRequest(Q message);

  /** Builds the response message (responder side). */
  S encodeResponse(PayeeCheckResponse response);

  /** Builds an outgoing request (requester side). */
  Q encodeRequest(PayeeCheckRequest request);

  /**
   * Reads a response from another institution (requester side).
   *
   * @throws SchemeException if the message is invalid
   */
  PayeeCheckResponse decodeResponse(S message);
}
