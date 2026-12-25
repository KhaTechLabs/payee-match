package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.JwsVerificationException;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends UK Confirmation of Payee checks to the institutions that hold the accounts.
 *
 * <pre>{@code
 * TlsSetup tls = TlsContextBuilder.create()
 *     .pem(Path.of("transport.pem"), Path.of("transport-key.pem"))
 *     .trustPem(Path.of("scheme-ca.pem"))
 *     .build();
 * HttpClient http = HttpClient.newBuilder()
 *     .sslContext(tls.context()).sslParameters(tls.parameters())
 *     .followRedirects(HttpClient.Redirect.NEVER)
 *     .build();
 * UkCopClient client = UkCopClient.builder(http, directory, codec)
 *     .authorization(AuthorizationProvider.clientCredentials(p -> tokensFor(p, http)))
 *     .messageSigning(MessageSigning.detachedJws(signer, verifier))
 *     .build();
 * VerificationResult result = client.verify(
 *     new PayeeCheckRequest(UkAccount.of("20-00-00", "12345678"), "Jane Doe", AccountType.PERSONAL));
 * }</pre>
 *
 * <p>For each check the client finds the participant for the sort code, signs the body, sends it
 * with an access token and an interaction id, checks the signature of the answer and decodes it.
 * Within {@link Builder#deadline} it retries connection failures, timeouts, 429 and 5xx answers up
 * to {@link Builder#maxAttempts} times with a growing pause, and once more after a 401 with a new
 * token. A name check changes nothing at the other institution, so retrying it is safe; every
 * attempt carries the same interaction id and a fresh signature. After {@link
 * Builder#circuitBreaker failures in a row} a participant is not called for a while. Anything that
 * stops the check gives a result with outcome {@code NOT_POSSIBLE} and a {@link
 * VerificationFailure}; nothing about the other institution's failure is thrown.
 *
 * <p>The {@link HttpClient} is the caller's: set up mutual TLS on it and turn off redirects. Close
 * this client to stop the threads it made for {@link #verifyAsync}. Thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class UkCopClient implements PayeeVerificationClient, AutoCloseable {

  private static final System.Logger LOG = System.getLogger(UkCopClient.class.getName());
  private static final Set<String> RESTRICTED_HEADERS =
      Set.of("content-type", "accept", "authorization", "content-length", "host");

  private final HttpClient http;
  private final ParticipantDirectory directory;
  private final ClientWireCodec codec;
  private final MessageSigning signing;
  private final String signatureHeader;
  private final AuthorizationProvider authorization;
  private final String interactionIdHeader;
  private final Map<String, String> headers;
  private final Duration attemptTimeout;
  private final Duration deadline;
  private final int maxAttempts;
  private final Duration backoff;
  private final int maxResponseBytes;
  private final int breakerThreshold;
  private final Duration breakerOpenFor;
  private final VerifiedPairCache cache;
  private final List<RequesterListener> listeners;
  private final ExecutorService executor;
  private final boolean ownsExecutor;
  private final Clock clock;
  private final ConcurrentHashMap<String, CircuitBreaker> breakers = new ConcurrentHashMap<>();

  private UkCopClient(Builder b) {
    this.http = b.http;
    this.directory = b.directory;
    this.codec = b.codec;
    this.signing = b.signing;
    this.signatureHeader = b.signatureHeader;
    this.authorization = b.authorization;
    this.interactionIdHeader = b.interactionIdHeader;
    this.headers = Map.copyOf(b.headers);
    this.attemptTimeout = b.attemptTimeout;
    this.deadline = b.deadline;
    this.maxAttempts = b.maxAttempts;
    this.backoff = b.backoff;
    this.maxResponseBytes = b.maxResponseBytes;
    this.breakerThreshold = b.breakerThreshold;
    this.breakerOpenFor = b.breakerOpenFor;
    this.cache = b.cache;
    this.listeners = List.copyOf(b.listeners);
    this.clock = b.clock;
    if (b.executor != null) {
      this.executor = b.executor;
      this.ownsExecutor = false;
    } else {
      this.executor = defaultExecutor(b.asyncThreads, b.asyncQueue);
      this.ownsExecutor = true;
    }
  }

  /**
   * Starts a builder.
   *
   * @param http the HTTP client, set up with this institution's transport certificate
   * @param directory finds the participant for a sort code
   * @param codec writes requests and reads answers in the scheme's message format
   */
  public static Builder builder(
      HttpClient http, ParticipantDirectory directory, ClientWireCodec codec) {
    return new Builder(http, directory, codec);
  }

  /**
   * {@inheritDoc}
   *
   * @throws IllegalArgumentException if the request's account is not a {@link UkAccount}
   * @throws RuntimeException if the codec cannot write the request
   */
  @Override
  public VerificationResult verify(PayeeCheckRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("request must not be null");
    }
    if (!(request.account() instanceof UkAccount account)) {
      throw new IllegalArgumentException("UkCopClient only checks UK accounts");
    }
    long start = System.nanoTime();
    String interactionId = UUID.randomUUID().toString();
    VerificationResult result = null;
    if (cache != null) {
      result = cache.get(request).map(r -> r.fromCache(interactionId, since(start))).orElse(null);
    }
    if (result == null) {
      result = check(request, account, interactionId, start);
      if (cache != null) {
        cache.put(request, result);
      }
    }
    notifyListeners(result);
    return result;
  }

  @Override
  public CompletableFuture<VerificationResult> verifyAsync(PayeeCheckRequest request) {
    try {
      return CompletableFuture.supplyAsync(() -> verify(request), executor);
    } catch (RejectedExecutionException e) {
      VerificationResult busy =
          VerificationResult.failed(
              VerificationFailure.BUSY,
              Optional.empty(),
              Optional.empty(),
              UUID.randomUUID().toString(),
              0,
              Duration.ZERO);
      notifyListeners(busy);
      return CompletableFuture.completedFuture(busy);
    }
  }

  /** Whether calls to {@code participantId} are currently paused after failures. */
  public boolean isCircuitOpen(String participantId) {
    CircuitBreaker b = breakers.get(participantId);
    return b != null && b.isOpen();
  }

  /** Stops the threads this client made for {@link #verifyAsync}, if it made them. */
  @Override
  public void close() {
    if (ownsExecutor) {
      executor.shutdown();
    }
  }

  private VerificationResult check(
      PayeeCheckRequest request, UkAccount account, String interactionId, long start) {
    Optional<Participant> found;
    try {
      found = directory.find(account.sortCode());
      if (found == null) {
        found = Optional.empty();
      }
    } catch (RuntimeException e) {
      // The directory is your code; any failure means it is unavailable.
      LOG.log(
          System.Logger.Level.WARNING, "Participant directory failed: " + e.getClass().getName());
      return VerificationResult.failed(
          VerificationFailure.DIRECTORY_UNAVAILABLE,
          Optional.empty(),
          Optional.empty(),
          interactionId,
          0,
          since(start));
    }
    if (found.isEmpty()) {
      return VerificationResult.failed(
          VerificationFailure.NOT_IN_DIRECTORY,
          Optional.empty(),
          Optional.empty(),
          interactionId,
          0,
          since(start));
    }
    Participant participant = found.get();
    byte[] body = codec.encodeRequest(request);
    CircuitBreaker breaker =
        breakers.computeIfAbsent(
            participant.id(), id -> new CircuitBreaker(breakerThreshold, breakerOpenFor, clock));
    long end = start + deadline.toNanos();
    int allowed = maxAttempts;
    boolean reauthorised = false;
    int attempts = 0;
    Attempt last = null;
    while (attempts < allowed) {
      long remaining = end - System.nanoTime();
      if (remaining <= 0) {
        break;
      }
      if (!breaker.tryAcquire()) {
        if (last == null) {
          last = Attempt.stop(VerificationFailure.CIRCUIT_OPEN, Optional.empty());
        }
        break;
      }
      attempts++;
      Duration timeout = Duration.ofNanos(Math.min(attemptTimeout.toNanos(), remaining));
      last = send(participant, body, interactionId, timeout);
      switch (last.health()) {
        case UP -> breaker.onSuccess();
        case DOWN -> breaker.onFailure();
        default -> breaker.onNeutral();
      }
      if (last.response() != null) {
        return VerificationResult.answered(
            last.response(), participant.id(), interactionId, attempts, since(start));
      }
      if (last.failure() == VerificationFailure.UNAUTHORIZED && !reauthorised) {
        reauthorised = true;
        allowed++;
        try {
          authorization.invalidate(participant);
        } catch (RuntimeException e) {
          // Invalidating is best effort; the check goes on.
          LOG.log(System.Logger.Level.WARNING, "Invalidating the credential failed");
        }
        continue;
      }
      if (!last.retry() || attempts >= allowed) {
        break;
      }
      Duration pause = pause(attempts, last.retryAfter());
      if (System.nanoTime() + pause.toNanos() >= end) {
        break;
      }
      if (!sleep(pause)) {
        last = Attempt.stop(VerificationFailure.INTERRUPTED, Optional.empty());
        break;
      }
    }
    VerificationFailure failure = last == null ? VerificationFailure.TIMEOUT : last.failure();
    Optional<Problem> problem = last == null ? Optional.empty() : last.problem();
    return VerificationResult.failed(
        failure, problem, Optional.of(participant.id()), interactionId, attempts, since(start));
  }

  private enum Health {
    UP,
    DOWN,
    NEUTRAL
  }

  /** What one HTTP request gave. Exactly one of response and failure is set. */
  private record Attempt(
      PayeeCheckResponse response,
      VerificationFailure failure,
      Optional<Problem> problem,
      boolean retry,
      Optional<Duration> retryAfter,
      Health health) {

    static Attempt answer(PayeeCheckResponse r) {
      return new Attempt(r, null, Optional.empty(), false, Optional.empty(), Health.UP);
    }

    static Attempt stop(VerificationFailure f, Optional<Problem> p) {
      return new Attempt(null, f, p, false, Optional.empty(), Health.NEUTRAL);
    }

    static Attempt stop(VerificationFailure f, Optional<Problem> p, Health h) {
      return new Attempt(null, f, p, false, Optional.empty(), h);
    }

    static Attempt again(VerificationFailure f, Optional<Problem> p, Optional<Duration> after) {
      return new Attempt(null, f, p, true, after, Health.DOWN);
    }
  }

  private Attempt send(Participant p, byte[] body, String interactionId, Duration timeout) {
    HttpRequest.Builder rb =
        HttpRequest.newBuilder(p.endpoint())
            .timeout(timeout)
            .header("Content-Type", codec.requestContentType())
            .header("Accept", "application/json, application/problem+json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body));
    headers.forEach(rb::header);
    if (interactionIdHeader != null) {
      rb.header(interactionIdHeader, interactionId);
    }
    signing.sign(body).ifPresent(s -> rb.header(signatureHeader, s));
    try {
      authorization.authorization(p).ifPresent(a -> rb.header("Authorization", a));
    } catch (RuntimeException e) {
      // The credential provider is your code; any failure means there is no credential.
      LOG.log(
          System.Logger.Level.WARNING,
          "No credential for participant " + p.id() + ": " + e.getClass().getName());
      return Attempt.stop(VerificationFailure.AUTHORIZATION_FAILED, Optional.empty());
    }

    CompletableFuture<HttpResponse<byte[]>> future =
        http.sendAsync(rb.build(), new LimitedBodyHandler(maxResponseBytes));
    HttpResponse<byte[]> response;
    try {
      response = future.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      return Attempt.again(VerificationFailure.TIMEOUT, Optional.empty(), Optional.empty());
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      return Attempt.stop(VerificationFailure.INTERRUPTED, Optional.empty());
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof HttpTimeoutException) {
        return Attempt.again(VerificationFailure.TIMEOUT, Optional.empty(), Optional.empty());
      }
      if (cause instanceof LimitedBodyHandler.TooLargeException) {
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty());
      }
      if (cause instanceof IOException) {
        return Attempt.again(
            VerificationFailure.CONNECTION_FAILED, Optional.empty(), Optional.empty());
      }
      LOG.log(
          System.Logger.Level.WARNING,
          "Request to participant " + p.id() + " failed: " + cause.getClass().getName());
      return Attempt.again(
          VerificationFailure.CONNECTION_FAILED, Optional.empty(), Optional.empty());
    }
    return read(p, response);
  }

  private Attempt read(Participant p, HttpResponse<byte[]> response) {
    int status = response.statusCode();
    byte[] body = response.body() == null ? new byte[0] : response.body();
    if (status >= 200 && status < 300) {
      try {
        signing.verify(body, response.headers().firstValue(signatureHeader));
      } catch (JwsVerificationException e) {
        LOG.log(
            System.Logger.Level.WARNING,
            "Answer from participant " + p.id() + " has a bad signature: " + e.getMessage());
        return Attempt.stop(VerificationFailure.INVALID_SIGNATURE, Optional.empty(), Health.UP);
      }
      PayeeCheckResponse decoded;
      try {
        decoded = codec.decodeResponse(body);
      } catch (RuntimeException e) {
        // The codec is your code; an answer it cannot read is a failed check.
        LOG.log(
            System.Logger.Level.WARNING,
            "Answer from participant " + p.id() + " could not be read: " + e.getClass().getName());
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
      }
      if (decoded == null) {
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
      }
      return Attempt.answer(decoded);
    }
    Optional<Problem> problem = problem(status, body);
    if (status == 401 || status == 403) {
      return Attempt.stop(VerificationFailure.UNAUTHORIZED, problem, Health.UP);
    }
    if (status == 429) {
      return new Attempt(
          null,
          VerificationFailure.RATE_LIMITED,
          problem,
          true,
          retryAfter(response),
          Health.NEUTRAL);
    }
    if (status >= 500) {
      VerificationFailure f = VerificationFailure.RESPONDER_ERROR;
      boolean retry = status == 500 || status == 502 || status == 503 || status == 504;
      return retry
          ? Attempt.again(f, problem, retryAfter(response))
          : Attempt.stop(f, problem, Health.DOWN);
    }
    return Attempt.stop(VerificationFailure.REJECTED, problem, Health.UP);
  }

  private Optional<Problem> problem(int status, byte[] body) {
    if (status < 400 || status > 599) {
      return Optional.empty();
    }
    try {
      Optional<Problem> decoded = codec.decodeProblem(status, body);
      if (decoded != null && decoded.isPresent()) {
        return decoded;
      }
    } catch (RuntimeException e) {
      // The codec is your code; fall back to the status alone.
      LOG.log(
          System.Logger.Level.DEBUG, "Problem body could not be read: " + e.getClass().getName());
    }
    return Optional.of(Problem.of(status, "HTTP " + status));
  }

  private static Optional<Duration> retryAfter(HttpResponse<?> response) {
    Optional<String> value = response.headers().firstValue("Retry-After");
    if (value.isEmpty()) {
      return Optional.empty();
    }
    try {
      long seconds = Long.parseLong(value.get().strip());
      return seconds < 0 ? Optional.empty() : Optional.of(Duration.ofSeconds(seconds));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  private Duration pause(int attempt, Optional<Duration> retryAfter) {
    if (retryAfter.isPresent()) {
      return retryAfter.get();
    }
    long base = backoff.toNanos() << Math.min(attempt - 1, 10);
    if (base <= 0) {
      return Duration.ZERO;
    }
    long jittered = base / 2 + ThreadLocalRandom.current().nextLong(base / 2 + 1);
    return Duration.ofNanos(jittered);
  }

  private static boolean sleep(Duration pause) {
    if (pause.isZero()) {
      return true;
    }
    try {
      Thread.sleep(pause.toMillis(), pause.toNanosPart() % 1_000_000);
      return true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private void notifyListeners(VerificationResult result) {
    for (RequesterListener l : listeners) {
      try {
        l.onResult(result);
      } catch (RuntimeException e) {
        // A listener must never break a check.
        LOG.log(
            System.Logger.Level.WARNING, "Requester listener failed: " + e.getClass().getName());
      }
    }
  }

  private static Duration since(long startNanos) {
    return Duration.ofNanos(System.nanoTime() - startNanos);
  }

  private static ExecutorService defaultExecutor(int threads, int queue) {
    AtomicInteger n = new AtomicInteger();
    return new ThreadPoolExecutor(
        threads,
        threads,
        60,
        TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(queue),
        r -> {
          Thread t = new Thread(r, "payeematch-requester-" + n.incrementAndGet());
          t.setDaemon(true);
          return t;
        },
        new ThreadPoolExecutor.AbortPolicy());
  }

  /** Builder for {@link UkCopClient}. */
  public static final class Builder {

    private final HttpClient http;
    private final ParticipantDirectory directory;
    private final ClientWireCodec codec;
    private final Map<String, String> headers = new LinkedHashMap<>();
    private final List<RequesterListener> listeners = new ArrayList<>();
    private MessageSigning signing;
    private String signatureHeader = "x-jws-signature";
    private AuthorizationProvider authorization = AuthorizationProvider.none();
    private String interactionIdHeader = "x-fapi-interaction-id";
    private Duration attemptTimeout = Duration.ofSeconds(3);
    private Duration deadline = Duration.ofSeconds(5);
    private int maxAttempts = 2;
    private Duration backoff = Duration.ofMillis(100);
    private int maxResponseBytes = 64 * 1024;
    private int breakerThreshold = 5;
    private Duration breakerOpenFor = Duration.ofSeconds(30);
    private VerifiedPairCache cache;
    private ExecutorService executor;
    private int asyncThreads = 16;
    private int asyncQueue = 1_000;
    private Clock clock = Clock.systemUTC();

    private Builder(HttpClient http, ParticipantDirectory directory, ClientWireCodec codec) {
      if (http == null || directory == null || codec == null) {
        throw new IllegalArgumentException("http, directory and codec are required");
      }
      this.http = http;
      this.directory = directory;
      this.codec = codec;
    }

    /**
     * How message bodies are signed and answers checked. Required: pass {@link
     * MessageSigning#none()} explicitly if the scheme or gateway does not sign.
     */
    public Builder messageSigning(MessageSigning value) {
      if (value == null) {
        throw new IllegalArgumentException("messageSigning must not be null");
      }
      this.signing = value;
      return this;
    }

    /** Header carrying the detached signature; default {@code x-jws-signature}. */
    public Builder signatureHeader(String name) {
      this.signatureHeader = headerName(name, "signatureHeader");
      return this;
    }

    /** Source of the {@code Authorization} header; default none. */
    public Builder authorization(AuthorizationProvider value) {
      if (value == null) {
        throw new IllegalArgumentException("authorization must not be null");
      }
      this.authorization = value;
      return this;
    }

    /**
     * Header carrying a random id that is the same for every attempt of one check; default {@code
     * x-fapi-interaction-id}. {@code null} sends none.
     */
    public Builder interactionIdHeader(String name) {
      this.interactionIdHeader = name == null ? null : headerName(name, "interactionIdHeader");
      return this;
    }

    /** A fixed header sent with every request, for example a participant id the scheme asks for. */
    public Builder header(String name, String value) {
      String n = headerName(name, "header");
      if (RESTRICTED_HEADERS.contains(n.toLowerCase(Locale.ROOT))) {
        throw new IllegalArgumentException(n + " is set by the client");
      }
      if (value == null) {
        throw new IllegalArgumentException("header value must not be null");
      }
      headers.put(n, value);
      return this;
    }

    /** Longest wait for one attempt; default 3 seconds. */
    public Builder attemptTimeout(Duration value) {
      this.attemptTimeout = positive(value, "attemptTimeout");
      return this;
    }

    /** Longest time for the whole check, retries included; default 5 seconds. */
    public Builder deadline(Duration value) {
      this.deadline = positive(value, "deadline");
      return this;
    }

    /** Most HTTP requests per check, not counting the one retry after a 401; default 2. */
    public Builder maxAttempts(int value) {
      if (value < 1) {
        throw new IllegalArgumentException("maxAttempts must be at least 1");
      }
      this.maxAttempts = value;
      return this;
    }

    /** First pause before a retry; it doubles after each attempt, with jitter. Default 100 ms. */
    public Builder backoff(Duration value) {
      if (value == null || value.isNegative()) {
        throw new IllegalArgumentException("backoff must not be negative");
      }
      this.backoff = value;
      return this;
    }

    /** Largest answer body read; default 64 KiB. */
    public Builder maxResponseBytes(int value) {
      if (value < 1) {
        throw new IllegalArgumentException("maxResponseBytes must be positive");
      }
      this.maxResponseBytes = value;
      return this;
    }

    /**
     * Stop calling a participant after {@code failures} failed attempts in a row (timeouts,
     * connection failures, 5xx) and try again after {@code openFor}. Default 5 and 30 seconds.
     */
    public Builder circuitBreaker(int failures, Duration openFor) {
      if (failures < 1) {
        throw new IllegalArgumentException("failures must be at least 1");
      }
      this.breakerThreshold = failures;
      this.breakerOpenFor = positive(openFor, "openFor");
      return this;
    }

    /** Reuses recent answers; off by default. See {@link VerifiedPairCache}. */
    public Builder verifiedPairCache(VerifiedPairCache value) {
      this.cache = value;
      return this;
    }

    /** Adds a listener told about every finished check. */
    public Builder listener(RequesterListener value) {
      if (value == null) {
        throw new IllegalArgumentException("listener must not be null");
      }
      listeners.add(value);
      return this;
    }

    /**
     * Executor for {@link UkCopClient#verifyAsync}; it is not shut down by {@link
     * UkCopClient#close()}. On Java 21 a virtual-thread executor suits well. By default the client
     * makes its own pool (see {@link #asyncPool}).
     */
    public Builder executor(ExecutorService value) {
      this.executor = value;
      return this;
    }

    /**
     * Size of the client's own pool for {@link UkCopClient#verifyAsync}: threads and waiting
     * checks; default 16 and 1,000. When both are full, checks end at once with {@link
     * VerificationFailure#BUSY}.
     */
    public Builder asyncPool(int threads, int queue) {
      if (threads < 1 || queue < 1) {
        throw new IllegalArgumentException("threads and queue must be positive");
      }
      this.asyncThreads = threads;
      this.asyncQueue = queue;
      return this;
    }

    /** Clock for the circuit breaker; for tests. */
    public Builder clock(Clock value) {
      if (value == null) {
        throw new IllegalArgumentException("clock must not be null");
      }
      this.clock = value;
      return this;
    }

    /** Builds the client. */
    public UkCopClient build() {
      if (signing == null) {
        throw new IllegalStateException(
            "messageSigning is required; use MessageSigning.none() if answers are not signed");
      }
      if (attemptTimeout.compareTo(deadline) > 0) {
        attemptTimeout = deadline;
      }
      return new UkCopClient(this);
    }

    private static String headerName(String name, String what) {
      if (name == null || name.isBlank()) {
        throw new IllegalArgumentException(what + " must not be blank");
      }
      for (int i = 0; i < name.length(); i++) {
        char c = name.charAt(i);
        if (c <= 0x20 || c >= 0x7f || c == ':') {
          throw new IllegalArgumentException(what + " is not a valid header name");
        }
      }
      return name;
    }

    private static Duration positive(Duration value, String name) {
      if (value == null || value.isNegative() || value.isZero()) {
        throw new IllegalArgumentException(name + " must be positive");
      }
      return value;
    }
  }
}
