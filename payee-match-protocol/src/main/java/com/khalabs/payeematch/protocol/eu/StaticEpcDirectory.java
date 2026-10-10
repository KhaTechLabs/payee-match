package com.khalabs.payeematch.protocol.eu;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * An {@link EpcDirectory} held in memory, built from a list of participants. Immutable; to apply a
 * new copy of the EDS, build a new instance and swap it in (for example behind an {@code
 * AtomicReference}).
 *
 * @author Navjyot Joshi
 */
public final class StaticEpcDirectory implements EpcDirectory {

  private final Map<String, VopParticipant> byBic;
  private final Set<String> authorisations;

  private StaticEpcDirectory(Map<String, VopParticipant> byBic, Set<String> authorisations) {
    this.byBic = byBic;
    this.authorisations = authorisations;
  }

  /**
   * A directory of the given participants.
   *
   * @throws IllegalArgumentException if two participants have the same BIC
   */
  public static StaticEpcDirectory of(Collection<VopParticipant> participants) {
    Map<String, VopParticipant> byBic = new HashMap<>();
    Set<String> authorisations = new HashSet<>();
    for (VopParticipant p : participants) {
      if (byBic.put(p.bic().bic11(), p) != null) {
        throw new IllegalArgumentException("Two participants with BIC " + p.bic());
      }
      authorisations.addAll(p.authorisations());
    }
    return new StaticEpcDirectory(Map.copyOf(byBic), Set.copyOf(authorisations));
  }

  @Override
  public Optional<VopParticipant> participant(Bic bic) {
    return Optional.ofNullable(byBic.get(bic.bic11()));
  }

  @Override
  public boolean hasAuthorisation(String authorisation) {
    return authorisation != null && authorisations.contains(authorisation.toUpperCase(Locale.ROOT));
  }

  /** Number of participants. */
  public int size() {
    return byBic.size();
  }
}
