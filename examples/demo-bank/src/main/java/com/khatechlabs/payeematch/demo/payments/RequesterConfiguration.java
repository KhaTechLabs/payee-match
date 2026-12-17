package com.khatechlabs.payeematch.demo.payments;

import com.khatechlabs.payeematch.demo.format.DemoCopCodec;
import com.khatechlabs.payeematch.demo.scheme.SchemeKeys;
import com.khatechlabs.payeematch.requester.AuthorizationProvider;
import com.khatechlabs.payeematch.requester.JacksonClientWireCodec;
import com.khatechlabs.payeematch.requester.Participant;
import com.khatechlabs.payeematch.requester.StaticParticipantDirectory;
import com.khatechlabs.payeematch.requester.UkCopClient;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.oauth.ClientAssertion;
import com.khatechlabs.payeematch.security.oauth.ClientCredentialsTokenProvider;
import com.khatechlabs.payeematch.security.tls.TlsContextBuilder;
import com.khatechlabs.payeematch.security.tls.TlsSetup;
import java.io.IOException;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.ssl.pem.PemContent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds the {@link UkCopClient} that sends Demo Bank's checks, from {@link RequesterProperties}:
 *
 * <ul>
 *   <li>an HTTP client with Demo Bank's transport certificate, trusting only the scheme's
 *       authorities, that never follows redirects;
 *   <li>an access token per institution, fetched with a signed client assertion and cached;
 *   <li>a detached signature on every request, and a checked signature on every answer;
 *   <li>the institution for each sort code, from a fixed list of ranges.
 * </ul>
 *
 * <p>Timeouts, retries and the circuit breaker are the client's; only the time limits are set here.
 *
 * @author Navjyot Joshi
 */
@Configuration(proxyBeanMethods = false)
public class RequesterConfiguration {

  /** The client; closed when the application stops. */
  @Bean(destroyMethod = "close")
  public UkCopClient ukCopClient(
      RequesterProperties properties, SchemeKeys schemeKeys, DemoCopCodec codec, JsonMapper json)
      throws IOException, GeneralSecurityException {
    RequesterProperties.Transport t = properties.transport();
    TlsSetup tls =
        TlsContextBuilder.create().pem(t.certificate(), t.privateKey()).trustPem(t.trust()).build();
    HttpClient http =
        HttpClient.newBuilder()
            .sslContext(tls.context())
            .sslParameters(tls.parameters())
            .connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    RequesterProperties.Signing s = properties.signing();
    PrivateKey signingKey = PemContent.load(s.privateKey()).getPrivateKey();
    if (signingKey == null) {
      throw new IllegalStateException("No private key in " + s.privateKey());
    }

    StaticParticipantDirectory.Builder directory = StaticParticipantDirectory.builder();
    Map<String, ClientCredentialsTokenProvider> tokens = new HashMap<>();
    for (RequesterProperties.ParticipantSettings p : properties.participants()) {
      directory.range(p.firstSortCode(), p.lastSortCode(), new Participant(p.id(), p.endpoint()));
      ClientAssertion assertion =
          new ClientAssertion(
              signingKey,
              s.algorithm(),
              s.kid(),
              properties.clientId(),
              p.tokenUri().toString(),
              Duration.ofMinutes(1),
              Clock.systemUTC());
      tokens.put(
          p.id(), ClientCredentialsTokenProvider.builder(p.tokenUri(), assertion, http).build());
    }

    MessageSigning signing =
        MessageSigning.detachedJws(
            DetachedJwsSigner.builder(signingKey, s.algorithm(), s.kid()).build(),
            DetachedJwsVerifier.builder(schemeKeys).build());

    return UkCopClient.builder(
            http,
            directory.build(),
            JacksonClientWireCodec.of(codec, DemoCopCodec.CopResponse.class, json))
        .authorization(AuthorizationProvider.clientCredentials(p -> tokens.get(p.id())))
        .messageSigning(signing)
        .attemptTimeout(properties.attemptTimeout())
        .deadline(properties.deadline())
        .maxAttempts(properties.maxAttempts())
        .build();
  }
}
