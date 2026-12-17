package com.khatechlabs.payeematch.security;

import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier.VerifiedSignature;
import com.khatechlabs.payeematch.security.jws.JwsVerificationException;
import java.util.Optional;

/**
 * How a scheme protects message bodies, so requester and responder code does not depend on one
 * scheme's choice. UK Confirmation of Payee signs bodies with a detached JWS; a scheme that relies
 * on mutual TLS alone uses {@link #none()}.
 *
 * @author Navjyot Joshi
 */
public interface MessageSigning {

  /** The signature to send with {@code body}, or empty if the scheme does not sign. */
  Optional<String> sign(byte[] body);

  /**
   * Checks the signature that came with {@code body}.
   *
   * @return the verified signature, with the key that made it, so the caller can check that this
   *     key belongs to the party it expects; empty when the scheme does not sign
   * @throws JwsVerificationException if the signature is required and missing, or invalid
   */
  Optional<VerifiedSignature> verify(byte[] body, Optional<String> signature)
      throws JwsVerificationException;

  /** Whether incoming signatures are checked; false only for {@link #none()}. */
  default boolean verifiesSignatures() {
    return true;
  }

  /** No message signatures; transport security alone protects the message. */
  static MessageSigning none() {
    return new MessageSigning() {
      @Override
      public Optional<String> sign(byte[] body) {
        return Optional.empty();
      }

      @Override
      public Optional<VerifiedSignature> verify(byte[] body, Optional<String> signature) {
        return Optional.empty();
      }

      @Override
      public boolean verifiesSignatures() {
        return false;
      }
    };
  }

  /** Detached JWS: outgoing bodies are signed, incoming ones must carry a valid signature. */
  static MessageSigning detachedJws(DetachedJwsSigner signer, DetachedJwsVerifier verifier) {
    if (signer == null || verifier == null) {
      throw new IllegalArgumentException("signer and verifier are required");
    }
    return new MessageSigning() {
      @Override
      public Optional<String> sign(byte[] body) {
        return Optional.of(signer.sign(body));
      }

      @Override
      public Optional<VerifiedSignature> verify(byte[] body, Optional<String> signature)
          throws JwsVerificationException {
        return Optional.of(
            verifier.verify(
                signature.orElseThrow(() -> new JwsVerificationException("Signature is missing")),
                body));
      }
    };
  }
}
