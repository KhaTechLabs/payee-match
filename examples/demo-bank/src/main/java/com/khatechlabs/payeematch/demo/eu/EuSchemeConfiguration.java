package com.khatechlabs.payeematch.demo.eu;

import com.khatechlabs.payeematch.demo.payments.RequesterProperties;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.OptionPeriod;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopEndpoint;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopRole;
import com.khatechlabs.payeematch.protocol.eu.eds.EdsFileLoader;
import com.khatechlabs.payeematch.protocol.eu.eds.FileEpcDirectory;
import com.khatechlabs.payeematch.requester.EpcVopClient;
import com.khatechlabs.payeematch.requester.IbanBicResolver;
import com.khatechlabs.payeematch.security.tls.TlsContextBuilder;
import com.khatechlabs.payeematch.security.tls.TlsSetup;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Demo Bank in the EU Verification of Payee scheme, from {@link EuSchemeProperties}:
 *
 * <ul>
 *   <li>the {@link EpcDirectory}, Demo Bank's copy of the EPC Directory Service. The responder
 *       starter uses it to check who is asking (the BIC in the request must be listed with the PSD2
 *       identifier of the client certificate); the client uses it to find each PSP's endpoint;
 *   <li>the {@link EpcVopClient} that sends Demo Bank's checks over mutual TLS, finding the payee's
 *       PSP from the IBAN's bank code.
 * </ul>
 *
 * <p>A real PSP refreshes its copy of the EDS and builds a new directory when it changes. The
 * scheme has no tokens and no message signatures: mutual TLS with the bank's QWAC is all.
 *
 * @author Navjyot Joshi
 */
@Configuration(proxyBeanMethods = false)
public class EuSchemeConfiguration {

  /**
   * The local copy of the EPC Directory Service: read from the EDS file in {@code
   * demo.eu.directory-file} when that is set, otherwise built from {@code demo.eu.directory}.
   */
  @Bean
  public EpcDirectory epcDirectory(EuSchemeProperties properties) {
    if (properties.directoryFile() != null) {
      Path file = properties.directoryFile();
      FileEpcDirectory directory =
          new FileEpcDirectory(
              file,
              EdsFileLoader.Format.of(file.getFileName().toString()),
              properties.directoryChecksumFile());
      if (!properties.directoryReload().isZero()) {
        directory.reloadEvery(properties.directoryReload());
      }
      return directory;
    }
    List<VopParticipant> participants = new ArrayList<>();
    for (EuSchemeProperties.Psp psp : properties.directory()) {
      participants.add(participant(psp));
    }
    return StaticEpcDirectory.of(participants);
  }

  /** One PSP of the inline directory. */
  static VopParticipant participant(EuSchemeProperties.Psp psp) {
    VopParticipant simple =
        new VopParticipant(
            Bic.parse(psp.bic()),
            new LinkedHashSet<>(psp.authorisations()),
            Optional.ofNullable(psp.endpoint()),
            new LinkedHashSet<>(psp.identificationSchemes()));
    List<VopEndpoint> endpoints = new ArrayList<>(simple.endpoints());
    for (EuSchemeProperties.Endpoint e : psp.endpoints()) {
      endpoints.add(
          new VopEndpoint(
              e.uri(),
              e.environment(),
              e.apiVersion(),
              e.priority(),
              e.validFrom() == null ? Instant.MIN : e.validFrom(),
              Optional.ofNullable(e.validUntil()),
              e.accountHoldingBics().stream().map(Bic::parse).collect(Collectors.toSet())));
    }
    Map<String, OptionPeriod> options = new HashMap<>(simple.options());
    psp.options()
        .forEach(
            (code, o) ->
                options.put(
                    code, new OptionPeriod(o.readiness(), Optional.ofNullable(o.leaving()))));
    return new VopParticipant(
        simple.bic(),
        simple.authorisations(),
        endpoints,
        options,
        psp.roles().stream().map(VopRole::valueOf).collect(Collectors.toSet()),
        psp.accountHoldingBics().stream().map(Bic::parse).collect(Collectors.toSet()),
        Optional.ofNullable(psp.readiness()),
        Optional.ofNullable(psp.leaving()));
  }

  /** The client; closed when the application stops. */
  @Bean(destroyMethod = "close")
  public EpcVopClient epcVopClient(
      EuSchemeProperties properties, RequesterProperties requester, EpcDirectory directory)
      throws IOException, GeneralSecurityException {
    RequesterProperties.Transport t = requester.transport();
    TlsSetup tls =
        TlsContextBuilder.create().pem(t.certificate(), t.privateKey()).trustPem(t.trust()).build();
    HttpClient http =
        HttpClient.newBuilder()
            .sslContext(tls.context())
            .sslParameters(tls.parameters())
            .connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    Map<String, Bic> bankCodes = new HashMap<>();
    properties.bankCodes().forEach((prefix, bic) -> bankCodes.put(prefix, Bic.parse(bic)));
    return EpcVopClient.builder(http, directory, Bic.parse(properties.requesterBic()))
        .bicResolver(IbanBicResolver.byPrefix(bankCodes))
        .characterAgreements(properties.characterAgreements().stream().map(Bic::parse).toList())
        .attemptTimeout(properties.attemptTimeout())
        .deadline(properties.deadline())
        .build();
  }
}
