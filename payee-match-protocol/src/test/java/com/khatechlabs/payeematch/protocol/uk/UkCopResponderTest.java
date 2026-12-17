package com.khatechlabs.payeematch.protocol.uk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.DisclosurePolicy;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.SchemeException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * How a lookup and a name match become a UK Confirmation of Payee answer.
 *
 * @author Navjyot Joshi
 */
class UkCopResponderTest {

  private static final UkAccount ACCOUNT = UkAccount.of("12-34-56", "12345678");
  private static final UkCopResponder RESPONDER = responder(MatchConfig.defaults());

  private static UkCopResponder responder(MatchConfig config) {
    return new UkCopResponder(
        PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).config(config).build());
  }

  private static PayeeCheckRequest request(String name, AccountType type) {
    return new PayeeCheckRequest(ACCOUNT, name, type);
  }

  private static PayeeCheckResponse respond(
      String name, AccountType requested, String registered, AccountType actual) {
    return RESPONDER.respond(
        request(name, requested), AccountLookup.found(RegisteredAccount.of(registered, actual)));
  }

  private static void expect(
      PayeeCheckResponse r, CheckOutcome outcome, String code, Optional<String> name) {
    assertEquals(outcome, r.outcome(), r.toString());
    assertEquals(Optional.ofNullable(code), r.reasonCode(), r.toString());
    assertEquals(name, r.accountName(), r.toString());
  }

  @Test
  void matchingNameAndTypeIsAPlainMatch() {
    expect(
        respond("John Smith", AccountType.PERSONAL, "John Smith", AccountType.PERSONAL),
        CheckOutcome.MATCH,
        null,
        Optional.empty());
  }

  @Test
  void matchingNameWithOtherTypeGivesBanmOrPanmWithoutTheName() {
    expect(
        respond("Acme Ltd", AccountType.PERSONAL, "Acme Limited", AccountType.BUSINESS),
        CheckOutcome.CLOSE_MATCH,
        "BANM",
        Optional.empty());
    expect(
        respond("John Smith", AccountType.BUSINESS, "John Smith", AccountType.PERSONAL),
        CheckOutcome.CLOSE_MATCH,
        "PANM",
        Optional.empty());
  }

  @Test
  void closeNameGivesMbamWithTheName() {
    expect(
        respond("Bob Taylor", AccountType.PERSONAL, "Robert Taylor", AccountType.PERSONAL),
        CheckOutcome.CLOSE_MATCH,
        "MBAM",
        Optional.of("Robert Taylor"));
  }

  @Test
  void closeNameWithOtherTypeGivesBammOrPamm() {
    expect(
        respond("Acme Tradng Ltd", AccountType.PERSONAL, "Acme Trading Ltd", AccountType.BUSINESS),
        CheckOutcome.CLOSE_MATCH,
        "BAMM",
        Optional.of("Acme Trading Ltd"));
    expect(
        respond("Bob Taylor", AccountType.BUSINESS, "Robert Taylor", AccountType.PERSONAL),
        CheckOutcome.CLOSE_MATCH,
        "PAMM",
        Optional.of("Robert Taylor"));
  }

  @Test
  void disclosurePolicyCanWithholdTheName() {
    UkCopResponder strict =
        responder(MatchConfig.defaults().withDisclosurePolicy(DisclosurePolicy.never()));
    PayeeCheckResponse r =
        strict.respond(
            request("Bob Taylor", AccountType.PERSONAL),
            AccountLookup.found(RegisteredAccount.of("Robert Taylor", AccountType.PERSONAL)));
    expect(r, CheckOutcome.CLOSE_MATCH, "MBAM", Optional.empty());
  }

  @Test
  void unknownTypeOnEitherSideIsNotAMismatch() {
    expect(
        respond("John Smith", AccountType.UNKNOWN, "John Smith", AccountType.PERSONAL),
        CheckOutcome.MATCH,
        null,
        Optional.empty());
    expect(
        respond("John Smith", AccountType.BUSINESS, "John Smith", AccountType.UNKNOWN),
        CheckOutcome.MATCH,
        null,
        Optional.empty());
  }

  @Test
  void differentNameIsAnnm() {
    expect(
        respond("David Smith", AccountType.PERSONAL, "Michael Smith", AccountType.PERSONAL),
        CheckOutcome.NO_MATCH,
        "ANNM",
        Optional.empty());
  }

  @Test
  void lookupFailuresAndStatuses() {
    PayeeCheckRequest r = request("John Smith", AccountType.PERSONAL);
    expect(
        RESPONDER.respond(r, AccountLookup.notFound()),
        CheckOutcome.NO_MATCH,
        "AC01",
        Optional.empty());
    expect(
        RESPONDER.respond(r, AccountLookup.secondaryReferenceNotFound()),
        CheckOutcome.NO_MATCH,
        "IVCR",
        Optional.empty());
    expect(
        RESPONDER.respond(r, AccountLookup.sortCodeNotServed()),
        CheckOutcome.NO_MATCH,
        "SCNS",
        Optional.empty());
    RegisteredAccount account = RegisteredAccount.of("John Smith", AccountType.PERSONAL);
    String[][] statuses = {
      {"OPTED_OUT", "OPTO"}, {"SWITCHED", "CASS"}, {"CLOSED", "AC01"}, {"NOT_SUPPORTED", "ACNS"}
    };
    for (String[] s : statuses) {
      PayeeCheckResponse response =
          RESPONDER.respond(
              r, AccountLookup.found(account.withStatus(AccountStatus.valueOf(s[0]))));
      expect(response, CheckOutcome.NO_MATCH, s[1], Optional.empty());
    }
  }

  @Test
  void jointHoldersAreMatched() {
    expect(
        respond(
            "Sarah Jenkins",
            AccountType.PERSONAL,
            "David Jenkins & Sarah Jenkins",
            AccountType.PERSONAL),
        CheckOutcome.MATCH,
        null,
        Optional.empty());
  }

  @Test
  void oversizeNameIsABadRequestWithoutTheName() {
    String name = "Secret" + "x".repeat(300);
    SchemeException e =
        assertThrows(
            SchemeException.class,
            () -> respond(name, AccountType.PERSONAL, "John Smith", AccountType.PERSONAL));
    assertEquals(400, e.problem().status());
    assertFalse(e.problem().detail().orElse("").contains("Secret"));
  }

  @Test
  void onlyCloseMatchCodesReturnTheName() {
    for (UkCopReasonCode code : UkCopReasonCode.values()) {
      if (code.returnsName()) {
        assertEquals(CheckOutcome.CLOSE_MATCH, code.outcome(), code.name());
      }
    }
  }
}
