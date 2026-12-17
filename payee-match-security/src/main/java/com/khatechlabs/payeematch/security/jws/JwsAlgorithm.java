package com.khatechlabs.payeematch.security.jws;

import com.nimbusds.jose.JWSAlgorithm;

/**
 * Signature algorithms accepted for scheme messages. Only these two are supported; weaker or
 * symmetric algorithms ({@code none}, HMAC, RSA PKCS#1 v1.5) are never accepted.
 *
 * @author Navjyot Joshi
 */
public enum JwsAlgorithm {
  /** RSASSA-PSS with SHA-256. */
  PS256,
  /** ECDSA on P-256 with SHA-256. */
  ES256;

  JWSAlgorithm nimbus() {
    return this == ES256 ? JWSAlgorithm.ES256 : JWSAlgorithm.PS256;
  }

  static JwsAlgorithm of(JWSAlgorithm alg) {
    for (JwsAlgorithm a : values()) {
      if (a.nimbus().equals(alg)) {
        return a;
      }
    }
    return null;
  }
}
