package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.SchemeException;
import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.protocol.uk.UkCopResponder;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier.VerifiedSignature;
import com.khatechlabs.payeematch.security.jws.JwsVerificationException;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Answers one Confirmation of Payee request from its raw parts, independent of any web framework:
 * authenticates the requester, applies the request gate, verifies the message signature and that
 * its key belongs to the requester, decodes the body, looks the account up within the time budget,
 * matches the name, encodes and signs the answer, and tells the listeners.
 *
 * <p>Every failure becomes an RFC 9457 problem; no exception escapes {@link #handle}. Names and
 * bodies are never logged. The Spring Boot starter wires this class to an HTTP endpoint; other
 * frameworks can call it the same way. Instances are immutable and thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class ResponderEngine {

  private static final Logger LOG = LoggerFactory.getLogger(ResponderEngine.class);

  /**
   * A request as received.
   *
   * @param body the body, at most {@link #maxBodyBytes()} + 1 bytes; read no further
   * @param signature the message signature header, if present
   * @param authorization the {@code Authorization} header, if present
   * @param clientCertificate the client certificate of the TLS connection, if any
   * @param forwardedClientId the requester as named by the gateway in {@code proxy} mode, if any
   */
  @SuppressWarnings("ArrayRecordComponent") // Carries raw bytes; never compared or hashed.
  public record Inbound(
      byte[] body,
      Optional<String> signature,
      Optional<String> authorization,
      Optional<X509Certificate> clientCertificate,
      Optional<String> forwardedClientId) {

    /** Validates. */
    public Inbound {
      body = body == null ? new byte[0] : body;
      signature = signature == null ? Optional.empty() : signature;
      authorization = authorization == null ? Optional.empty() : authorization;
      clientCertificate = clientCertificate == null ? Optional.empty() : clientCertificate;
      forwardedClientId = forwardedClientId == null ? Optional.empty() : forwardedClientId;
    }

    /** A request with only a body. */
    public static Inbound of(byte[] body) {
      return new Inbound(
          body, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Returns a copy with a message signature. */
    public Inbound withSignature(String value) {
      return new Inbound(
          body, Optional.ofNullable(value), authorization, clientCertificate, forwardedClientId);
    }

    /** Returns a copy with an {@code Authorization} header. */
    public Inbound withAuthorization(String value) {
      return new Inbound(
          body, signature, Optional.ofNullable(value), clientCertificate, forwardedClientId);
    }

    /** Returns a copy with a client certificate. */
    public Inbound withClientCertificate(X509Certificate value) {
      return new Inbound(
          body, signature, authorization, Optional.ofNullable(value), forwardedClientId);
    }

    /** Returns a copy with the requester named by the gateway. */
    public Inbound withForwardedClientId(String value) {
      return new Inbound(
          body, signature, authorization, clientCertificate, Optional.ofNullable(value));
    }
  }

  /**
   * The answer to send.
   *
   * @param status HTTP status
   * @param contentType media type of the body
   * @param body the body
   * @param headers further headers, such as the message signature
   */
  @SuppressWarnings("ArrayRecordComponent") // Carries raw bytes; never compared or hashed.
  public record Outbound(int status, String contentType, byte[] body, Map<String, String> headers) {
    /** Copies the headers. */
    public Outbound {
      headers = Map.copyOf(headers);
    }
  }

  private final UkCopResponder responder;
  private final UkAccountDirectory directory;
  private final WireCodec codec;
  private final ResponderMode mode;
  private final AccessTokenVerifier tokens;
  private final MessageSigning signing;
  private final SignerCheck signerCheck;
  private final String signatureHeader;
  private final RequestGate gate;
  private final List<ResponderListener> listeners;
  private final AccountPseudonymiser pseudonymiser;
  private final ExecutorService lookupExecutor;
  private final Duration lookupTimeout;
  private final int maxBodyBytes;
  private final Clock clock;

  private ResponderEngine(Builder b) {
    this.responder = b.responder;
    this.directory = b.directory;
    this.codec = b.codec;
    this.mode = b.mode;
    this.tokens = b.tokens;
    this.signing = b.signing;
    this.signerCheck = b.signerCheck;
    this.signatureHeader = b.signatureHeader;
    this.gate = b.gate;
    this.listeners = List.copyOf(b.listeners);
    this.pseudonymiser = b.pseudonymiser;
    this.lookupExecutor = b.lookupExecutor;
    this.lookupTimeout = b.lookupTimeout;
    this.maxBodyBytes = b.maxBodyBytes;
    this.clock = b.clock;
  }

  /** Starts a builder. */
  public static Builder builder(
      UkCopResponder responder, UkAccountDirectory directory, WireCodec codec) {
    return new Builder(responder, directory, codec);
  }

  /** Largest body accepted, in bytes. */
  public int maxBodyBytes() {
    return maxBodyBytes;
  }

  /** The mode this engine runs in. */
  public ResponderMode mode() {
    return mode;
  }

  /** Answers {@code in}. Never throws. */
  public Outbound handle(Inbound in) {
    Instant start = clock.instant();
    long startNanos = System.nanoTime();
    Trace trace = new Trace();
    Outbound out;
    try {
      out = process(in, trace);
    } catch (RuntimeException e) {
      // Top-level boundary: an unexpected failure becomes a 500 that leaks nothing.
      LOG.error("Payee check failed unexpectedly: {}", e.getClass().getName());
      trace.problem = ResponderProblems.internalError();
      out = problem(trace.problem, Map.of());
    }
    notify(
        new CheckRecord(
            start,
            trace.clientId,
            out.status(),
            trace.response.map(PayeeCheckResponse::outcome),
            trace.response.flatMap(PayeeCheckResponse::reasonCode),
            trace.accountReference,
            Optional.ofNullable(trace.problem).map(Problem::title),
            Duration.ofNanos(System.nanoTime() - startNanos)));
    return out;
  }

  /** What is known about a request so far, for the check record. */
  private static final class Trace {
    Optional<String> clientId = Optional.empty();
    Optional<String> accountReference = Optional.empty();
    Optional<PayeeCheckResponse> response = Optional.empty();
    Problem problem;
  }

  private Outbound process(Inbound in, Trace trace) {
    if (mode == ResponderMode.DIRECT) {
      if (in.clientCertificate().isEmpty()) {
        return fail(trace, ResponderProblems.unauthorized("Client certificate is required"));
      }
      Optional<String> token = bearer(in.authorization());
      if (token.isEmpty()) {
        return fail(trace, ResponderProblems.unauthorized("Bearer token is required"));
      }
      Optional<String> client = tokens.verify(token.get(), in.clientCertificate().get());
      if (client == null || client.isEmpty()) {
        return fail(trace, ResponderProblems.unauthorized("Access token is not valid"));
      }
      trace.clientId = client;
    } else {
      trace.clientId = in.forwardedClientId().filter(s -> !s.isBlank());
    }

    if (!gate.tryEnter(trace.clientId)) {
      return fail(trace, ResponderProblems.tooManyRequests());
    }
    if (in.body().length > maxBodyBytes) {
      return fail(trace, ResponderProblems.tooLarge(maxBodyBytes));
    }
    Optional<VerifiedSignature> verified;
    try {
      verified = signing.verify(in.body(), in.signature());
    } catch (JwsVerificationException e) {
      // The verifier's messages name the failed check and never contain the body.
      return fail(trace, ResponderProblems.invalidSignature(e.getMessage()));
    }
    if (verified.isPresent() && !signerCheck.allows(trace.clientId, verified.get())) {
      LOG.warn(
          "Request from {} was signed with key {}, which is not theirs",
          trace.clientId.orElse("an unnamed requester"),
          verified.get().kid());
      return fail(
          trace, ResponderProblems.forbidden("Signing key does not belong to the requester"));
    }

    PayeeCheckRequest request;
    try {
      request = codec.decodeRequest(in.body());
    } catch (SchemeException e) {
      return fail(trace, e.problem());
    }
    if (!(request.account() instanceof UkAccount account)) {
      return fail(trace, ResponderProblems.malformed("Only UK accounts are supported").problem());
    }
    if (pseudonymiser != null) {
      trace.accountReference = Optional.of(pseudonymiser.reference(account));
    }

    AccountLookup lookup;
    try {
      lookup = lookup(account);
    } catch (LookupFailure e) {
      return fail(trace, e.problem);
    }

    PayeeCheckResponse response;
    try {
      response = responder.respond(request, lookup);
    } catch (SchemeException e) {
      return fail(trace, e.problem());
    }
    trace.response = Optional.of(response);
    return signed(200, codec.responseContentType(), codec.encodeResponse(response), Map.of());
  }

  /** A lookup that did not produce an answer. */
  private static final class LookupFailure extends Exception {
    private static final long serialVersionUID = 1L;

    @SuppressWarnings("serial") // Never serialised.
    final Problem problem;

    LookupFailure(Problem problem) {
      super(problem.title(), null, false, false);
      this.problem = problem;
    }
  }

  private AccountLookup lookup(UkAccount account) throws LookupFailure {
    if (lookupExecutor == null) {
      try {
        return checked(directory.find(account));
      } catch (RuntimeException e) {
        // The account directory is your code; any failure is an internal error.
        LOG.error("Account lookup failed: {}", e.getClass().getName());
        throw new LookupFailure(ResponderProblems.internalError());
      }
    }
    Future<AccountLookup> future;
    try {
      future = lookupExecutor.submit(() -> directory.find(account));
    } catch (RejectedExecutionException e) {
      throw new LookupFailure(ResponderProblems.unavailable("Responder is busy"));
    }
    try {
      return checked(future.get(lookupTimeout.toNanos(), TimeUnit.NANOSECONDS));
    } catch (TimeoutException e) {
      future.cancel(true);
      LOG.warn("Account lookup exceeded {} ms", lookupTimeout.toMillis());
      throw new LookupFailure(ResponderProblems.unavailable("Account lookup timed out"));
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      throw new LookupFailure(ResponderProblems.unavailable("Request was interrupted"));
    } catch (ExecutionException e) {
      Throwable cause = e.getCause() == null ? e : e.getCause();
      LOG.error("Account lookup failed: {}", cause.getClass().getName());
      throw new LookupFailure(ResponderProblems.internalError());
    }
  }

  private static AccountLookup checked(AccountLookup lookup) throws LookupFailure {
    if (lookup == null) {
      LOG.error("Account directory returned null");
      throw new LookupFailure(ResponderProblems.internalError());
    }
    return lookup;
  }

  private static Optional<String> bearer(Optional<String> authorization) {
    if (authorization.isEmpty()) {
      return Optional.empty();
    }
    String value = authorization.get().strip();
    if (value.length() <= 7 || !value.substring(0, 7).toLowerCase(Locale.ROOT).equals("bearer ")) {
      return Optional.empty();
    }
    String token = value.substring(7).strip();
    return token.isEmpty() ? Optional.empty() : Optional.of(token);
  }

  private Outbound fail(Trace trace, Problem problem) {
    trace.problem = problem;
    Map<String, String> headers =
        problem.status() == 401
            ? Map.of("WWW-Authenticate", "Bearer")
            : problem.status() == 503 ? Map.of("Retry-After", "1") : Map.of();
    return problem(problem, headers);
  }

  private Outbound problem(Problem problem, Map<String, String> headers) {
    byte[] body;
    try {
      body = codec.encodeProblem(problem);
    } catch (RuntimeException e) {
      // The codec is your code; without a body the problem is sent with its status alone.
      LOG.error("Problem encoding failed: {}", e.getClass().getName());
      body = new byte[0];
    }
    return signed(problem.status(), codec.problemContentType(), body, headers);
  }

  private Outbound signed(int status, String contentType, byte[] body, Map<String, String> extra) {
    Map<String, String> headers = new LinkedHashMap<>(extra);
    signing.sign(body).ifPresent(s -> headers.put(signatureHeader, s));
    return new Outbound(status, contentType, body, headers);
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

  /** Builder for {@link ResponderEngine}. */
  public static final class Builder {
    private final UkCopResponder responder;
    private final UkAccountDirectory directory;
    private final WireCodec codec;
    private ResponderMode mode;
    private AccessTokenVerifier tokens;
    private MessageSigning signing = MessageSigning.none();
    private SignerCheck signerCheck;
    private String signatureHeader = "x-jws-signature";
    private RequestGate gate = RequestGate.open();
    private List<ResponderListener> listeners = List.of();
    private AccountPseudonymiser pseudonymiser;
    private ExecutorService lookupExecutor;
    private Duration lookupTimeout = Duration.ofSeconds(2);
    private int maxBodyBytes = 16 * 1024;
    private Clock clock = Clock.systemUTC();

    private Builder(UkCopResponder responder, UkAccountDirectory directory, WireCodec codec) {
      if (responder == null || directory == null || codec == null) {
        throw new IllegalArgumentException("responder, directory and codec are required");
      }
      this.responder = responder;
      this.directory = directory;
      this.codec = codec;
    }

    /** How the responder is reached. Required. */
    public Builder mode(ResponderMode value) {
      this.mode = value;
      return this;
    }

    /** Checks access tokens; required in {@link ResponderMode#DIRECT} mode. */
    public Builder accessTokenVerifier(AccessTokenVerifier value) {
      this.tokens = value;
      return this;
    }

    /** Message signatures; default none. */
    public Builder messageSigning(MessageSigning value) {
      this.signing = value;
      return this;
    }

    /**
     * Who may sign with which key; required when {@link #messageSigning} checks signatures. Use
     * {@link SignerCheck#keyOwner} or {@link SignerCheck#header}, or {@link
     * SignerCheck#anySigner()} if a gateway in front makes this check.
     */
    public Builder signerCheck(SignerCheck value) {
      this.signerCheck = value;
      return this;
    }

    /** Name of the header carrying the signature; default {@code x-jws-signature}. */
    public Builder signatureHeader(String value) {
      this.signatureHeader = value;
      return this;
    }

    /** Rate limiting; default lets every request through. */
    public Builder requestGate(RequestGate value) {
      this.gate = value;
      return this;
    }

    /** Listeners told about every request. */
    public Builder listeners(List<ResponderListener> value) {
      this.listeners = value;
      return this;
    }

    /** Adds a keyed hash of the account to check records. Off unless set. */
    public Builder pseudonymiser(AccountPseudonymiser value) {
      this.pseudonymiser = value;
      return this;
    }

    /**
     * Runs account lookups on {@code executor} and abandons those that take longer than {@code
     * timeout}. Without an executor, lookups run on the request thread with no time limit. The
     * caller owns the executor and shuts it down.
     */
    public Builder lookupExecutor(ExecutorService executor, Duration timeout) {
      if (executor == null || timeout == null || timeout.isNegative() || timeout.isZero()) {
        throw new IllegalArgumentException("executor and a positive timeout are required");
      }
      this.lookupExecutor = executor;
      this.lookupTimeout = timeout;
      return this;
    }

    /** Largest body accepted; default 16 KiB. */
    public Builder maxBodyBytes(int value) {
      this.maxBodyBytes = value;
      return this;
    }

    /** Clock for check records; for tests. */
    public Builder clock(Clock value) {
      this.clock = value;
      return this;
    }

    /**
     * Builds the engine.
     *
     * @throws IllegalStateException if the mode is missing, or direct mode lacks a token verifier,
     *     or signatures are checked without a {@link SignerCheck}
     */
    public ResponderEngine build() {
      if (mode == null) {
        throw new IllegalStateException("A responder mode (direct or proxy) is required");
      }
      if (mode == ResponderMode.DIRECT && tokens == null) {
        throw new IllegalStateException("Direct mode needs an AccessTokenVerifier");
      }
      if (signing == null || gate == null || listeners == null || clock == null) {
        throw new IllegalStateException("signing, gate, listeners and clock must not be null");
      }
      if (signing.verifiesSignatures() && signerCheck == null) {
        throw new IllegalStateException(
            "Message signing needs a SignerCheck that ties signing keys to requesters:"
                + " SignerCheck.keyOwner(...) or SignerCheck.header(...), or"
                + " SignerCheck.anySigner() if a gateway in front makes this check");
      }
      if (signatureHeader == null || signatureHeader.isBlank()) {
        throw new IllegalStateException("signature header must not be blank");
      }
      if (maxBodyBytes <= 0) {
        throw new IllegalStateException("maxBodyBytes must be positive");
      }
      return new ResponderEngine(this);
    }
  }
}
