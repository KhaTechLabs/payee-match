package com.khatechlabs.payeematch.responder.autoconfigure;

import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.SchemeCodec;
import com.khatechlabs.payeematch.protocol.uk.UkCopResponder;
import com.khatechlabs.payeematch.responder.AccessTokenVerifier;
import com.khatechlabs.payeematch.responder.AccountPseudonymiser;
import com.khatechlabs.payeematch.responder.JacksonWireCodec;
import com.khatechlabs.payeematch.responder.LoggingResponderListener;
import com.khatechlabs.payeematch.responder.MicrometerResponderListener;
import com.khatechlabs.payeematch.responder.RequestGate;
import com.khatechlabs.payeematch.responder.ResponderEngine;
import com.khatechlabs.payeematch.responder.ResponderListener;
import com.khatechlabs.payeematch.responder.ResponderMode;
import com.khatechlabs.payeematch.responder.SignerCheck;
import com.khatechlabs.payeematch.responder.UkAccountDirectory;
import com.khatechlabs.payeematch.responder.WireCodec;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.InMemoryReplayCache;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.khatechlabs.payeematch.security.jws.PublicKeyResolver;
import com.khatechlabs.payeematch.security.jws.ReplayCache;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.security.PrivateKey;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.ssl.pem.PemContent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sets up a UK Confirmation of Payee responder endpoint. The application supplies a {@link
 * UkAccountDirectory} and a {@link SchemeCodec} (or {@link WireCodec}); for signed messages a
 * {@link PublicKeyResolver}, a signing key and a {@link SignerCheck}; in direct mode an {@link
 * AccessTokenVerifier}. Every bean defined here can be replaced by declaring one of the same type.
 *
 * <p>Startup fails with a message naming what is missing rather than serving an endpoint that is
 * insecure or cannot answer.
 *
 * @author Navjyot Joshi
 */
