package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.security.oauth.ClientCredentialsTokenProvider;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Supplies the {@code Authorization} header for a check sent to a participant.
 *
 * <p>In UK Confirmation of Payee each responding institution runs its own authorisation server, so
 * the token depends on the participant. Implementations must be thread-safe and must never log the
 * header value.
 *
 * @author Navjyot Joshi
 */
public interface AuthorizationProvider {

  /**
   * The header value for {@code participant}, for example {@code Bearer ...}, or empty to send
   * none.
   *
   * @throws RuntimeException if no credential can be obtained; the check then ends as "not
   *     possible" with {@link VerificationFailure#AUTHORIZATION_FAILED}
   */
  Optional<String> authorization(Participant participant);

  /**
   * Called when {@code participant} answered 401, before the one retry with a new credential.
   * Forget any cached token for it.
   */
  default void invalidate(Participant participant) {}

  /** No {@code Authorization} header, for example behind a gateway that adds it. */
  static AuthorizationProvider none() {
    return participant -> Optional.empty();
  }

  /**
   * OAuth client credentials, with one token provider per participant. {@code factory} is called
   * once for each participant id, the first time a check is sent to it.
   */
  static AuthorizationProvider clientCredentials(
      Function<Participant, ClientCredentialsTokenProvider> factory) {
    if (factory == null) {
      throw new IllegalArgumentException("factory must not be null");
    }
    Map<String, ClientCredentialsTokenProvider> providers = new ConcurrentHashMap<>();
    return new AuthorizationProvider() {
      @Override
      public Optional<String> authorization(Participant participant) {
        ClientCredentialsTokenProvider p =
            providers.computeIfAbsent(participant.id(), id -> factory.apply(participant));
        return Optional.of(p.token().authorizationHeader());
      }

      @Override
      public void invalidate(Participant participant) {
        ClientCredentialsTokenProvider p = providers.get(participant.id());
        if (p != null) {
          p.invalidate();
        }
      }
    };
  }
}
