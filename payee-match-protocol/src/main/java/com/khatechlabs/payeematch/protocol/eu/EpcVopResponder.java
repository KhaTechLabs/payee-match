package com.khatechlabs.payeematch.protocol.eu;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.DisclosurePolicy;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RequestLimitExceededException;
import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Builds the EPC Verification Of Payee answer for a checked request, from the account the
 * responding PSP found.
 *
 * <table>
 *   <caption>Mapping</caption>
 *   <tr><th>Situation</th><th>Name check</th><th>Identification-code check</th></tr>
 *   <tr><td>IBAN not held, or the account is not active</td><td>NOAP</td><td>NOAP</td></tr>
 *   <tr><td>Code type not supported by this PSP</td><td>n/a</td><td>error 400 FORMAT_ERROR</td></tr>
 *   <tr><td>Natural person's account</td><td>n/a</td><td>NOAP</td></tr>
 *   <tr><td>No code of that type held for the payee</td><td>n/a</td><td>NOAP</td></tr>
 *   <tr><td>Name matches, or the code is the same</td><td>MTCH</td><td>MTCH</td></tr>
 *   <tr><td>Name close</td><td>CMTC with the name held</td><td>n/a</td></tr>
 *   <tr><td>Name or code different</td><td>NMTC</td><td>NMTC</td></tr>
 * </table>
 *
 * <p>The name returned with CMTC is the one the matcher found closest, so for a joint account only
 * the holder the payer named is disclosed.
 *
 * <p>Characters: only the basic Latin set is exchanged unless the two PSPs have agreed otherwise
 * (API specification 3.1). The responder holds the BICs of the PSPs it has such an agreement with.
 * A request from any other BIC whose name has a character outside the basic set is refused with 400
 * {@code FORMAT_ERROR}, and the name returned with a close match is converted to the basic set. For
 * a BIC with an agreement the name is read as sent and returned as held. The BIC is only to be
 * trusted after the requester's certificate and BIC have been checked against the directory.
 * Instances are immutable and thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class EpcVopResponder {

  /** Longest name the scheme carries. */
  public static final int NAME_MAX = 140;

  private final PayeeMatcher matcher;
  private final Set<String> supportedSchemes;
  private final Set<String> characterAgreements;

  /**
   * Creates a responder.
   *
   * @param matcher the matcher, with the EU rule pack; its disclosure policy must allow the name on
   *     a close match for both account types, because the scheme requires it
   * @param supportedSchemes the identification-code schemes this PSP has registered in the EPC
   *     Directory Service ({@code LEI}, {@code BIC}, ISO codes such as {@code TXID}, or proprietary
   *     names); compared without regard to case. Empty if the PSP checks names only
   * @param characterAgreements the PSPs this PSP has agreed with to exchange characters beyond the
   *     basic Latin set; empty by default. Compared by BIC11
   * @throws IllegalArgumentException if the matcher would not disclose the name on a close match
   */
  public EpcVopResponder(
      PayeeMatcher matcher, Set<String> supportedSchemes, Set<Bic> characterAgreements) {
    if (matcher == null || supportedSchemes == null || characterAgreements == null) {
      throw new IllegalArgumentException("arguments must not be null");
    }
    DisclosurePolicy d = matcher.config().disclosurePolicy();
    if (!d.personalCloseMatch() || !d.businessCloseMatch()) {
      throw new IllegalArgumentException(
          "The VOP scheme returns the name with every close match: the matcher's disclosure"
              + " policy must allow it for personal and business accounts");
    }
    this.matcher = matcher;
    TreeSet<String> schemes = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    schemes.addAll(supportedSchemes);
    this.supportedSchemes = schemes;
    this.characterAgreements =
        characterAgreements.stream()
            .map(Bic::bic11)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
  }

  /** A responder for name checks only, with no character agreements. */
  public EpcVopResponder(PayeeMatcher matcher) {
    this(matcher, Set.of(), Set.of());
  }

  /** Whether this PSP has agreed with the requester to exchange characters beyond basic Latin. */
  public boolean hasCharacterAgreement(Bic requester) {
    return characterAgreements.contains(requester.bic11());
  }

  /**
   * Refuses a name with characters outside the basic Latin set from a PSP without an agreement.
   * Call it after the requester's certificate and BIC have been checked.
   *
   * @throws VopException with {@link VopErrorCode#FORMAT_ERROR} pointing at {@code /party/name}
   */
  public void requireAllowedCharacters(VopCheck check) {
    if (check.name().isPresent()
        && !SepaCharacters.isBasic(check.name().get())
        && !hasCharacterAgreement(check.requester())) {
      throw new VopException(
          VopErrorCode.FORMAT_ERROR,
          "Name has characters outside the basic Latin set",
          "/party/name");
    }
  }

  /**
   * Answers a checked request.
   *
   * @throws VopException with {@link VopErrorCode#FORMAT_ERROR} if the request sends an
   *     identification-code type this PSP does not support, a name beyond the matcher's limits, or
   *     a name outside basic Latin from a PSP without an agreement
   */
  public VopAnswer respond(VopCheck check, VopAccountLookup lookup) {
    requireAllowedCharacters(check);
    if (check.identifier().isPresent()) {
      return respondToIdentifier(check.identifier().get(), lookup);
    }
    if (!(lookup instanceof VopAccountLookup.Found found)
        || found.account().status() != AccountStatus.ACTIVE) {
      return VopAnswer.name(VopMatchCode.NOAP);
    }
    RegisteredAccount account = found.account();
    MatchResult result;
    try {
      result =
          matcher.evaluate(
              MatchRequest.of(
                      check.name().get(), account.name(), account.type(), check.iban().country())
                  .withTradingNames(account.tradingNames())
                  .withJointHolders(account.jointHolders()));
    } catch (RequestLimitExceededException e) {
      throw new VopException(VopErrorCode.FORMAT_ERROR, "Name too long", "/party/name");
    }
    return switch (result.outcome()) {
      case MATCH -> VopAnswer.name(VopMatchCode.MTCH);
      case NO_MATCH -> VopAnswer.name(VopMatchCode.NMTC);
      case CLOSE_MATCH ->
          matchedName(result, check.requester())
              .map(VopAnswer::closeMatch)
              .orElseGet(() -> VopAnswer.name(VopMatchCode.NOAP));
    };
  }

  private Optional<String> matchedName(MatchResult result, Bic requester) {
    return result
        .matchedName()
        .map(
            name ->
                hasCharacterAgreement(requester)
                    ? cut(name.strip())
                    : SepaCharacters.toBasic(name, NAME_MAX))
        .filter(name -> EpcVopCodec.isText(name, NAME_MAX));
  }

  private static String cut(String name) {
    if (name.codePointCount(0, name.length()) <= NAME_MAX) {
      return name;
    }
    return name.substring(0, name.offsetByCodePoints(0, NAME_MAX)).stripTrailing();
  }

  private VopAnswer respondToIdentifier(PartyIdentifier requested, VopAccountLookup lookup) {
    if (!supportedSchemes.contains(requested.scheme())) {
      throw new VopException(
          VopErrorCode.FORMAT_ERROR,
          "Identification code type not supported: " + requested.scheme().toUpperCase(Locale.ROOT),
          "/party/identification/organisationId");
    }
    if (!(lookup instanceof VopAccountLookup.Found found)
        || found.account().status() != AccountStatus.ACTIVE) {
      return VopAnswer.id(VopMatchCode.NOAP);
    }
    if (found.account().type() == AccountType.PERSONAL) {
      // Only name and IBAN can be checked for a natural person (API specification 4.2.1).
      return VopAnswer.id(VopMatchCode.NOAP);
    }
    boolean held = false;
    for (PartyIdentifier registered : found.identifiers()) {
      if (!registered.scheme().equalsIgnoreCase(requested.scheme())) {
        continue;
      }
      held = true;
      if (registered.sameCodeAs(requested)) {
        return VopAnswer.id(VopMatchCode.MTCH);
      }
    }
    return VopAnswer.id(held ? VopMatchCode.NMTC : VopMatchCode.NOAP);
  }
}
