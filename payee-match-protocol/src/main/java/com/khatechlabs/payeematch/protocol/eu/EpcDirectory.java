package com.khatechlabs.payeematch.protocol.eu;

import java.util.Optional;

/**
 * The PSP's local copy of the EPC Directory Service (EDS): which PSPs adhere to the VOP scheme,
 * their certificates' PSD2 identifiers, their API endpoints and the identification-code schemes
 * they support. Each PSP keeps its copy up to date from the EDS under its own arrangements; this
 * interface is how the library reads it.
 *
 * <p>A responding PSP uses it to check that a request's BIC and the authorisation number in the
 * requester's certificate belong together; a requesting PSP uses it to find the responding PSP's
 * endpoint. Implementations must be thread-safe and fast, because they are read on every request.
 *
 * @author Navjyot Joshi
 */
public interface EpcDirectory {

  /** The participant with this BIC; a BIC of 8 characters is the same as one ending in XXX. */
  Optional<VopParticipant> participant(Bic bic);

  /** Whether any participant lists this PSD2 identifier ({@code PSDDE-BAFIN-123456}). */
  boolean hasAuthorisation(String authorisation);
}
