package com.khatechlabs.payeematch.responder.autoconfigure;

import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.EpcVopResponder;
import com.khatechlabs.payeematch.protocol.eu.eds.EdsFileLoader;
import com.khatechlabs.payeematch.protocol.eu.eds.FileEpcDirectory;
import com.khatechlabs.payeematch.responder.AccountPseudonymiser;
import com.khatechlabs.payeematch.responder.EpcClientCheck;
import com.khatechlabs.payeematch.responder.EuAccountDirectory;
import com.khatechlabs.payeematch.responder.EuResponderEngine;
import com.khatechlabs.payeematch.responder.LoggingResponderListener;
import com.khatechlabs.payeematch.responder.MicrometerResponderListener;
import com.khatechlabs.payeematch.responder.ResponderListener;
import com.khatechlabs.payeematch.responder.ResponderMode;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Sets up an EPC Verification Of Payee responder endpoint when {@code
 * payeematch.responder.eu.enabled} is true. The application supplies an {@link EuAccountDirectory}
 * over its accounts and an {@link EpcDirectory} over its local copy of the EPC Directory Service.
 * The beans defined here can be replaced by declaring one of the same type.
 *
 * <p>The EU endpoint can run beside the UK one or alone; to run it alone, set {@code
 * payeematch.responder.enabled=false}, which turns the UK endpoint off. Startup fails with a
 * message naming what is missing rather than serving an endpoint that is insecure or cannot answer.
 *
 * @author Navjyot Joshi
 */
@AutoConfiguration(after = PayeeMatchResponderAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "payeematch.responder.eu.enabled")
@EnableConfigurationProperties({ResponderProperties.class, EuResponderProperties.class})
public class PayeeMatchEuResponderAutoConfiguration {

  private static final Logger LOG =
      LoggerFactory.getLogger(PayeeMatchEuResponderAutoConfiguration.class);

  /** Turns matches into VOP answers, with the EU rule pack and the EPC recommendations. */
  @Bean
  @ConditionalOnMissingBean
  public EpcVopResponder payeeMatchEpcVopResponder(EuResponderProperties eu) {
    MatchingProperties m = eu.matching();
    RulePack pack = RulePack.classpath(m.rulePackOr("eu"));
    PayeeMatcher matcher =
        PayeeMatcher.builder()
            .config(m.toConfig(MatchConfig.epcRecommendations()))
            .rulePack(pack)
            .build();
    LOG.info("EU payee verification with rule pack {}", pack);
    return new EpcVopResponder(
        matcher,
        new LinkedHashSet<>(eu.identificationSchemes()),
        eu.characterAgreements().stream().map(Bic::parse).collect(Collectors.toSet()));
  }

  /**
   * The directory read from the EDS file named by {@code payeematch.responder.eu.directory.file},
   * unless the application has an {@link EpcDirectory} bean of its own. Startup fails if the file
   * cannot be read.
   */
  @Bean(destroyMethod = "close")
  @ConditionalOnMissingBean(EpcDirectory.class)
  @ConditionalOnProperty(prefix = "payeematch.responder.eu.directory", name = "file")
  public FileEpcDirectory payeeMatchEpcDirectory(EuResponderProperties eu) {
    EuResponderProperties.Directory d = eu.directory();
    EdsFileLoader.Format format =
        d.format() != null
            ? d.format()
            : EdsFileLoader.Format.of(d.file().getFileName().toString());
    FileEpcDirectory directory = new FileEpcDirectory(d.file(), format, d.checksumFile());
    LOG.info("EPC directory read from the EDS file: {} BICs", directory.size());
    if (!d.reload().isZero()) {
      directory.reloadEvery(d.reload());
    }
    return directory;
  }

  /** Checks requesters' certificates and BICs against the EPC Directory Service. */
  @Bean
  @ConditionalOnMissingBean
  public EpcClientCheck payeeMatchEpcClientCheck(
      EuResponderProperties eu, ObjectProvider<EpcDirectory> directories) {
    EpcDirectory directory = directories.getIfUnique();
    if (directory == null) {
      throw new IllegalStateException(
          "The EU responder needs one EpcDirectory bean over the local copy of the EPC Directory"
              + " Service, for example a StaticEpcDirectory");
    }
    if (!eu.requireQwac()) {
      LOG.warn("EU responder accepts PSD2 certificates without the qualified (QWAC) statements");
    }
    return new EpcClientCheck(directory, eu.requireQwac());
  }

  /** Writes an audit line per request, unless the UK endpoint already does. */
  @Bean
  @ConditionalOnMissingBean(LoggingResponderListener.class)
  @ConditionalOnBooleanProperty(name = "payeematch.responder.audit.log", matchIfMissing = true)
  public LoggingResponderListener payeeMatchEuAuditLog() {
    return new LoggingResponderListener();
  }

