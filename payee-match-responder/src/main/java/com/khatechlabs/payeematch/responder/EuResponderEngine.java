package com.khatechlabs.payeematch.responder;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcVopCodec;
import com.khatechlabs.payeematch.protocol.eu.EpcVopResponder;
import com.khatechlabs.payeematch.protocol.eu.VopAccountLookup;
import com.khatechlabs.payeematch.protocol.eu.VopAnswer;
import com.khatechlabs.payeematch.protocol.eu.VopCheck;
import com.khatechlabs.payeematch.protocol.eu.VopErrorCode;
import com.khatechlabs.payeematch.protocol.eu.VopException;
import com.khatechlabs.payeematch.protocol.eu.VopMatchCode;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopTimestamp;
import com.khatechlabs.payeematch.protocol.eu.VopWire;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers one EPC Verification Of Payee request ({@code POST /vop/v1/payee-verifications}) from its
 * raw parts, independent of any web framework. In order it:
 *
 * <ol>
 *   <li>requires a client certificate (the requester authenticated with mutual TLS);
 *   <li>reads the body and the {@code X-Request-ID} and {@code X-Request-Timestamp} headers and
 *       checks them against the specification;
 *   <li>checks that the certificate's PSD2 identifier and the requesting BIC belong together in the
 *       EPC Directory Service ({@link EpcClientCheck});
 *   <li>checks the request timestamp lies in the accepted window, and that the request is addressed
 *       to one of this PSP's BICs;
 *   <li>looks the IBAN up within the time budget and answers with {@link EpcVopResponder}.
 * </ol>
 *
 * <p>Every response carries {@code X-Request-ID} (when the request's was a valid UUID) and {@code
 * X-Response-Timestamp}. Errors are {@code application/problem+json} bodies with the EPC message
 * code. An account lookup that fails or runs out of time is answered with NOAP ("verification not
 * possible"), which the specification allows for any reason, rather than with an error. No
 * exception escapes {@link #handle}; names, IBANs and bodies are never logged. Immutable and
 * thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class EuResponderEngine {

  private static final Logger LOG = LoggerFactory.getLogger(EuResponderEngine.class);

  /** Media type of a successful response. */
  public static final String JSON = "application/json";

  private static final JsonMapper MAPPER =
      JsonMapper.builder()
          .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .changeDefaultPropertyInclusion(
              incl -> JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, null))
          .build();

  /**
   * A request as received.
   *
   * @param body the body, at most {@link #maxBodyBytes()} + 1 bytes; read no further
   * @param requestId the {@code X-Request-ID} header, if present
   * @param requestTimestamp the {@code X-Request-Timestamp} header, if present
   * @param clientCertificate the certificate the requester authenticated with, if any
   */
  @SuppressWarnings("ArrayRecordComponent") // Carries raw bytes; never compared or hashed.
  public record Inbound(
      byte[] body,
      Optional<String> requestId,
      Optional<String> requestTimestamp,
      Optional<X509Certificate> clientCertificate) {

    /** Validates. */
    public Inbound {
      body = body == null ? new byte[0] : body;
      requestId = requestId == null ? Optional.empty() : requestId;
      requestTimestamp = requestTimestamp == null ? Optional.empty() : requestTimestamp;
      clientCertificate = clientCertificate == null ? Optional.empty() : clientCertificate;
    }

    /** A request with its body and headers, and the client certificate. */
    public static Inbound of(
        byte[] body, String requestId, String requestTimestamp, X509Certificate certificate) {
      return new Inbound(
          body,
          Optional.ofNullable(requestId),
          Optional.ofNullable(requestTimestamp),
          Optional.ofNullable(certificate));
    }
  }

  private final EpcVopResponder responder;
  private final EuAccountDirectory accounts;
  private final EpcClientCheck clientCheck;
  private final List<Bic> ownBics;
  private final Duration maxAge;
  private final Duration maxAhead;
  private final List<ResponderListener> listeners;
  private final AccountPseudonymiser pseudonymiser;
  private final ExecutorService lookupExecutor;
  private final Duration lookupTimeout;
  private final int maxBodyBytes;
  private final Clock clock;

  private EuResponderEngine(Builder b) {
    this.responder = b.responder;
    this.accounts = b.accounts;
    this.clientCheck = b.clientCheck;
    this.ownBics = List.copyOf(b.ownBics);
    this.maxAge = b.maxAge;
    this.maxAhead = b.maxAhead;
    this.listeners = List.copyOf(b.listeners);
    this.pseudonymiser = b.pseudonymiser;
    this.lookupExecutor = b.lookupExecutor;
    this.lookupTimeout = b.lookupTimeout;
    this.maxBodyBytes = b.maxBodyBytes;
    this.clock = b.clock;
  }

  /** Starts a builder. */
  public static Builder builder(
      EpcVopResponder responder, EuAccountDirectory accounts, EpcClientCheck clientCheck) {
    return new Builder(responder, accounts, clientCheck);
  }

  /** Largest body accepted, in bytes. */
  public int maxBodyBytes() {
    return maxBodyBytes;
  }

  /** Answers {@code in}. Never throws. */
  public ResponderEngine.Outbound handle(Inbound in) {
    Instant start = clock.instant();
    long startNanos = System.nanoTime();
    Trace trace = new Trace();
    Map<String, String> headers = new LinkedHashMap<>();
    in.requestId()
        .filter(EuResponderEngine::isUuid)
        .ifPresent(id -> headers.put(VopWire.REQUEST_ID, id));
    ResponderEngine.Outbound out;
    try {
      out = process(in, trace, headers);
    } catch (VopException e) {
      out = problem(trace, e.toProblemBody(), headers);
    } catch (RuntimeException e) {
      // Top-level boundary: an unexpected failure becomes a 500 that leaks nothing.
      LOG.error("Payee verification failed unexpectedly: {}", e.getClass().getName());
      out =
          problem(
              trace,
              new VopWire.ProblemBody(
                  "about:blank", null, "Internal server error", 500, null, null),
              headers);
    }
    notify(
        new CheckRecord(
            start,
            trace.clientId,
            out.status(),
            trace.answer.map(VopAnswer::outcome),
            trace.answer.map(a -> a.code().name()),
            trace.accountReference,
            Optional.ofNullable(trace.problem),
            Duration.ofNanos(System.nanoTime() - startNanos)));
    return out;
  }

  /** What is known about a request so far, for the check record. */
  private static final class Trace {
    Optional<String> clientId = Optional.empty();
    Optional<String> accountReference = Optional.empty();
    Optional<VopAnswer> answer = Optional.empty();
    String problem;
  }

  private ResponderEngine.Outbound process(Inbound in, Trace trace, Map<String, String> headers) {
    if (in.clientCertificate().isEmpty()) {
      throw new VopException(VopErrorCode.CLIENT_INVALID, "No client certificate", null);
    }
    if (in.body().length > maxBodyBytes) {
      throw new VopException(VopErrorCode.FORMAT_ERROR, "Request body too large", "");
    }
    VopWire.Request body;
    try {
      body = MAPPER.readValue(in.body(), VopWire.Request.class);
    } catch (JacksonException e) {
      // Jackson's message may quote the body, so only its kind is reported.
      throw new VopException(
          VopErrorCode.FORMAT_ERROR, "Body is not a valid request: " + kind(e), "");
    }
    VopCheck check =
        EpcVopCodec.decodeRequest(
            in.requestId().orElse(null), in.requestTimestamp().orElse(null), body);
    VopParticipant requester = clientCheck.check(in.clientCertificate(), check.requester());
    trace.clientId = Optional.of(requester.bic().value());
    VopTimestamp.check(in.requestTimestamp().get(), clock.instant(), maxAge, maxAhead);
    if (!ownBics.isEmpty() && ownBics.stream().noneMatch(b -> b.sameAs(check.responder()))) {
      throw new VopException(
          VopErrorCode.FORMAT_ERROR,
          "The request is addressed to another PSP",
          "/partyAgent/financialInstitutionId/bicfi");
    }
    if (pseudonymiser != null) {
      trace.accountReference = Optional.of(pseudonymiser.reference(check.iban()));
    }
    responder.requireAllowedCharacters(check);
    VopAnswer answer;
    Optional<VopAccountLookup> lookup = lookup(check);
    if (lookup.isEmpty()) {
      answer =
          check.name().isPresent()
              ? VopAnswer.name(VopMatchCode.NOAP)
              : VopAnswer.id(VopMatchCode.NOAP);
    } else {
      answer = responder.respond(check, lookup.get());
    }
    trace.answer = Optional.of(answer);
    headers.put(VopWire.RESPONSE_TIMESTAMP, VopTimestamp.format(clock.instant()));
    return new ResponderEngine.Outbound(
        200, JSON, MAPPER.writeValueAsBytes(EpcVopCodec.encodeResponse(answer)), headers);
  }

  private static String kind(JacksonException e) {
    String name = e.getClass().getSimpleName();
    if (name.contains("UnrecognizedProperty")) {
      return "unknown field";
    }
    if (name.contains("Mismatched") || name.contains("InvalidFormat")) {
      return "a field has the wrong type";
    }
    return "malformed JSON";
  }

  /** The lookup, or empty if it failed or ran out of time. */
  private Optional<VopAccountLookup> lookup(VopCheck check) {
    if (lookupExecutor == null) {
      try {
        return checked(accounts.find(check.iban(), check.accountInformation()));
      } catch (RuntimeException e) {
        // The account directory is your code; any failure is an internal error.
        LOG.error("Account lookup failed: {}", e.getClass().getName());
        return Optional.empty();
      }
    }
    Future<VopAccountLookup> future;
    try {
      future = lookupExecutor.submit(() -> accounts.find(check.iban(), check.accountInformation()));
    } catch (RejectedExecutionException e) {
      LOG.warn("Account lookup rejected: responder is busy");
      return Optional.empty();
    }
    try {
      return checked(future.get(lookupTimeout.toNanos(), TimeUnit.NANOSECONDS));
    } catch (TimeoutException e) {
      future.cancel(true);
      LOG.warn("Account lookup exceeded {} ms", lookupTimeout.toMillis());
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
    } catch (ExecutionException e) {
      Throwable cause = e.getCause() == null ? e : e.getCause();
      LOG.error("Account lookup failed: {}", cause.getClass().getName());
    }
    return Optional.empty();
  }

  private static Optional<VopAccountLookup> checked(VopAccountLookup lookup) {
    if (lookup == null) {
      LOG.error("Account directory returned null");
    }
    return Optional.ofNullable(lookup);
  }

  private ResponderEngine.Outbound problem(
      Trace trace, VopWire.ProblemBody problem, Map<String, String> headers) {
    trace.problem = problem.code() != null ? problem.code() : problem.title();
    headers.put(VopWire.RESPONSE_TIMESTAMP, VopTimestamp.format(clock.instant()));
    byte[] body;
    try {
      body = MAPPER.writeValueAsBytes(problem);
    } catch (JacksonException e) {
      LOG.error("Problem encoding failed: {}", e.getClass().getName());
      body = new byte[0];
    }
    return new ResponderEngine.Outbound(problem.status(), VopWire.PROBLEM_JSON, body, headers);
  }

  private static boolean isUuid(String value) {
    try {
      UUID.fromString(value);
      return value.length() == 36;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private void notify(CheckRecord record) {
    for (ResponderListener listener : listeners) {
      try {
        listener.onCheck(record);
      } catch (RuntimeException e) {
        // A listener must never break a check.
        LOG.warn("Responder listener {} failed: {}", listener.getClass().getName(), e.toString());
      }
    }
  }

  /** Builder for {@link EuResponderEngine}. */
  public static final class Builder {
    private final EpcVopResponder responder;
    private final EuAccountDirectory accounts;
    private final EpcClientCheck clientCheck;
    private final List<Bic> ownBics = new ArrayList<>();
    private Duration maxAge = Duration.ofSeconds(60);
    private Duration maxAhead = Duration.ofSeconds(10);
    private List<ResponderListener> listeners = List.of();
    private AccountPseudonymiser pseudonymiser;
    private ExecutorService lookupExecutor;
    private Duration lookupTimeout;
    private int maxBodyBytes = 16 * 1024;
    private Clock clock = Clock.systemUTC();

    private Builder(
        EpcVopResponder responder, EuAccountDirectory accounts, EpcClientCheck clientCheck) {
      this.responder = responder;
      this.accounts = accounts;
      this.clientCheck = clientCheck;
    }

    /**
     * The BICs this PSP answers for. A request addressed ({@code partyAgent}) to another BIC is
     * rejected with a format error. Not checked if none are given.
     */
    public Builder ownBics(Set<Bic> value) {
      ownBics.clear();
      ownBics.addAll(value);
      return this;
    }

    /**
     * How far the request timestamp may lie in the past and in the future; default 60 and 10
     * seconds. The scheme's whole cycle is 5 seconds, so the window only needs to cover clock
     * differences and queueing.
     */
    public Builder timestampWindow(Duration past, Duration future) {
      this.maxAge = past;
      this.maxAhead = future;
      return this;
    }

    /** Listeners told about every request, for metrics and audit. */
    public Builder listeners(List<ResponderListener> value) {
      this.listeners = value;
      return this;
    }

    /** Puts a keyed pseudonym of the IBAN into each check record. */
    public Builder pseudonymiser(AccountPseudonymiser value) {
      this.pseudonymiser = value;
      return this;
    }

    /**
     * Runs account lookups on {@code executor} with a time limit. A lookup that runs out of time is
     * answered with NOAP. Without an executor, lookups run on the calling thread with no limit.
     */
    public Builder lookupExecutor(ExecutorService executor, Duration timeout) {
      if (executor == null || timeout == null || timeout.isNegative() || timeout.isZero()) {
        throw new IllegalArgumentException("executor and a positive timeout are required");
      }
      this.lookupExecutor = executor;
      this.lookupTimeout = timeout;
      return this;
    }

    /** Largest body accepted, in bytes; default 16 KiB. */
    public Builder maxBodyBytes(int value) {
      this.maxBodyBytes = value;
      return this;
    }

    /** The clock for timestamps; for tests. */
    public Builder clock(Clock value) {
      this.clock = value;
      return this;
    }

    /** Builds the engine. */
    public EuResponderEngine build() {
      if (responder == null || accounts == null || clientCheck == null) {
        throw new IllegalArgumentException("responder, accounts and clientCheck are required");
      }
      if (maxAge == null || maxAhead == null || maxAge.isNegative() || maxAhead.isNegative()) {
        throw new IllegalArgumentException("timestamp window must not be negative");
      }
      if (listeners == null || clock == null || maxBodyBytes < 1) {
        throw new IllegalArgumentException(
            "listeners, clock and a positive body limit are required");
      }
      return new EuResponderEngine(this);
    }
  }
}
