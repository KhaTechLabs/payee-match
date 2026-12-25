package com.khatechlabs.payeematch.responder.autoconfigure;

import com.khatechlabs.payeematch.protocol.eu.eds.EdsFileLoader;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * EU Verification of Payee responder settings under {@code payeematch.responder.eu}. The EU
 * endpoint shares {@code payeematch.responder.mode}, the lookup settings and the audit settings
 * with the UK endpoint; it has no message signing, because the EPC scheme relies on mutual TLS with
 * eIDAS certificates alone.
 *
 * @param enabled whether to expose the EU endpoint; default false
 * @param path path of the endpoint; the specification's {@code /vop/v1/payee-verifications} by
 *     default
 * @param bics the BICs this PSP answers for; a request addressed to another is refused. Strongly
 *     recommended
 * @param identificationSchemes identification-code schemes this PSP checks besides names, as
 *     registered in the EPC Directory Service ({@code LEI}, {@code BIC}, {@code TXID}...); empty
 *     for names only
 * @param characterAgreements the BICs of the PSPs this PSP has agreed with to exchange characters
 *     beyond the basic Latin set (API specification 3.1). Empty by default: a request from any
 *     other BIC with such characters is refused, and close-match names are sent in basic Latin
 * @param requireQwac whether the requester's certificate must carry the qualified statements of a
 *     website authentication certificate; default true
 * @param timestampMaxAge how far in the past a request timestamp may be; default 60 seconds
 * @param timestampMaxAhead how far in the future a request timestamp may be; default 10 seconds
 * @param clientCertificateHeader in {@code proxy} mode, the header in which the gateway forwards
 *     the requester's certificate: URL-encoded PEM (as nginx's {@code $ssl_client_escaped_cert}) or
 *     Base64 DER. Required in proxy mode
 * @param directory the local copy of the EPC Directory Service, when it is an EDS file on disk;
 *     ignored if the application declares its own {@code EpcDirectory} bean
 * @param matching matching settings for EU names; unset ones follow {@code
 *     MatchConfig.epcRecommendations()} and the {@code eu} rule pack
 *
 * @author Navjyot Joshi
 */
@ConfigurationProperties("payeematch.responder.eu")
public record EuResponderProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue("/vop/v1/payee-verifications") String path,
    List<String> bics,
    List<String> identificationSchemes,
    List<String> characterAgreements,
    @DefaultValue("true") boolean requireQwac,
    @DefaultValue("60s") Duration timestampMaxAge,
    @DefaultValue("10s") Duration timestampMaxAhead,
    String clientCertificateHeader,
    @DefaultValue Directory directory,
    @DefaultValue MatchingProperties matching) {

  /** Copies the lists. */
  public EuResponderProperties {
    bics = bics == null ? List.of() : List.copyOf(bics);
    characterAgreements =
        characterAgreements == null ? List.of() : List.copyOf(characterAgreements);
    identificationSchemes =
        identificationSchemes == null ? List.of() : List.copyOf(identificationSchemes);
  }

  /**
   * The EDS file the directory is read from ({@code payeematch.responder.eu.directory}).
   *
   * @param file the unpacked EDS file for VOP ({@code EDS-VOP-V1-F-<date>.xml}, {@code .json} or
   *     {@code .csv}); when set, the starter reads it at startup and refuses to start if it breaks
   *     a rule of the EPC schema
   * @param format {@code XML}, {@code JSON} or {@code CSV}; taken from the file extension when not
   *     set
   * @param checksumFile the {@code sha256sum.txt} that came with the file; when set, the file must
   *     match it on every read
   * @param reload how often to look for a newer file at the same path; off by default. A new file
   *     that cannot be read is logged and the last good directory stays in use
   */
  public record Directory(
      Path file,
      EdsFileLoader.Format format,
      Path checksumFile,
      @DefaultValue("0s") Duration reload) {}
}
