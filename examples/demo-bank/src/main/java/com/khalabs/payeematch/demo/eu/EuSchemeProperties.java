package com.khalabs.payeematch.demo.eu;

import java.net.URI;
import java.time.Duration;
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
 *     the PSPs allowed to send checks to it
 * @param bankCodes which PSP holds the IBANs of each country and bank code, such as {@code
 *     DE00000001: SBOXDEF0XXX}; the longest matching key wins
 * @param characterAgreements the BICs of PSPs Demo Bank has agreed with to exchange characters
 *     beyond basic Latin; names go to every other PSP converted to basic Latin. Empty by default
 * @param attemptTimeout time allowed for one attempt
 * @param deadline time allowed for the whole check, retries included; at most the scheme's 5
 *     seconds
 * @author Navjyot Joshi
 */
@ConfigurationProperties("demo.eu")
public record EuSchemeProperties(
    String requesterBic,
    List<Psp> directory,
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
   * One PSP as the EPC Directory Service lists it.
   *
   * @param bic its BIC
   * @param authorisations the PSD2 identifiers of its certificates, for PSPs that send checks
   * @param endpoint the full address of its VoP API, path included, as the EPC Directory Service
   *     lists it, for PSPs that answer checks
   * @param identificationSchemes the identification codes it checks besides names, such as LEI
   */
  public record Psp(
      String bic, List<String> authorisations, URI endpoint, List<String> identificationSchemes) {

    /** Copies the lists. */
    public Psp {
      authorisations = authorisations == null ? List.of() : List.copyOf(authorisations);
      identificationSchemes =
          identificationSchemes == null ? List.of() : List.copyOf(identificationSchemes);
    }
  }
}
