package com.khatechlabs.payeematch.security.jws;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Shared helpers for detached, unencoded-payload JWS.
 *
 * @author Navjyot Joshi
 */
final class DetachedJws {

  /** Header names the signer sets itself. */
  static final Set<String> RESERVED =
      Set.of("alg", "kid", "b64", "crit", "typ", "cty", "jku", "x5u");

  private DetachedJws() {}

  /** ASCII(BASE64URL(header)) || '.' || payload, as RFC 7797 defines for b64=false. */
  static byte[] signingInput(String encodedHeader, byte[] payload) {
    byte[] head = encodedHeader.getBytes(StandardCharsets.US_ASCII);
    byte[] out = new byte[head.length + 1 + payload.length];
    System.arraycopy(head, 0, out, 0, head.length);
    out[head.length] = '.';
    System.arraycopy(payload, 0, out, head.length + 1, payload.length);
    return out;
  }
}