  /** The request pipeline and the threads its account lookups run on. */
  @Bean
  public EuResponder payeeMatchEuResponder(
      ResponderProperties properties,
      EuResponderProperties eu,
      EpcVopResponder responder,
      EpcClientCheck clientCheck,
      ObjectProvider<EuAccountDirectory> accounts,
      ObjectProvider<ResponderListener> listeners,
      Environment environment) {
    ResponderMode mode = properties.mode();
    if (mode == null) {
      throw new IllegalStateException(
          "Set payeematch.responder.mode to direct (the responder terminates mutual TLS) or proxy"
              + " (a gateway in front does and forwards the client certificate)");
    }
    if (mode == ResponderMode.DIRECT) {
      String clientAuth = environment.getProperty("server.ssl.client-auth", "");
      if (!clientAuth.toLowerCase(Locale.ROOT).equals("need")) {
        throw new IllegalStateException(
            "Direct mode needs mutual TLS: set server.ssl.client-auth=need with server SSL that"
                + " trusts the qualified trust service providers issuing PSD2 certificates");
      }
    } else if (eu.clientCertificateHeader() == null || eu.clientCertificateHeader().isBlank()) {
      throw new IllegalStateException(
          "Proxy mode needs payeematch.responder.eu.client-certificate-header: the header in which"
              + " the gateway forwards the requester's certificate");
    }
    EuAccountDirectory directory = accounts.getIfUnique();
    if (directory == null) {
      throw new IllegalStateException(
          "The EU responder needs one EuAccountDirectory bean that looks accounts up by IBAN");
    }
    if (properties.maxBodySize().toBytes() > Integer.MAX_VALUE - 1) {
      throw new IllegalStateException("payeematch.responder.max-body-size is too large");
    }
    Set<Bic> bics = new LinkedHashSet<>();
    for (String bic : eu.bics()) {
      bics.add(
          Bic.tryParse(bic)
              .orElseThrow(
                  () -> new IllegalStateException("payeematch.responder.eu.bics: invalid " + bic)));
    }
    if (bics.isEmpty()) {
      LOG.warn(
          "payeematch.responder.eu.bics is not set: requests addressed to any PSP are answered");
    }
    LookupPool pool = new LookupPool(properties.lookupThreads(), properties.lookupQueue());
    List<ResponderListener> all = listeners.orderedStream().toList();
    EuResponderEngine.Builder b =
        EuResponderEngine.builder(responder, directory, clientCheck)
            .ownBics(bics)
            .timestampWindow(eu.timestampMaxAge(), eu.timestampMaxAhead())
            .listeners(all)
            .lookupExecutor(pool.executor(), properties.lookupTimeout())
            .maxBodyBytes((int) properties.maxBodySize().toBytes());
    String key = properties.audit().identifierKey();
    if (key != null && !key.isBlank()) {
      try {
        b.pseudonymiser(new AccountPseudonymiser(Base64.getDecoder().decode(key.strip())));
      } catch (IllegalArgumentException e) {
        throw new IllegalStateException(
            "payeematch.responder.audit.identifier-key is not Base64 of at least 32 bytes");
      }
    }
    LOG.info(
        "EU payee verification responder on {} in {} mode",
        eu.path(),
        mode.name().toLowerCase(Locale.ROOT));
    return new EuResponder(
        b.build(), pool, mode == ResponderMode.PROXY ? eu.clientCertificateHeader().strip() : null);
  }

  /** The HTTP endpoint. */
  @Bean
  public RouterFunction<ServerResponse> payeeMatchEuResponderRoute(
      EuResponder responder, EuResponderProperties eu) {
    return new EuResponderEndpoint(responder.engine(), responder.certificateHeader())
        .route(eu.path());
  }

  /**
   * The EU engine with the lookup threads it owns, stopped with the application.
   *
   * @author Navjyot Joshi
   */
  public static final class EuResponder implements DisposableBean {
    private final EuResponderEngine engine;
    private final LookupPool pool;
    private final String certificateHeader;

    EuResponder(EuResponderEngine engine, LookupPool pool, String certificateHeader) {
      this.engine = engine;
      this.pool = pool;
      this.certificateHeader = certificateHeader;
    }

    /** The request pipeline. */
    public EuResponderEngine engine() {
      return engine;
    }

    @Override
    public void destroy() throws InterruptedException {
      pool.destroy();
    }

    String certificateHeader() {
      return certificateHeader;
    }

    LookupPool pool() {
      return pool;
    }
  }

  /** Records metrics when Micrometer is in use, unless the UK endpoint already does. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(MeterRegistry.class)
  static class EuMetricsConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = "payeeMatchMetrics")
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

  /** Reports the EU responder's state when Spring Boot health is in use. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(HealthIndicator.class)
  static class EuHealthConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = "payeeMatchEuResponderHealthIndicator")
    HealthIndicator payeeMatchEuResponderHealthIndicator(
        EuResponder responder, EuResponderProperties eu) {
      return () -> {
        LookupPool pool = responder.pool();
        Health.Builder h = pool.saturated() ? Health.outOfService() : Health.up();
        return h.withDetail("scheme", "EPC VOP")
            .withDetail("rulePack", eu.matching().rulePackOr("eu"))
            .withDetail("lookupsActive", pool.active())
            .withDetail("lookupsQueued", pool.queued())
            .build();
      };
    }
  }
}
