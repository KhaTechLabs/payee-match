package com.khatechlabs.payeematch.security.jws;

import java.security.PublicKey;
import java.util.Optional;

/**
 * Finds the public key for a key identifier ({@code kid}), for example from the scheme directory or
 * a JWKS endpoint the institution trusts.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface PublicKeyResolver {

  /** The key for {@code kid}, or empty if it is unknown or revoked. */
  Optional<PublicKey> resolve(String kid);
}
