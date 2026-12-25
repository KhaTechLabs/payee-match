package com.khatechlabs.payeematch.protocol.eu.eds;

import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The content of an EDS file for the VOP scheme.
 *
 * @param fileDate the date of the file; empty for a CSV file, which does not carry it
 * @param effectiveDateTime when the content takes effect; empty for a CSV file
 * @param participants the participants, in file order
 *
 * @author Navjyot Joshi
 */
public record EdsFile(
    Optional<LocalDate> fileDate,
    Optional<Instant> effectiveDateTime,
    List<VopParticipant> participants) {

  /** Copies. */
  public EdsFile {
    fileDate = fileDate == null ? Optional.empty() : fileDate;
    effectiveDateTime = effectiveDateTime == null ? Optional.empty() : effectiveDateTime;
    participants = List.copyOf(participants);
  }

  /**
   * The directory of the participants, for the responder and the requester.
   *
   * @throws EdsFormatException if two participants answer for the same BIC
   */
  public StaticEpcDirectory directory() {
    try {
      return StaticEpcDirectory.of(participants);
    } catch (IllegalArgumentException e) {
      throw new EdsFormatException("The file lists one BIC under more than one participant", e);
    }
  }
}
