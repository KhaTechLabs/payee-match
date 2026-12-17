package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.SchemeCodec;
import com.khatechlabs.payeematch.protocol.SchemeException;
import com.khatechlabs.payeematch.protocol.uk.SortCode;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.requester.ClientWireCodec;
import com.khatechlabs.payeematch.requester.JacksonClientWireCodec;
import com.khatechlabs.payeematch.responder.JacksonWireCodec;
import com.khatechlabs.payeematch.responder.WireCodec;
import java.util.Locale;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * The sandbox's own JSON message format. It is <b>not</b> the UK Confirmation of Payee message
 * format, which Pay.UK gives its participants and which is not public; it only carries the same
 * information so the sandbox works out of the box. To test against your real messages, give the
 * sandbox your own codec with {@link PayeeMatchSandbox.Builder#wireCodec}.
 *
 * <p>Request:
 *
 * <pre>{@code
 * {"sortCode":"112233","accountNumber":"12345678","secondaryReference":null,
 *  "name":"Jonathan Smith","accountType":"PERSONAL"}
 * }</pre>
 *
 * <p>Answer:
 *
 * <pre>{@code
 * {"outcome":"CLOSE_MATCH","reasonCode":"MBAM","accountName":"Jonathan Smith"}
 * }</pre>
 *
 * @author Navjyot Joshi
 */
public final class SandboxFormat {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Codec CODEC = new Codec();

  private SandboxFormat() {}

  /**
   * A request in the sandbox format.
   *
   * @param sortCode six digits
   * @param accountNumber eight digits
   * @param secondaryReference roll number or other reference, or null
   * @param name the name the payer typed
   * @param accountType PERSONAL or BUSINESS, or null if not chosen
   */
  public record Request(
      String sortCode,
      String accountNumber,
      String secondaryReference,
      String name,
      String accountType) {}

  /**
   * An answer in the sandbox format.
   *
   * @param outcome MATCH, CLOSE_MATCH, NO_MATCH or NOT_POSSIBLE
   * @param reasonCode the UK reason code, or null
   * @param accountName the registered name, when it is returned
   */
  public record Response(String outcome, String reasonCode, String accountName) {}

  /** The codec between the sandbox messages and the scheme-independent request and response. */
  public static SchemeCodec<Request, Response> schemeCodec() {
    return CODEC;
  }

  /** The responder side, used by the sandbox itself. */
  public static WireCodec wireCodec() {
    return JacksonWireCodec.of(CODEC, Request.class, JSON);
  }

  /** The requester side, for a {@link com.khatechlabs.payeematch.requester.UkCopClient}. */
  public static ClientWireCodec clientCodec() {
    return JacksonClientWireCodec.of(CODEC, Response.class, JSON);
  }

  private static final class Codec implements SchemeCodec<Request, Response> {

    @Override
    public PayeeCheckRequest decodeRequest(Request m) {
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
        throw new SchemeException(
            Problem.of(400, "Bad request", "Invalid sort code, account number, name or type"));
      }
    }

    @Override
    public Response encodeResponse(PayeeCheckResponse r) {
      return new Response(
          r.outcome().name(), r.reasonCode().orElse(null), r.accountName().orElse(null));
    }

    @Override
    public Request encodeRequest(PayeeCheckRequest r) {
      if (!(r.account() instanceof UkAccount a)) {
        throw new IllegalArgumentException("the sandbox format carries UK accounts only");
      }
      return new Request(
          a.sortCode().digits(),
          a.accountNumber(),
          a.secondaryReference().orElse(null),
          r.name(),
          r.accountType() == AccountType.UNKNOWN ? null : r.accountType().name());
    }

    @Override
    public PayeeCheckResponse decodeResponse(Response m) {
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
}
