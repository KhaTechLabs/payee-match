package com.khalabs.payeematch.protocol.eu;

import java.net.URI;
import java.util.Collections;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * A participant of the VOP scheme as listed in the EPC Directory Service (EDS).
 *
 * @param bic the participant's BIC
 * @param authorisations the PSD2 identifiers of the participant's certificates, as written in their
 *     organizationIdentifier ({@code PSDDE-BAFIN-123456}); a request from this BIC must come with a
 *     certificate carrying one of them. Compared without regard to case
 * @param endpoint the full address of the participant's VOP API, path included, as the EPC
 *     Directory Service stores it (for example {@code
 *     https://vop.example.com/vop/v1/payee-verifications}); used as given, if it answers requests
 * @param identificationSchemes the identification-code schemes it checks besides names ({@code
 *     LEI}, {@code BIC}, ISO codes such as {@code TXID}, or proprietary names); compared without
 *     regard to case
 * @author Navjyot Joshi
 */
public record VopParticipant(
    Bic bic,
    Set<String> authorisations,
    Optional<URI> endpoint,
    Set<String> identificationSchemes) {

  /** Validates and copies. */
  public VopParticipant {
    if (bic == null) {
      throw new IllegalArgumentException("bic must not be null");
    }
    authorisations = upper(authorisations);
    endpoint = endpoint == null ? Optional.empty() : endpoint;
    TreeSet<String> schemes = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    if (identificationSchemes != null) {
      schemes.addAll(identificationSchemes);
    }
    identificationSchemes = Collections.unmodifiableSet(schemes);
  }

  private static Set<String> upper(Set<String> values) {
    if (values == null) {
      return Set.of();
    }
    TreeSet<String> out = new TreeSet<>();
    for (String v : values) {
      out.add(v.toUpperCase(Locale.ROOT));
    }
    return Collections.unmodifiableSet(out);
  }

  /** Whether {@code authorisation} (as in a certificate) is one of this participant's. */
  public boolean hasAuthorisation(String authorisation) {
    return authorisation != null && authorisations.contains(authorisation.toUpperCase(Locale.ROOT));
  }
}
