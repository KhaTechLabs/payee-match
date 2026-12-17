package com.khatechlabs.payeematch.responder.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.EpcVopResponder;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopAccountLookup;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.eds.FileEpcDirectory;
import com.khatechlabs.payeematch.responder.EpcClientCheck;
import com.khatechlabs.payeematch.responder.EuAccountDirectory;
import com.khatechlabs.payeematch.responder.Fixtures;
import com.khatechlabs.payeematch.responder.LoggingResponderListener;
import com.khatechlabs.payeematch.responder.UkAccountDirectory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
  static class AccountsOnly {
    @Bean
    EuAccountDirectory accounts() {
      return (iban, info) ->
          VopAccountLookup.found(RegisteredAccount.of("Jean Dupont", AccountType.PERSONAL));
    }
  }

  private static final String EDS_XML =
      "<schemeParticipants product=\"eds-vop-v1\" fileType=\"full\" fileDate=\"2026-03-04\""
          + " effectiveDateTime=\"2026-03-05T00:00:00Z\"><schemeParticipant>"
          + "<participantBic>BNPAFRPPXXX</participantBic><participantName>Bank</participantName>"
          + "<countryCode>FR</countryCode><nans><nan>PSDFR-ACPR-30004</nan></nans><scheme>"
          + "<code>VOP</code><roles><role><code>REQUES</code></role></roles>"
          + "<readinessDate>2025-01-01</readinessDate></scheme></schemeParticipant>"
          + "</schemeParticipants>";

  @Test
  void readsTheDirectoryFromAnEdsFile(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    Files.writeString(file, EDS_XML);
    runner
        .withUserConfiguration(AccountsOnly.class)
        .withPropertyValues(EU_ONLY)
        .withPropertyValues("payeematch.responder.eu.directory.file=" + file.toString())
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(FileEpcDirectory.class);
              EpcDirectory directory = context.getBean(EpcDirectory.class);
              assertThat(directory.hasAuthorisation("PSDFR-ACPR-30004")).isTrue();
              assertThat(directory.participant(Bic.parse("BNPAFRPPXXX"))).isPresent();
            });
  }

  @Test
  void doesNotStartOnABadEdsFile(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    Files.writeString(file, EDS_XML.replace("PSDFR-ACPR-30004", "bad"));
    runner
        .withUserConfiguration(AccountsOnly.class)
        .withPropertyValues(EU_ONLY)
        .withPropertyValues("payeematch.responder.eu.directory.file=" + file.toString())
        .run(context -> assertThat(failure(context.getStartupFailure())).contains("nan"));
  }

  @Test
  void aDirectoryBeanOfTheApplicationWinsOverTheFile(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    Files.writeString(file, EDS_XML);
    runner
        .withUserConfiguration(EuApplication.class)
        .withPropertyValues(EU_ONLY)
        .withPropertyValues("payeematch.responder.eu.directory.file=" + file.toString())
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(FileEpcDirectory.class);
            });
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
