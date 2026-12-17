package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.uk.SortCode;
import java.util.Optional;

/**
 * Finds the institution that answers checks for a sort code.
 *
 * <p>Institutions usually build this from the scheme's participant directory, refreshed on a
 * schedule. Wrap a slow or remote directory in a {@link CachingParticipantDirectory}. To send every
 * check to one aggregator or gateway, use {@link #fixed(Participant)}.
 *
 * <p>Implementations must be thread-safe. They may throw a runtime exception when the directory
 * cannot be reached; the check then ends as "not possible".
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface ParticipantDirectory {

  /** The institution serving {@code sortCode}, or empty if no participant serves it. */
  Optional<Participant> find(SortCode sortCode);

  /** Sends every check to {@code participant}, for example an aggregator. */
  static ParticipantDirectory fixed(Participant participant) {
    if (participant == null) {
      throw new IllegalArgumentException("participant must not be null");
    }
    Optional<Participant> answer = Optional.of(participant);
    return sortCode -> answer;
  }
}
