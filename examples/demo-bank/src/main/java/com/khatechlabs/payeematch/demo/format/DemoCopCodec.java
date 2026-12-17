package com.khatechlabs.payeematch.demo.format;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.SchemeCodec;
import com.khatechlabs.payeematch.protocol.SchemeException;
import com.khatechlabs.payeematch.protocol.uk.SortCode;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Converts between the scheme's messages and the library's scheme-independent request and response.
 *
 * <p><b>Replace this class.</b> The real UK Confirmation of Payee message format is in the
 * specification Pay.UK gives its participants, which is not public. This demo uses the same small
 * JSON format as the sandbox, so the two can talk to each other. A participant generates message
 * classes from its copy of the specification and writes the same four methods for them.
 *
 * <p>The responder starter finds this bean, reads {@link CopRequest} from the declaration, and
 * parses with the application's Jackson mapper. The requester uses it through {@code
 * JacksonClientWireCodec} (see {@code RequesterConfiguration}).
 *
 * @author Navjyot Joshi
 */
@Component
public class DemoCopCodec
    implements SchemeCodec<DemoCopCodec.CopRequest, DemoCopCodec.CopResponse> {

  /**
   * A check request on the wire.
   *
   * @param sortCode six digits
   * @param accountNumber eight digits
   * @param secondaryReference building society roll number, or null
   * @param name the name the payer typed
   * @param accountType PERSONAL or BUSINESS, or null if the payer did not say
   */
  public record CopRequest(
      String sortCode,
      String accountNumber,
      String secondaryReference,
      String name,
      String accountType) {}

  /**
   * A check answer on the wire.
   *
   * @param outcome MATCH, CLOSE_MATCH, NO_MATCH or NOT_POSSIBLE
   * @param reasonCode the UK reason code, or null for a match
   * @param accountName the holder's name, only when the rules allow returning it
   */
  public record CopResponse(String outcome, String reasonCode, String accountName) {}

  @Override
  public PayeeCheckRequest decodeRequest(CopRequest m) {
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
      // Never echo the input: it holds a name and account details.
      throw new SchemeException(
          Problem.of(400, "Bad request", "Invalid sort code, account number, name or type"));
    }
  }

  @Override
  public CopResponse encodeResponse(PayeeCheckResponse r) {
    return new CopResponse(
        r.outcome().name(), r.reasonCode().orElse(null), r.accountName().orElse(null));
  }

  @Override
  public CopRequest encodeRequest(PayeeCheckRequest r) {
    if (!(r.account() instanceof UkAccount a)) {
      throw new IllegalArgumentException("only UK accounts are checked");
    }
    return new CopRequest(
        a.sortCode().digits(),
        a.accountNumber(),
        a.secondaryReference().orElse(null),
        r.name(),
        r.accountType() == AccountType.UNKNOWN ? null : r.accountType().name());
  }

  @Override
  public PayeeCheckResponse decodeResponse(CopResponse m) {
    try {
      return new PayeeCheckResponse(
          CheckOutcome.valueOf(m.outcome()),
          Optional.ofNullable(m.reasonCode()),
          Optional.ofNullable(m.accountName()));
    } catch (IllegalArgumentException | NullPointerException e) {
      throw new SchemeException(Problem.of(502, "Invalid response", "Unknown outcome"));
    }
  }
}
