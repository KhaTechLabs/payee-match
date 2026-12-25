package com.khatechlabs.payeematch.responder.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.MatchOutcome;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.SchemeCodec;
import com.khatechlabs.payeematch.responder.Fixtures;
import com.khatechlabs.payeematch.responder.ResponderEngine;
import com.khatechlabs.payeematch.responder.ResponderMode;
import com.khatechlabs.payeematch.responder.SignerCheck;
import com.khatechlabs.payeematch.responder.UkAccountDirectory;
import com.khatechlabs.payeematch.responder.WireCodec;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.PublicKeyResolver;
import com.khatechlabs.payeematch.security.jws.ReplayCache;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;

/**
 * Tests the UK responder auto-configuration of the Spring Boot starter.
 *
 * @author Navjyot Joshi
 */
class AutoConfigurationTest {

  /** The beans every application supplies. */
  @Configuration(proxyBeanMethods = false)
  static class Application {
    @Bean
    UkAccountDirectory directory() {
      return Fixtures::lookup;
    }

    @Bean
    Fixtures.TestCodec codec() {
      return new Fixtures.TestCodec();
    }
  }

  private final WebApplicationContextRunner runner =
      new WebApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(PayeeMatchResponderAutoConfiguration.class))
          .withUserConfiguration(Application.class);

  private static String failure(Throwable startup) {
    StringBuilder sb = new StringBuilder();
    for (Throwable t = startup; t != null; t = t.getCause()) {
      sb.append(t.getMessage()).append('\n');
    }
    return sb.toString();
  }

  @Test
  void proxyModeWithoutSigningStarts() {
    runner
        .withPropertyValues(
            "payeematch.responder.mode=proxy", "payeematch.responder.signing.enabled=false")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(ResponderEngine.class);
              assertThat(context).hasSingleBean(PayeeMatcher.class);
              assertThat(context).hasSingleBean(WireCodec.class);
              assertThat(context).hasBean("payeeMatchResponderRoute");
              assertThat(context).doesNotHaveBean(ReplayCache.class);
              assertThat(context.getBean(ResponderEngine.class).mode())
                  .isEqualTo(ResponderMode.PROXY);
              HealthIndicator health =
                  context.getBean("payeeMatchResponderHealthIndicator", HealthIndicator.class);
              assertThat(health.health().getStatus()).isEqualTo(Status.UP);
              assertThat(health.health().getDetails())
                  .containsEntry("mode", "proxy")
                  .containsEntry("rulePack", "uk");
            });
  }

  @Test
  void modeMustBeChosen() {
    runner
        .withPropertyValues("payeematch.responder.signing.enabled=false")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("Set payeematch.responder.mode"));
  }

  @Test
  void directoryIsRequired() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(PayeeMatchResponderAutoConfiguration.class))
        .withBean(Fixtures.TestCodec.class)
        .withPropertyValues(
            "payeematch.responder.mode=proxy", "payeematch.responder.signing.enabled=false")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("needs one UkAccountDirectory bean"));
  }

  @Test
  void codecIsRequired() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(PayeeMatchResponderAutoConfiguration.class))
        .withBean(UkAccountDirectory.class, () -> Fixtures::lookup)
        .withPropertyValues(
            "payeematch.responder.mode=proxy", "payeematch.responder.signing.enabled=false")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("needs one SchemeCodec bean"));
  }

  /** A codec whose message classes cannot be read from its declaration. */
  static final class GenericCodec<Q, S> implements SchemeCodec<Q, S> {
    @Override
    public PayeeCheckRequest decodeRequest(Q message) {
      throw new UnsupportedOperationException();
    }

    @Override
    public S encodeResponse(PayeeCheckResponse response) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Q encodeRequest(PayeeCheckRequest request) {
      throw new UnsupportedOperationException();
    }

    @Override
    public PayeeCheckResponse decodeResponse(S message) {
      throw new UnsupportedOperationException();
    }
  }

  @Test
  void codecWithUnknownMessageClassIsExplained() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(PayeeMatchResponderAutoConfiguration.class))
        .withBean(UkAccountDirectory.class, () -> Fixtures::lookup)
        .withBean(GenericCodec.class, GenericCodec::new)
        .withPropertyValues(
            "payeematch.responder.mode=proxy", "payeematch.responder.signing.enabled=false")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("Cannot tell the request message class"));
  }

  @Test
  void signingNeedsAKeyResolver() {
    runner
        .withPropertyValues("payeematch.responder.mode=proxy")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("needs a PublicKeyResolver bean"));
  }

  @Test
  void signingNeedsAKey() {
    runner
        .withBean(PublicKeyResolver.class, () -> kid -> Optional.empty())
        .withPropertyValues("payeematch.responder.mode=proxy")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("payeematch.responder.signing.kid"));
  }

  @Test
  void signingKeyIsReadFromPem(@TempDir Path dir) throws Exception {
    KeyPair keys = Fixtures.ecKeys();
    Path pem = Files.writeString(dir.resolve("jws.pem"), Fixtures.pemKey(keys));
    runner
        .withBean(PublicKeyResolver.class, () -> kid -> Optional.empty())
        .withBean(SignerCheck.class, () -> SignerCheck.keyOwner(kid -> Optional.empty()))
        .withPropertyValues(
            "payeematch.responder.mode=proxy",
            "payeematch.responder.signing.kid=resp-1",
            "payeematch.responder.signing.algorithm=ES256",
            "payeematch.responder.signing.private-key=" + pem.toUri())
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(ReplayCache.class);
              MessageSigning signing = context.getBean(MessageSigning.class);
              assertThat(signing.sign("{}".getBytes(StandardCharsets.UTF_8))).isPresent();
            });
  }

  @Test
  void signingNeedsASignerCheckOrAnExplicitOptOut(@TempDir Path dir) throws Exception {
    Path pem = Files.writeString(dir.resolve("jws.pem"), Fixtures.pemKey(Fixtures.ecKeys()));
    WebApplicationContextRunner signed =
        runner
            .withBean(PublicKeyResolver.class, () -> kid -> Optional.empty())
            .withPropertyValues(
                "payeematch.responder.mode=proxy",
                "payeematch.responder.signing.kid=resp-1",
                "payeematch.responder.signing.algorithm=ES256",
                "payeematch.responder.signing.private-key=" + pem.toUri());
    signed.run(
        context ->
            assertThat(failure(context.getStartupFailure()))
                .contains("needs a SignerCheck bean")
                .contains("payeematch.responder.signing.any-signer=true"));
    signed
        .withPropertyValues("payeematch.responder.signing.any-signer=true")
        .run(context -> assertThat(context).hasNotFailed());
  }

  @Test
  void unreadableSigningKeyFailsStartup(@TempDir Path dir) throws Exception {
    Path pem = Files.writeString(dir.resolve("jws.pem"), "not a key");
    runner
        .withBean(PublicKeyResolver.class, () -> kid -> Optional.empty())
        .withPropertyValues(
            "payeematch.responder.mode=proxy",
            "payeematch.responder.signing.kid=resp-1",
            "payeematch.responder.signing.private-key=" + pem.toUri())
        .run(context -> assertThat(context).hasFailed());
  }

  @Test
  void directModeNeedsMutualTls() {
    runner
        .withPropertyValues(
            "payeematch.responder.mode=direct", "payeematch.responder.signing.enabled=false")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("server.ssl.client-auth=need"));
  }

  @Test
  void directModeNeedsATokenVerifier() {
    runner
        .withPropertyValues(
            "payeematch.responder.mode=direct",
            "payeematch.responder.signing.enabled=false",
            "server.ssl.client-auth=need")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("needs an AccessTokenVerifier bean"));
  }

  @Test
  void matchingPropertiesApplyOverDefaults() {
    MatchConfig config =
        new MatchingProperties(
                "uk",
                0.95,
                null,
                false,
                true,
                MatchOutcome.MATCH,
                MatchOutcome.CLOSE_MATCH,
                true,
                true,
                true,
                true,
                true,
                new MatchingProperties.Disclosure(false, null))
            .toConfig();
    MatchConfig defaults = MatchConfig.defaults();
    assertThat(config.surnameAloneIsCloseMatch()).isTrue();
    assertThat(config.secondSurnameOmittedIsCloseMatch()).isTrue();
    assertThat(config.sepaConversionEquivalent()).isTrue();
    assertThat(config.phoneticMatch()).isTrue();
    assertThat(config.abbreviationIsCloseMatch()).isTrue();
    assertThat(config.matchThreshold()).isEqualTo(0.95);
    assertThat(config.closeMatchThreshold()).isEqualTo(defaults.closeMatchThreshold());
    assertThat(config.singleJointHolderCanMatch()).isFalse();
    assertThat(config.tradingNameCanMatch()).isTrue();
    assertThat(config.legalFormMismatch()).isEqualTo(MatchOutcome.MATCH);
    assertThat(config.unmatchedBusinessWords()).isEqualTo(MatchOutcome.CLOSE_MATCH);
    assertThat(config.disclosurePolicy().personalCloseMatch()).isFalse();
    assertThat(config.disclosurePolicy().businessCloseMatch()).isTrue();

    MatchConfig untouched =
        new MatchingProperties(
                "uk",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                new MatchingProperties.Disclosure(null, null))
            .toConfig();
    assertThat(untouched).isEqualTo(defaults);
  }

  @Test
  void matchingPropertiesAreBound() {
    runner
        .withPropertyValues(
            "payeematch.responder.mode=proxy",
            "payeematch.responder.signing.enabled=false",
            "payeematch.matching.close-match-threshold=0.8",
            "payeematch.matching.disclosure.business=false")
        .run(
            context -> {
              MatchingProperties p = context.getBean(MatchingProperties.class);
              assertThat(p.toConfig().closeMatchThreshold()).isEqualTo(0.8);
              assertThat(p.toConfig().disclosurePolicy().businessCloseMatch()).isFalse();
            });
  }

  @Test
  void applicationBeansWin() {
    PayeeMatcher own = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();
    runner
        .withBean(PayeeMatcher.class, () -> own)
        .withPropertyValues(
            "payeematch.responder.mode=proxy", "payeematch.responder.signing.enabled=false")
        .run(context -> assertThat(context.getBean(PayeeMatcher.class)).isSameAs(own));
  }

  @Test
  void canBeSwitchedOff() {
    runner
        .withPropertyValues("payeematch.responder.enabled=false")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(ResponderEngine.class);
            });
  }

  @Test
  void notActiveOutsideServletApplications() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(PayeeMatchResponderAutoConfiguration.class))
        .withUserConfiguration(Application.class)
        .run(context -> assertThat(context).doesNotHaveBean(RouterFunction.class));
  }

  @Test
  void badAuditKeyFailsStartup() {
    runner
        .withPropertyValues(
            "payeematch.responder.mode=proxy",
            "payeematch.responder.signing.enabled=false",
            "payeematch.responder.audit.identifier-key=***")
        .run(context -> assertThat(failure(context.getStartupFailure())).contains("is not Base64"));
  }

  @Test
  void auditKeyIsNotPrinted() {
    ResponderProperties.Audit audit = new ResponderProperties.Audit(true, "c2VjcmV0");
    assertThat(audit.toString()).doesNotContain("c2VjcmV0");
  }
}
