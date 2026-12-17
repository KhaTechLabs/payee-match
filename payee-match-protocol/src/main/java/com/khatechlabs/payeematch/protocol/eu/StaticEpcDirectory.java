package com.khatechlabs.payeematch.protocol.eu;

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
   * A directory of the given participants. A participant is found by its own BIC and by each BIC it
   * answers for; its own BIC wins where another participant lists it as account-holding.
   *
   * @throws IllegalArgumentException if two participants have the same BIC, or two answer for one
   *     BIC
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
    Map<String, VopParticipant> hosted = new HashMap<>();
    for (VopParticipant p : participants) {
      for (Bic held : p.accountHoldingBics()) {
        String key = held.bic11();
        if (byBic.containsKey(key)) {
          continue;
        }
        VopParticipant other = hosted.put(key, p);
        if (other != null && !other.equals(p)) {
          throw new IllegalArgumentException("Two participants answer for BIC " + held);
        }
      }
    }
    byBic.putAll(hosted);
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

  /** Number of BICs the directory answers for. */
  public int size() {
    return byBic.size();
  }
}