@AutoConfiguration(
    afterName = "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "payeematch.responder.enabled", matchIfMissing = true)
@EnableConfigurationProperties({ResponderProperties.class, MatchingProperties.class})
public class PayeeMatchResponderAutoConfiguration {

  private static final Logger LOG =
      LoggerFactory.getLogger(PayeeMatchResponderAutoConfiguration.class);

  /** The matcher, with the configured rule pack and settings. */
  @Bean
  @ConditionalOnMissingBean
  public PayeeMatcher payeeMatcher(MatchingProperties matching) {
    RulePack pack = RulePack.classpath(matching.rulePackOr("uk"));
    LOG.info("Payee matching with rule pack {}", pack);
    return PayeeMatcher.builder().config(matching.toConfig()).rulePack(pack).build();
  }

  /** Turns matches into UK Confirmation of Payee answers. */
  @Bean
  @ConditionalOnMissingBean
  public UkCopResponder ukCopResponder(PayeeMatcher matcher) {
    return new UkCopResponder(matcher);
  }

  /** Wraps the application's {@link SchemeCodec} for JSON bodies. */
  @Bean
  @ConditionalOnMissingBean
  public WireCodec payeeMatchWireCodec(
      ObjectProvider<SchemeCodec<?, ?>> codecs, ObjectProvider<JsonMapper> mappers) {
    SchemeCodec<?, ?> codec = codecs.getIfUnique();
    if (codec == null) {
      throw new IllegalStateException(
          "The payee-match responder needs one SchemeCodec bean for the request and response"
              + " messages of the scheme specification, or a WireCodec bean");
    }
    JsonMapper mapper = mappers.getIfAvailable(JsonMapper::new);
    return wrap(codec, mapper);
  }

  /** Remembers request signatures to reject replays; one instance only, so replace when scaled. */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnBooleanProperty(
      name = "payeematch.responder.signing.enabled",
      matchIfMissing = true)
  public ReplayCache payeeMatchReplayCache(ResponderProperties properties) {
    return new InMemoryReplayCache(properties.signing().replayCacheSize(), Clock.systemUTC());
  }

  /** Verifies request signatures and signs answers. */
  @Bean
  @ConditionalOnMissingBean
  public MessageSigning payeeMatchMessageSigning(
      ResponderProperties properties,
      ObjectProvider<PublicKeyResolver> resolvers,
      ObjectProvider<ReplayCache> replayCaches,
      ObjectProvider<DetachedJwsSigner> signers) {
    ResponderProperties.Signing s = properties.signing();
    if (!s.enabled()) {
      LOG.warn("Payee-match responder message signing is disabled");
      return MessageSigning.none();
    }
    PublicKeyResolver resolver = resolvers.getIfUnique();
    if (resolver == null) {
      throw new IllegalStateException(
          "Message signing needs a PublicKeyResolver bean that finds requesters' signing keys,"
              + " for example from the scheme directory;"
              + " or set payeematch.responder.signing.enabled=false");
    }
    String issuedAt =
        s.issuedAtHeader() == null || s.issuedAtHeader().isBlank() ? null : s.issuedAtHeader();
    DetachedJwsVerifier.Builder verifier =
        DetachedJwsVerifier.builder(resolver)
            .issuedAtHeader(issuedAt)
            .requiredHeaders(s.requiredHeaders().toArray(String[]::new))
            .optionalCriticalHeaders(s.optionalHeaders().toArray(String[]::new))
            .maxAge(s.maxAge())
            .clockSkew(s.clockSkew());
    if (!s.allowedAlgorithms().isEmpty()) {
      verifier.allowedAlgorithms(s.allowedAlgorithms().toArray(JwsAlgorithm[]::new));
    }
    ReplayCache cache = replayCaches.getIfUnique();
    if (cache != null) {
      verifier.replayCache(cache);
    }
    DetachedJwsSigner signer = signers.getIfUnique(() -> signer(s, issuedAt));
    return MessageSigning.detachedJws(signer, verifier.build());
  }

  /** The bounded pool account lookups run on. */
  @Bean
  public LookupPool payeeMatchLookupPool(ResponderProperties properties) {
    return new LookupPool(properties.lookupThreads(), properties.lookupQueue());
  }

  /** Writes an audit line per request. */
  @Bean
  @ConditionalOnBooleanProperty(name = "payeematch.responder.audit.log", matchIfMissing = true)
  public LoggingResponderListener payeeMatchAuditLog() {
    return new LoggingResponderListener();
  }

  /** The request pipeline. */
  @Bean
  @ConditionalOnMissingBean
  public ResponderEngine payeeMatchResponderEngine(
      ResponderProperties properties,
      UkCopResponder responder,
      ObjectProvider<UkAccountDirectory> directories,
      WireCodec codec,
      MessageSigning signing,
      ObjectProvider<AccessTokenVerifier> tokenVerifiers,
      ObjectProvider<SignerCheck> signerChecks,
      ObjectProvider<RequestGate> gates,
      ObjectProvider<ResponderListener> listeners,
      LookupPool pool,
      Environment environment) {
    ResponderMode mode = properties.mode();
    if (mode == null) {
      throw new IllegalStateException(
          "Set payeematch.responder.mode to direct (the responder faces requesters and checks"
              + " mutual TLS and tokens) or proxy (a gateway in front does)");
    }
    UkAccountDirectory directory = directories.getIfUnique();
    if (directory == null) {
      throw new IllegalStateException(
          "The payee-match responder needs one UkAccountDirectory bean that looks accounts up");
    }
    AccessTokenVerifier tokens = tokenVerifiers.getIfUnique();
    if (mode == ResponderMode.DIRECT) {
      String clientAuth = environment.getProperty("server.ssl.client-auth", "");
      if (!clientAuth.toLowerCase(Locale.ROOT).equals("need")) {
        throw new IllegalStateException(
            "Direct mode needs mutual TLS: set server.ssl.client-auth=need with server SSL");
      }
      if (tokens == null) {
        throw new IllegalStateException(
            "Direct mode needs an AccessTokenVerifier bean that checks requesters' access tokens");
      }
    }
    if (properties.maxBodySize().toBytes() > Integer.MAX_VALUE - 1) {
      throw new IllegalStateException("payeematch.responder.max-body-size is too large");
    }
    List<ResponderListener> all = listeners.orderedStream().toList();
    ResponderEngine.Builder b =
        ResponderEngine.builder(responder, directory, codec)
            .mode(mode)
            .accessTokenVerifier(tokens)
            .messageSigning(signing)
            .signerCheck(signerCheck(properties.signing(), signing, signerChecks))
            .signatureHeader(properties.signing().header())
            .requestGate(gates.getIfUnique(RequestGate::open))
            .listeners(all)
            .lookupExecutor(pool.executor(), properties.lookupTimeout())
            .maxBodyBytes((int) properties.maxBodySize().toBytes());
    String key = properties.audit().identifierKey();
    if (key != null && !key.isBlank()) {
      byte[] bytes;
      try {
        bytes = Base64.getDecoder().decode(key.strip());
      } catch (IllegalArgumentException e) {
        throw new IllegalStateException("payeematch.responder.audit.identifier-key is not Base64");
      }
      b.pseudonymiser(new AccountPseudonymiser(bytes));
    }
    LOG.info(
        "Payee-match responder on {} in {} mode, signing {}",
        properties.path(),
        mode.name().toLowerCase(Locale.ROOT),
        properties.signing().enabled() ? "on" : "off");
    return b.build();
  }

  /** The HTTP endpoint. */
  @Bean
  public RouterFunction<ServerResponse> payeeMatchResponderRoute(
      ResponderEngine engine, ResponderProperties properties) {
    return new ResponderEndpoint(
            engine, properties.signing().header(), properties.proxy().clientIdHeader())
        .route(properties.path());
  }

  @SuppressWarnings("unchecked") // The request type is read from the codec's own declaration.
  private static <Q, S> WireCodec wrap(SchemeCodec<Q, S> codec, JsonMapper mapper) {
    Class<?> type =
        ResolvableType.forClass(ClassUtils.getUserClass(codec))
            .as(SchemeCodec.class)
            .getGeneric(0)
            .resolve();
    if (type == null || type == Object.class) {
      throw new IllegalStateException(
          "Cannot tell the request message class of "
              + codec.getClass().getName()
              + "; implement SchemeCodec<YourRequest, YourResponse> in a named class, or declare"
              + " a WireCodec bean with JacksonWireCodec.of(codec, YourRequest.class, mapper)");
    }
    return JacksonWireCodec.of(codec, (Class<Q>) type, mapper);
  }

  private static DetachedJwsSigner signer(ResponderProperties.Signing s, String issuedAt) {
    if (s.kid() == null || s.kid().isBlank() || s.privateKey() == null) {
      throw new IllegalStateException(
          "Message signing needs payeematch.responder.signing.kid and"
              + " payeematch.responder.signing.private-key, or a DetachedJwsSigner bean");
    }
    PrivateKey key;
    try (InputStream in = s.privateKey().getInputStream()) {
      key = PemContent.load(in).getPrivateKey();
    } catch (IOException | RuntimeException e) {
      throw new IllegalStateException(
          "Cannot read the signing key " + s.privateKey().getDescription(), e);
    }
    if (key == null) {
      throw new IllegalStateException("No private key in " + s.privateKey().getDescription());
    }
    DetachedJwsSigner.Builder b =
        DetachedJwsSigner.builder(key, s.algorithm(), s.kid())
            .issuedAtHeader(issuedAt)
            .uniqueIdHeader(
                s.uniqueIdHeader() == null || s.uniqueIdHeader().isBlank()
                    ? null
                    : s.uniqueIdHeader());
    for (Map.Entry<String, String> e : s.criticalHeaders().entrySet()) {
      b.criticalHeader(e.getKey(), e.getValue());
    }
    if (s.type() != null && !s.type().isBlank()) {
      b.type(s.type());
    }
    return b.build();
  }

  private static SignerCheck signerCheck(
      ResponderProperties.Signing s, MessageSigning signing, ObjectProvider<SignerCheck> checks) {
    SignerCheck check = checks.getIfUnique();
    if (check != null || !signing.verifiesSignatures()) {
      return check;
    }
    if (s.anySigner()) {
      LOG.warn(
          "Payee-match responder accepts request signatures from any known key: the gateway in"
              + " front must check that each key belongs to its requester");
      return SignerCheck.anySigner();
    }
    throw new IllegalStateException(
        "Message signing needs a SignerCheck bean that ties signing keys to requesters, for"
            + " example SignerCheck.keyOwner(directory::ownerOfKey); or set"
            + " payeematch.responder.signing.any-signer=true if a gateway in front makes this"
            + " check");
  }

  /** Records metrics when Micrometer is in use. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(MeterRegistry.class)
  static class MetricsConfiguration {

    @Bean
    ResponderListener payeeMatchMetrics(ObjectProvider<MeterRegistry> registries) {
      return new ResponderListener() {
        private volatile MicrometerResponderListener delegate;
        private volatile boolean resolved;

        @Override
        public void onCheck(com.khatechlabs.payeematch.responder.CheckRecord record) {
          if (!resolved) {
            MeterRegistry registry = registries.getIfUnique();
            delegate = registry == null ? null : new MicrometerResponderListener(registry);
            resolved = true;
          }
          MicrometerResponderListener d = delegate;
          if (d != null) {
            d.onCheck(record);
          }
        }
      };
    }
  }

  /** Reports the responder's state when Spring Boot health is in use. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(HealthIndicator.class)
  static class HealthConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = "payeeMatchResponderHealthIndicator")
    HealthIndicator payeeMatchResponderHealthIndicator(
        ResponderEngine engine,
        LookupPool pool,
        MatchingProperties matching,
        ResponderProperties properties) {
      return () -> {
        Health.Builder h = pool.saturated() ? Health.outOfService() : Health.up();
        return h.withDetail("mode", engine.mode().name().toLowerCase(Locale.ROOT))
            .withDetail("rulePack", matching.rulePackOr("uk"))
            .withDetail("signing", properties.signing().enabled())
            .withDetail("lookupsActive", pool.active())
            .withDetail("lookupsQueued", pool.queued())
            .build();
      };
    }
  }
}
