package com.khalabs.payeematch.responder.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import com.khalabs.payeematch.core.AccountType;
import com.khalabs.payeematch.protocol.RegisteredAccount;
import com.khalabs.payeematch.protocol.eu.Bic;
import com.khalabs.payeematch.protocol.eu.EpcDirectory;
import com.khalabs.payeematch.protocol.eu.EpcVopResponder;
import com.khalabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khalabs.payeematch.protocol.eu.VopAccountLookup;
import com.khalabs.payeematch.protocol.eu.VopParticipant;
import com.khalabs.payeematch.responder.EpcClientCheck;
import com.khalabs.payeematch.responder.EuAccountDirectory;
import com.khalabs.payeematch.responder.Fixtures;
import com.khalabs.payeematch.responder.LoggingResponderListener;
import com.khalabs.payeematch.responder.UkAccountDirectory;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Startup of the EU responder: what it needs, and how it sits beside the UK one.
 *
 * @author Navjyot Joshi
 */
class EuAutoConfigurationTest {

  /** The beans an EU institution supplies. */
  @Configuration(proxyBeanMethods = false)
  static class EuApplication {
    @Bean
    EuAccountDirectory accounts() {
      return (iban, info) ->
          VopAccountLookup.found(RegisteredAccount.of("Jean Dupont", AccountType.PERSONAL));
    }

    @Bean
    EpcDirectory directory() {
      return StaticEpcDirectory.of(
          List.of(
              new VopParticipant(
                  new Bic("BNPAFRPP"), Set.of("PSDFR-ACPR-30004"), Optional.empty(), Set.of())));
    }
  }

  /** The beans a UK institution supplies. */
  @Configuration(proxyBeanMethods = false)
  static class UkApplication {
    @Bean
    UkAccountDirectory ukDirectory() {
      return Fixtures::lookup;
    }

    @Bean
    Fixtures.TestCodec codec() {
      return new Fixtures.TestCodec();
    }
  }

  private final WebApplicationContextRunner runner =
      new WebApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  PayeeMatchResponderAutoConfiguration.class,
                  PayeeMatchEuResponderAutoConfiguration.class));

  private static final String[] EU_ONLY = {
    "payeematch.responder.enabled=false",
    "payeematch.responder.eu.enabled=true",
    "payeematch.responder.mode=proxy",
    "payeematch.responder.eu.client-certificate-header=x-client-cert",
    "payeematch.responder.eu.bics=COBADEFFXXX"
  };

  @Test
  void isOffUnlessEnabled() {
    runner
        .withUserConfiguration(EuApplication.class)
        .withPropertyValues("payeematch.responder.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean(EpcVopResponder.class));
  }

  @Test
  void startsAloneWithItsDirectories() {
    runner
        .withUserConfiguration(EuApplication.class)
        .withPropertyValues(EU_ONLY)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(EpcVopResponder.class);
              assertThat(context).hasSingleBean(EpcClientCheck.class);
              assertThat(context).hasSingleBean(LoggingResponderListener.class);
              assertThat(context)
                  .hasSingleBean(PayeeMatchEuResponderAutoConfiguration.EuResponder.class);
            });
  }

  @Test
  void runsBesideTheUkEndpointWithOneAuditLog() {
    runner
        .withUserConfiguration(EuApplication.class, UkApplication.class)
        .withPropertyValues(
            "payeematch.responder.eu.enabled=true",
            "payeematch.responder.mode=proxy",
            "payeematch.responder.signing.enabled=false",
            "payeematch.responder.eu.client-certificate-header=x-client-cert")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(LoggingResponderListener.class);
              assertThat(context).hasSingleBean(EpcVopResponder.class);
            });
  }

  @Test
  void needsItsDirectories() {
    runner
        .withPropertyValues(EU_ONLY)
        .run(
            context ->
                assertThat(failure(context.getStartupFailure())).contains("EpcDirectory bean"));
    runner
        .withUserConfiguration(DirectoryOnly.class)
        .withPropertyValues(EU_ONLY)
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("EuAccountDirectory bean"));
  }

  @Configuration(proxyBeanMethods = false)
  static class DirectoryOnly {
    @Bean
    EpcDirectory directory() {
      return StaticEpcDirectory.of(List.of());
    }
  }

  @Test
  void refusesAnInsecureOrIncompleteSetup() {
    runner
        .withUserConfiguration(EuApplication.class)
        .withPropertyValues(
            "payeematch.responder.enabled=false",
            "payeematch.responder.eu.enabled=true",
            "payeematch.responder.mode=proxy")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("client-certificate-header"));
    runner
        .withUserConfiguration(EuApplication.class)
        .withPropertyValues(
            "payeematch.responder.enabled=false",
            "payeematch.responder.eu.enabled=true",
            "payeematch.responder.mode=direct")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure()))
                    .contains("server.ssl.client-auth=need"));
    runner
        .withUserConfiguration(EuApplication.class)
        .withPropertyValues(EU_ONLY)
        .withPropertyValues("payeematch.responder.eu.bics=NOT-A-BIC")
        .run(context -> assertThat(failure(context.getStartupFailure())).contains("NOT-A-BIC"));
    runner
        .withUserConfiguration(EuApplication.class)
        .withPropertyValues(EU_ONLY)
        .withPropertyValues("payeematch.responder.eu.matching.disclosure.personal=false")
        .run(
            context ->
                assertThat(failure(context.getStartupFailure())).contains("disclosure policy"));
  }

  private static String failure(Throwable startup) {
    StringBuilder sb = new StringBuilder();
    for (Throwable t = startup; t != null; t = t.getCause()) {
      sb.append(t.getMessage()).append('\n');
    }
    return sb.toString();
  }
}
