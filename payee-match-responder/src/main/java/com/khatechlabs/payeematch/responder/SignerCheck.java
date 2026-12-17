package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier.VerifiedSignature;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Decides whether the requester may sign with the key that signed its request. A valid signature
 * proves which key signed, not that the key belongs to the requester that the TLS certificate and
 * access token identified: without this check, a participant holding another participant's signing
 * key could sign as them.
 *
 * <p>Use {@link #keyOwner} when the scheme directory says which participant owns each key, or
 * {@link #header} when a signed header names the participant. {@link #anySigner()} turns the check
 * off, for a gateway that makes it before the request reaches the responder.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface SignerCheck {

  /**
   * Whether the requester may sign with the key of {@code signature}.
   *
   * @param clientId the requester as authenticated, or as named by the gateway in proxy mode; empty
   *     when unknown
   * @param signature the verified signature, with its key id and headers
   */
  boolean allows(Optional<String> clientId, VerifiedSignature signature);

  /**
   * The key must belong to the requester: {@code ownerOfKey} gives the participant that owns a key
   * id, for example from the scheme directory, and it must equal the requester's id. A request from
   * an unknown requester, or signed with a key of unknown owner, is refused.
   */
  static SignerCheck keyOwner(Function<String, Optional<String>> ownerOfKey) {
    Objects.requireNonNull(ownerOfKey, "ownerOfKey");
    return (clientId, signature) ->
        clientId.isPresent() && clientId.equals(ownerOfKey.apply(signature.kid()));
  }

  /**
   * A signed header must name the requester: {@code clientOfValue} turns the header's value into a
   * participant id, and it must equal the requester's id. A missing or non-text header, or an
   * unknown requester, is refused. With UK Open Banking signatures the header is {@code
   * http://openbanking.org.uk/iss}; require it in the verifier so that it is always present.
   */
  static SignerCheck header(String name, Function<String, Optional<String>> clientOfValue) {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("header name is required");
    }
    Objects.requireNonNull(clientOfValue, "clientOfValue");
    return (clientId, signature) ->
        clientId.isPresent()
            && signature.headers().get(name) instanceof String value
            && clientId.equals(clientOfValue.apply(value));
  }

  /**
   * Accepts any key that produced a valid signature. Use it only when something before the
   * responder, such as the gateway, already ties signing keys to requesters.
   */
  static SignerCheck anySigner() {
    return (clientId, signature) -> true;
  }
}
