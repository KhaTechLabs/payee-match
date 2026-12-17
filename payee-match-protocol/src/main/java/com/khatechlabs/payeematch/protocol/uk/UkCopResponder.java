package com.khatechlabs.payeematch.protocol.uk;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RequestLimitExceededException;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.SchemeException;
import java.util.Optional;

/**
 * Builds the UK Confirmation of Payee answer for a request, from the account the responder found
 * and the name match.
 *
 * <table>
 *   <caption>Mapping</caption>
 *   <tr><th>Situation</th><th>Outcome</th><th>Reason code</th></tr>
 *   <tr><td>Sort code not served</td><td>NO_MATCH</td><td>SCNS</td></tr>
 *   <tr><td>No such account, or closed</td><td>NO_MATCH</td><td>AC01</td></tr>
 *   <tr><td>Secondary reference not found</td><td>NO_MATCH</td><td>IVCR</td></tr>
 *   <tr><td>Opted out</td><td>NO_MATCH</td><td>OPTO</td></tr>
 *   <tr><td>Switched</td><td>NO_MATCH</td><td>CASS</td></tr>
 *   <tr><td>Account kind not supported</td><td>NO_MATCH</td><td>ACNS</td></tr>
 *   <tr><td>Name matches, same type</td><td>MATCH</td><td>none</td></tr>
 *   <tr><td>Name matches, other type</td><td>CLOSE_MATCH</td><td>BANM or PANM</td></tr>
 *   <tr><td>Name close, same type</td><td>CLOSE_MATCH</td><td>MBAM</td></tr>
 *   <tr><td>Name close, other type</td><td>CLOSE_MATCH</td><td>BAMM or PAMM</td></tr>
 *   <tr><td>Name does not match</td><td>NO_MATCH</td><td>ANNM</td></tr>
 * </table>
 *
 * <p>The account type counts as different only when both the payer's choice and the account's type
 * are known. The registered name is returned with MBAM, BAMM and PAMM only if the matcher's {@link
 * com.khatechlabs.payeematch.core.DisclosurePolicy} allows it. Instances are immutable and
 * thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class UkCopResponder {

  private final PayeeMatcher matcher;

  /** Creates a responder that uses the given matcher, which should have the UK rule pack. */
  public UkCopResponder(PayeeMatcher matcher) {
    if (matcher == null) {
      throw new IllegalArgumentException("matcher must not be null");
    }
    this.matcher = matcher;
  }

  /**
   * Answers a request.
   *
   * @throws SchemeException with status 400 if the name exceeds the matcher's request limits
   */
  public PayeeCheckResponse respond(PayeeCheckRequest request, AccountLookup lookup) {
    if (lookup instanceof AccountLookup.Found found) {
      return respond(request, found.account());
    }
    if (lookup instanceof AccountLookup.SecondaryReferenceNotFound) {
      return reject(UkCopReasonCode.IVCR);
    }
    if (lookup instanceof AccountLookup.SortCodeNotServed) {
      return reject(UkCopReasonCode.SCNS);
    }
    return reject(UkCopReasonCode.AC01);
  }

  private PayeeCheckResponse respond(PayeeCheckRequest request, RegisteredAccount account) {
    switch (account.status()) {
      case OPTED_OUT -> {
        return reject(UkCopReasonCode.OPTO);
      }
      case SWITCHED -> {
        return reject(UkCopReasonCode.CASS);
      }
      case CLOSED -> {
        return reject(UkCopReasonCode.AC01);
      }
      case NOT_SUPPORTED -> {
        return reject(UkCopReasonCode.ACNS);
      }
      case ACTIVE -> {
        // Checked below.
      }
    }
    MatchResult result;
    try {
      result =
          matcher.evaluate(
              MatchRequest.of(
                      request.name(), account.name(), account.type(), request.account().country())
                  .withTradingNames(account.tradingNames())
                  .withJointHolders(account.jointHolders()));
    } catch (RequestLimitExceededException e) {
      throw new SchemeException(Problem.of(400, "Request too large", e.getMessage()));
    }
    boolean otherType =
        request.accountType() != AccountType.UNKNOWN
            && account.type() != AccountType.UNKNOWN
            && request.accountType() != account.type();
    boolean business = account.type() == AccountType.BUSINESS;
    return switch (result.outcome()) {
      case MATCH ->
          otherType
              ? answer(business ? UkCopReasonCode.BANM : UkCopReasonCode.PANM, result)
              : new PayeeCheckResponse(CheckOutcome.MATCH, Optional.empty(), Optional.empty());
      case CLOSE_MATCH ->
          answer(
              otherType
                  ? (business ? UkCopReasonCode.BAMM : UkCopReasonCode.PAMM)
                  : UkCopReasonCode.MBAM,
              result);
      case NO_MATCH -> reject(UkCopReasonCode.ANNM);
    };
  }

  private static PayeeCheckResponse answer(UkCopReasonCode code, MatchResult result) {
    Optional<String> name = code.returnsName() ? result.matchedName() : Optional.empty();
    return new PayeeCheckResponse(code.outcome(), Optional.of(code.name()), name);
  }

  private static PayeeCheckResponse reject(UkCopReasonCode code) {
    return new PayeeCheckResponse(code.outcome(), Optional.of(code.name()), Optional.empty());
  }
}
