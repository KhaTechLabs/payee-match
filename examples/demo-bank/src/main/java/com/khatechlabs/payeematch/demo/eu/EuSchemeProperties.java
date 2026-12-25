package com.khatechlabs.payeematch.demo.eu;

import com.khatechlabs.payeematch.protocol.eu.EdsEnvironment;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Demo Bank's place in the EU Verification of Payee scheme. The mutual TLS files are shared with
 * the UK requester ({@code demo.requester.transport}); in the scheme they are the bank's eIDAS
 * QWAC.
 *
 * @param requesterBic the BIC Demo Bank sends checks as; it must be listed in the EPC Directory
 *     Service with the PSD2 identifier of the transport certificate
 * @param directory Demo Bank's copy of the EPC Directory Service: the PSPs it sends checks to, and
 *     the PSPs allowed to send checks to it. Ignored when {@code directoryFile} is set
 * @param directoryFile an unpacked EDS file for VOP ({@code EDS-VOP-V1-F-<date>.xml}, {@code .json}
 *     or {@code .csv}) to read the directory from instead of {@code directory}; Demo Bank does not
 *     start if the file breaks a rule of the EPC schema
 * @param directoryChecksumFile the {@code sha256sum.txt} that came with the file; when set, the
 *     file must match it on every read
 * @param directoryReload how often to look for a newer file at the same path; off by default
 * @param bankCodes which PSP holds the IBANs of each country and bank code, such as {@code
 *     DE00000001: SBOXDEF0XXX}; the longest matching key wins
 * @param characterAgreements the BICs of PSPs Demo Bank has agreed with to exchange characters
 *     beyond basic Latin; names go to every other PSP converted to basic Latin. Empty by default
 * @param attemptTimeout time allowed for one attempt
 * @param deadline time allowed for the whole check, retries included; at most the scheme's 5
 *     seconds
 *
 * @author Navjyot Joshi
 */
@ConfigurationProperties("demo.eu")
public record EuSchemeProperties(
    String requesterBic,
    List<Psp> directory,
    Path directoryFile,
    Path directoryChecksumFile,
    @DefaultValue("0s") Duration directoryReload,
    Map<String, String> bankCodes,
    List<String> characterAgreements,
    @DefaultValue("3s") Duration attemptTimeout,
    @DefaultValue("5s") Duration deadline) {

  /** Copies the collections. */
  public EuSchemeProperties {
    directory = directory == null ? List.of() : List.copyOf(directory);
    bankCodes = bankCodes == null ? Map.of() : Map.copyOf(bankCodes);
    characterAgreements =
        characterAgreements == null ? List.of() : List.copyOf(characterAgreements);
  }

  /**
   * One PSP as the EPC Directory Service lists it. Only {@code bic} is required; the short form
   * ({@code endpoint}, {@code authorisations}, {@code identificationSchemes}) is a live address and
   * options in force at all times, and the rest gives what the EDS file gives.
   *
   * @param bic its BIC (the EDS {@code participantBic})
   * @param authorisations the PSD2 identifiers of its certificates (the EDS {@code nans}), for PSPs
   *     that send checks
   * @param endpoint the full address of its VoP API, path included, as the EPC Directory Service
   *     lists it, for PSPs that answer checks; a live address of the current version. Use {@code
   *     endpoints} for more
   * @param identificationSchemes the identification codes it checks besides names, such as LEI; in
   *     force at all times. Use {@code options} for dates
   * @param roles {@code REQUES} and {@code RESPON}; none means both
   * @param readiness the first day it takes part in the scheme
   * @param leaving the last day it takes part in the scheme
   * @param accountHoldingBics the BICs it answers for besides its own, for a routing and validation
   *     mechanism
   * @param options scheme options by code ({@code VERLEI}, {@code VERBIC}, {@code VCTXID}...) with
   *     their days, in addition to {@code identificationSchemes}
   * @param endpoints addresses with environment, version, priority and validity, in addition to
   *     {@code endpoint}
   */
  public record Psp(
      String bic,
      List<String> authorisations,
      URI endpoint,
      List<String> identificationSchemes,
      List<String> roles,
      LocalDate readiness,
      LocalDate leaving,
      List<String> accountHoldingBics,
      Map<String, Option> options,
      List<Endpoint> endpoints) {

    /** Copies the collections. */
    public Psp {
      authorisations = authorisations == null ? List.of() : List.copyOf(authorisations);
      identificationSchemes =
          identificationSchemes == null ? List.of() : List.copyOf(identificationSchemes);
      roles = roles == null ? List.of() : List.copyOf(roles);
      accountHoldingBics = accountHoldingBics == null ? List.of() : List.copyOf(accountHoldingBics);
      options = options == null ? Map.of() : Map.copyOf(options);
      endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
    }
  }

  /**
   * When a scheme option is in force.
   *
   * @param readiness the first day
   * @param leaving the last day, if it is to be removed
   */
  public record Option(LocalDate readiness, LocalDate leaving) {}

  /**
   * One API address.
   *
   * @param uri the full address, path included
   * @param environment {@code LIVE} (the default) or {@code TEST}
   * @param apiVersion the API version it serves; 1 by default
   * @param priority 1 for the primary address (the default), 2 and up for backups
   * @param validFrom when the record starts to be valid; always by default
   * @param validUntil when it stops, if it does
   * @param accountHoldingBics the BICs it answers for; none means all of the PSP's BICs
   */
  public record Endpoint(
      URI uri,
      @DefaultValue("LIVE") EdsEnvironment environment,
      @DefaultValue("1") int apiVersion,
      @DefaultValue("1") int priority,
      Instant validFrom,
      Instant validUntil,
      List<String> accountHoldingBics) {

    /** Copies the list. */
    public Endpoint {
      accountHoldingBics = accountHoldingBics == null ? List.of() : List.copyOf(accountHoldingBics);
    }
  }
}
