package com.khatechlabs.payeematch.protocol.eu;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import java.util.Optional;

/**
 * A checked VOP response: the result for a name or for an identification code, and on a close match
 * of a name, the name the responding PSP holds.
 *
 * @param nameMatch result of a name check (AT-R001)
 * @param idMatch result of an identification-code check (AT-R011); never {@link VopMatchCode#CMTC}
 * @param matchedName the payee's name as held (AT-R010), present if and only if {@code nameMatch}
 *     is {@link VopMatchCode#CMTC}
 *
 * @author Navjyot Joshi
 */
public record VopAnswer(
    Optional<VopMatchCode> nameMatch,
    Optional<VopMatchCode> idMatch,
    Optional<String> matchedName) {

  /** Validates the rules of the specification. */
  public VopAnswer {
    nameMatch = nameMatch == null ? Optional.empty() : nameMatch;
    idMatch = idMatch == null ? Optional.empty() : idMatch;
    matchedName = matchedName == null ? Optional.empty() : matchedName;
    if (nameMatch.isPresent() == idMatch.isPresent()) {
      throw new IllegalArgumentException("Exactly one of nameMatch and idMatch must be given");
    }
    if (idMatch.isPresent() && idMatch.get() == VopMatchCode.CMTC) {
      throw new IllegalArgumentException("An identification code has no close match");
    }
    boolean close = nameMatch.isPresent() && nameMatch.get() == VopMatchCode.CMTC;
    if (close != matchedName.isPresent()) {
      throw new IllegalArgumentException("matchedName is given if and only if the name is CMTC");
    }
    if (matchedName.isPresent() && !EpcVopCodec.isText(matchedName.get(), 140)) {
      throw new IllegalArgumentException("matchedName must be 1 to 140 characters");
    }
  }

  /** The result of a name check other than a close match. */
  public static VopAnswer name(VopMatchCode code) {
    return new VopAnswer(Optional.of(code), Optional.empty(), Optional.empty());
  }

  /** A close match of a name, with the name held. */
  public static VopAnswer closeMatch(String matchedName) {
    return new VopAnswer(
        Optional.of(VopMatchCode.CMTC), Optional.empty(), Optional.of(matchedName));
  }

  /** The result of an identification-code check. */
  public static VopAnswer id(VopMatchCode code) {
    return new VopAnswer(Optional.empty(), Optional.of(code), Optional.empty());
  }

  /** The result code, whichever check it was. */
  public VopMatchCode code() {
    return nameMatch.orElseGet(idMatch::get);
  }

  /** The scheme-independent outcome. */
  public CheckOutcome outcome() {
    return code().outcome();
  }

  @Override
  public String toString() {
    return "VopAnswer[" + (nameMatch.isPresent() ? "name " : "id ") + code() + "]";
  }
}
