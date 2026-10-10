package com.khalabs.payeematch.responder;

import com.khalabs.payeematch.protocol.eu.Bic;
import com.khalabs.payeematch.protocol.eu.EpcDirectory;
import com.khalabs.payeematch.protocol.eu.VopErrorCode;
import com.khalabs.payeematch.protocol.eu.VopException;
import com.khalabs.payeematch.protocol.eu.VopParticipant;
import com.khalabs.payeematch.security.eidas.Psd2Certificate;
import java.security.cert.X509Certificate;
import java.util.Optional;

/**
 * The authorisation check the EPC Verification Of Payee API asks of a responding PSP: the requester
 * authenticated with a PSD2 certificate over mutual TLS, and the combination of the BIC in the
 * request ({@code requestingAgent}) and the authorisation number (NAN) in that certificate must be
 * listed in the EPC Directory Service.
 *
 * <table>
 *   <caption>Outcome</caption>
 *   <tr><th>Situation</th><th>Error</th></tr>
 *   <tr><td>No client certificate, or none with a PSD2 identifier</td><td>401 CLIENT_INVALID</td></tr>
 *   <tr><td>Neither the BIC nor the certificate's identifier is in the directory</td>
 *       <td>401 CLIENT_INVALID</td></tr>
 *   <tr><td>The BIC is listed with other identifiers, or the identifier belongs to another BIC</td>
 *       <td>401 CLIENT_INCONSISTENT</td></tr>
 *   <tr><td>The BIC is listed with the certificate's identifier</td><td>allowed</td></tr>
 * </table>
 *
 * <p>Whether the certificate is trusted, valid and not revoked is decided before this, by the TLS
 * trust configuration (qualified trust service providers on the EU trusted lists). With {@code
 * requireQwac} the certificate must also declare itself a qualified certificate for website
 * authentication. Thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class EpcClientCheck {

  private final EpcDirectory directory;
  private final boolean requireQwac;

  /**
   * Creates a check.
   *
   * @param directory the local copy of the EPC Directory Service
   * @param requireQwac whether the certificate must carry the qualified statements of a QWAC
   */
  public EpcClientCheck(EpcDirectory directory, boolean requireQwac) {
    if (directory == null) {
      throw new IllegalArgumentException("directory must not be null");
    }
    this.directory = directory;
    this.requireQwac = requireQwac;
  }

  /**
   * Checks the requester and returns its directory entry.
   *
   * @param clientCertificate the certificate the requester authenticated with over TLS
   * @param requestingAgent the BIC in the request
   * @throws VopException with {@link VopErrorCode#CLIENT_INVALID} or {@link
   *     VopErrorCode#CLIENT_INCONSISTENT}
   */
  public VopParticipant check(Optional<X509Certificate> clientCertificate, Bic requestingAgent) {
    if (clientCertificate.isEmpty()) {
      throw invalid("No client certificate");
    }
    Psd2Certificate psd2 =
        Psd2Certificate.from(clientCertificate.get())
            .orElseThrow(() -> invalid("Client certificate carries no PSD2 identifier"));
    if (requireQwac && !psd2.isQwac()) {
      throw invalid("Client certificate is not a qualified website authentication certificate");
    }
    String authorisation = psd2.identifier().toString();
    Optional<VopParticipant> participant = directory.participant(requestingAgent);
    if (participant.isPresent() && participant.get().hasAuthorisation(authorisation)) {
      return participant.get();
    }
    if (participant.isPresent() || directory.hasAuthorisation(authorisation)) {
      throw new VopException(
          VopErrorCode.CLIENT_INCONSISTENT,
          "Certificate authorisation number and requesting BIC do not belong together",
          "/requestingAgent/financialInstitutionId/bicfi");
    }
    throw invalid("Requesting PSP is not a participant of the scheme");
  }

  private static VopException invalid(String detail) {
    return new VopException(VopErrorCode.CLIENT_INVALID, detail, null);
  }
}
