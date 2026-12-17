package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.SchemeCodec;
import com.khatechlabs.payeematch.protocol.SchemeException;
import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.SortCode;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.protocol.uk.UkCopResponder;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Test messages, codec, accounts and helpers. The message shape is made up for tests; the real one
 * comes from the scheme specification.
 *
 * @author Navjyot Joshi
 */
final class Fixtures {

  private Fixtures() {}

  /** A made-up request message. */
  record CheckRequest(
      String sortCode,
      String accountNumber,
      String secondaryReference,
      String name,
      String accountType) {}

  /** A made-up response message. */
  record CheckResponse(String outcome, String reasonCode, String accountName) {}

  /** Codec for the made-up messages, both directions. */
  static final class TestCodec implements SchemeCodec<CheckRequest, CheckResponse> {

    @Override
    public PayeeCheckRequest decodeRequest(CheckRequest m) {
      try {
        UkAccount account =
            new UkAccount(
                SortCode.parse(m.sortCode()),
                m.accountNumber(),
                Optional.ofNullable(m.secondaryReference()));
        AccountType type =
            m.accountType() == null
                ? AccountType.UNKNOWN
                : AccountType.valueOf(m.accountType().toUpperCase(Locale.ROOT));
        return new PayeeCheckRequest(account, m.name(), type);
      } catch (IllegalArgumentException | NullPointerException e) {
        throw new SchemeException(Problem.of(400, "Bad request", "Invalid account or name"));
      }
    }

    @Override
    public CheckResponse encodeResponse(PayeeCheckResponse r) {
      return new CheckResponse(
          r.outcome().name(), r.reasonCode().orElse(null), r.accountName().orElse(null));
    }

    @Override
    public CheckRequest encodeRequest(PayeeCheckRequest r) {
      UkAccount a = (UkAccount) r.account();
      return new CheckRequest(
          a.sortCode().digits(),
          a.accountNumber(),
          a.secondaryReference().orElse(null),
          r.name(),
          r.accountType() == AccountType.UNKNOWN ? null : r.accountType().name());
    }

    @Override
    public PayeeCheckResponse decodeResponse(CheckResponse m) {
      return new PayeeCheckResponse(
          CheckOutcome.valueOf(m.outcome()),
          Optional.ofNullable(m.reasonCode()),
          Optional.ofNullable(m.accountName()));
    }
  }

  /** Sort code served by the test responder. */
  static final String SORT_CODE = "112233";

  /** Accounts held by the test responder. */
  static final Map<String, RegisteredAccount> ACCOUNTS =
      Map.of(
          "12345678", RegisteredAccount.of("Jonathan Smith", AccountType.PERSONAL),
          "22222222", RegisteredAccount.of("Acme Trading Ltd", AccountType.BUSINESS),
          "33333333",
              new RegisteredAccount(
                  "Jane Doe", AccountType.PERSONAL, AccountStatus.OPTED_OUT, List.of(), List.of()));

  /** The scheme's answer logic with the UK rule pack. */
  static final UkCopResponder RESPONDER =
      new UkCopResponder(PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build());

  /** Looks accounts up in {@link #ACCOUNTS}. */
  static AccountLookup lookup(UkAccount account) {
    if (!account.sortCode().digits().equals(SORT_CODE)) {
      return AccountLookup.sortCodeNotServed();
    }
    RegisteredAccount found = ACCOUNTS.get(account.accountNumber());
    return found == null ? AccountLookup.notFound() : AccountLookup.found(found);
  }

  /** A request for an account on {@link #SORT_CODE}. */
  static PayeeCheckRequest request(String accountNumber, String name, AccountType type) {
    return new PayeeCheckRequest(UkAccount.of(SORT_CODE, accountNumber), name, type);
  }

  /** A P-256 key pair. */
  static KeyPair ecKeys() throws GeneralSecurityException {
    KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
    g.initialize(new ECGenParameterSpec("secp256r1"));
    return g.generateKeyPair();
  }

  /** A clock tests can move. */
  static final class MutableClock extends Clock {
    private volatile Instant now;

    MutableClock(Instant start) {
      this.now = start;
    }

    void advance(Duration d) {
      now = now.plus(d);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
