package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.core.AccountType;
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
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Test messages, codec and accounts. The message shape is made up for tests; the real one comes
 * from the scheme specification.
 *
 * @author Navjyot Joshi
 */
public final class Fixtures {

  private Fixtures() {}

  /** A made-up request message. */
  public record CheckRequest(
      String sortCode,
      String accountNumber,
      String secondaryReference,
      String name,
      String accountType) {}

  /** A made-up response message. */
  public record CheckResponse(String outcome, String reasonCode, String accountName) {}

  /** Codec for the made-up messages. */
  public static final class TestCodec implements SchemeCodec<CheckRequest, CheckResponse> {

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
    public CheckRequest encodeRequest(PayeeCheckRequest request) {
      throw new UnsupportedOperationException();
    }

    @Override
    public PayeeCheckResponse decodeResponse(CheckResponse m) {
      return new PayeeCheckResponse(
          CheckOutcome.valueOf(m.outcome()),
          Optional.ofNullable(m.reasonCode()),
          Optional.ofNullable(m.accountName()));
    }
  }

  /** Sort code served by the test directory. */
  public static final String SORT_CODE = "112233";

  /** Accounts held by the test directory. */
  public static final Map<String, RegisteredAccount> ACCOUNTS =
      Map.of(
          "12345678", RegisteredAccount.of("Jonathan Smith", AccountType.PERSONAL),
          "22222222", RegisteredAccount.of("Acme Trading Ltd", AccountType.BUSINESS),
          "33333333",
              new RegisteredAccount(
                  "Jane Doe", AccountType.PERSONAL, AccountStatus.OPTED_OUT, List.of(), List.of()));

  /** Looks accounts up in {@link #ACCOUNTS}. */
  public static AccountLookup lookup(UkAccount account) {
    if (!account.sortCode().digits().equals(SORT_CODE)) {
      return AccountLookup.sortCodeNotServed();
    }
    RegisteredAccount found = ACCOUNTS.get(account.accountNumber());
    return found == null ? AccountLookup.notFound() : AccountLookup.found(found);
  }

  /** A JSON request body. */
  public static byte[] body(String accountNumber, String name, String type) {
    String json =
        "{\"sortCode\":\""
            + SORT_CODE
            + "\",\"accountNumber\":\""
            + accountNumber
            + "\",\"name\":\""
            + name
            + "\""
            + (type == null ? "" : ",\"accountType\":\"" + type + "\"")
            + "}";
    return json.getBytes(StandardCharsets.UTF_8);
  }

  /** A P-256 key pair. */
  public static KeyPair ecKeys() throws GeneralSecurityException {
    KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
    g.initialize(new ECGenParameterSpec("secp256r1"));
    return g.generateKeyPair();
  }

  /** PKCS#8 PEM text of a private key. */
  public static String pemKey(KeyPair keys) {
    return pem("PRIVATE KEY", keys.getPrivate().getEncoded());
  }

  /** PEM text of DER content. */
  public static String pem(String type, byte[] der) {
    return "-----BEGIN "
        + type
        + "-----\n"
        + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der)
        + "\n-----END "
        + type
        + "-----\n";
  }
}
