package com.khatechlabs.payeematch.requester;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EdsEnvironment;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.EpcVopCodec;
import com.khatechlabs.payeematch.protocol.eu.EpcVopResponder;
import com.khatechlabs.payeematch.protocol.eu.SepaCharacters;
import com.khatechlabs.payeematch.protocol.eu.VopAnswer;
import com.khatechlabs.payeematch.protocol.eu.VopCheck;
import com.khatechlabs.payeematch.protocol.eu.VopEndpoint;
import com.khatechlabs.payeematch.protocol.eu.VopErrorCode;
import com.khatechlabs.payeematch.protocol.eu.VopException;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopTimestamp;
import com.khatechlabs.payeematch.protocol.eu.VopWire;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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
import java.util.function.Consumer;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends EU Verification Of Payee checks to the PSPs that hold the payees' accounts, under the EPC
 * VOP inter-PSP API specification (EPC103-24 v1.1.1). Needs {@code jackson-databind} on the class
 * path.
 *
 * <pre>{@code
 * TlsSetup tls = TlsContextBuilder.create()
 *     .pem(Path.of("qwac.pem"), Path.of("qwac-key.pem"))
 *     .trustPem(Path.of("eu-trusted-cas.pem"))
 *     .build();
 * HttpClient http = HttpClient.newBuilder()
 *     .sslContext(tls.context()).sslParameters(tls.parameters())
 *     .followRedirects(HttpClient.Redirect.NEVER)
 *     .build();
 * EpcVopClient client = EpcVopClient.builder(http, directory, Bic.parse("BNPAFRPP"))
 *     .bicResolver(IbanBicResolver.byPrefix(bankCodes))
 *     .build();
 * EuVerificationResult result = client.verify(
 *     EuPayeeCheck.name(Iban.parse("DE89 3704 0044 0532 0130 00"), "Jürgen Müller"));
 * }</pre>
 *
 * <p>For each check the client finds the payee's PSP (the BIC given with the check, or else from
 * the {@link IbanBicResolver}), reads its endpoint from the EPC Directory Service copy, sends the
 * request with an {@code X-Request-ID} and {@code X-Request-Timestamp}, and checks the answer
 * against the specification: a name check must get a name result, a close match must carry the name
 * held, and the answer must echo the request id if it carries one. An identification-code check is
 * only sent to a PSP that lists the code's scheme in the directory.
 *
 * <p>The scheme authenticates both sides with mutual TLS and a PSD2 qualified website
 * authentication certificate (QWAC); there is no message signing and no access token. Within {@link
 * Builder#deadline} (5 seconds by default, the scheme's limit) the client retries connection
 * failures, timeouts, 429 and 5xx answers up to {@link Builder#maxAttempts} times, with the same
 * request id and a fresh timestamp. After {@link Builder#circuitBreaker failures in a row} a PSP is
 * not called for a while. Anything that stops the check gives a result with outcome {@code
 * NOT_POSSIBLE} and a {@link VerificationFailure}; nothing about the other PSP's failure is thrown.
 *
 * <p>The {@link HttpClient} is the caller's: set up mutual TLS with the QWAC on it and turn off
 * redirects. Close this client to stop the threads it made for {@link #verifyAsync}. Thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class EpcVopClient implements EuPayeeVerificationClient, AutoCloseable {

  private static final System.Logger LOG = System.getLogger(EpcVopClient.class.getName());

  private static final JsonMapper MAPPER =
      JsonMapper.builder()
          .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .changeDefaultPropertyInclusion(
              incl -> JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, null))
          .build();

  private final HttpClient http;
  private final EpcDirectory directory;
  private final Bic ownBic;
  private final IbanBicResolver resolver;
  private final Optional<URI> gateway;
  private final Duration attemptTimeout;
  private final Duration deadline;
  private final int maxAttempts;
  private final Duration backoff;
  private final int maxResponseBytes;
  private final int breakerThreshold;
  private final Duration breakerOpenFor;
  private final List<Consumer<EuVerificationResult>> listeners;
  private final ExecutorService executor;
  private final boolean ownsExecutor;
  private final Clock clock;
  private final EdsEnvironment environment;
  private final Set<String> characterAgreements;
  private final ConcurrentHashMap<String, CircuitBreaker> breakers = new ConcurrentHashMap<>();

  private EpcVopClient(Builder b) {
    this.http = b.http;
    this.directory = b.directory;
    this.ownBic = b.ownBic;
    this.resolver = b.resolver;
    this.gateway = Optional.ofNullable(b.gateway);
    this.attemptTimeout = b.attemptTimeout;
    this.deadline = b.deadline;
    this.maxAttempts = b.maxAttempts;
    this.backoff = b.backoff;
    this.maxResponseBytes = b.maxResponseBytes;
    this.breakerThreshold = b.breakerThreshold;
    this.breakerOpenFor = b.breakerOpenFor;
    this.listeners = List.copyOf(b.listeners);
    this.clock = b.clock;
    this.environment = b.environment;
    this.characterAgreements = Set.copyOf(b.characterAgreements);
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
   * @param http the HTTP client, set up with this PSP's QWAC for mutual TLS
   * @param directory this PSP's copy of the EPC Directory Service
   * @param ownBic this PSP's BIC, sent as the requesting agent
   */
  public static Builder builder(HttpClient http, EpcDirectory directory, Bic ownBic) {
    return new Builder(http, directory, ownBic);
  }

  /**
   * {@inheritDoc}
   *
   * @throws IllegalArgumentException if {@code check} is null
   */
  @Override
  public EuVerificationResult verify(EuPayeeCheck check) {
    if (check == null) {
      throw new IllegalArgumentException("check must not be null");
    }
    long start = System.nanoTime();
    UUID requestId = UUID.randomUUID();
    EuVerificationResult result = check(check, requestId, start);
    notifyListeners(result);
    return result;
  }

  @Override
  public CompletableFuture<EuVerificationResult> verifyAsync(EuPayeeCheck check) {
    try {
      return CompletableFuture.supplyAsync(() -> verify(check), executor);
    } catch (RejectedExecutionException e) {
      EuVerificationResult busy =
          EuVerificationResult.failed(
              VerificationFailure.BUSY,
              Optional.empty(),
              Optional.empty(),
              UUID.randomUUID(),
              0,
              Duration.ZERO);
      notifyListeners(busy);
      return CompletableFuture.completedFuture(busy);
    }
  }

  /** Whether calls to the PSP with this BIC are currently paused after failures. */
  public boolean isCircuitOpen(Bic bic) {
    CircuitBreaker b = breakers.get(bic.bic11());
    return b != null && b.isOpen();
  }

  /** Stops the threads this client made for {@link #verifyAsync}, if it made them. */
  @Override
  public void close() {
    if (ownsExecutor) {
      executor.shutdown();
    }
  }

  private EuVerificationResult check(EuPayeeCheck check, UUID requestId, long start) {
    Optional<Bic> bic;
    Optional<VopParticipant> found;
    try {
      bic = check.payeeBic().isPresent() ? check.payeeBic() : resolver.find(check.iban());
      bic = bic == null ? Optional.empty() : bic;
      found = bic.isEmpty() ? Optional.empty() : directory.participant(bic.get());
      found = found == null ? Optional.empty() : found;
    } catch (RuntimeException e) {
      // The directory and the resolver are your code; any failure means the directory is
      // unavailable.
      LOG.log(System.Logger.Level.WARNING, "EPC directory failed: " + e.getClass().getName());
      return fail(VerificationFailure.DIRECTORY_UNAVAILABLE, Optional.empty(), requestId, 0, start);
    }
    if (found.isEmpty()) {
      return fail(VerificationFailure.NOT_IN_DIRECTORY, bic, requestId, 0, start);
    }
    VopParticipant participant = found.get();
    Instant now = clock.instant();
    LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
    if (!participant.canRespond() || !participant.isActiveOn(today)) {
      return fail(VerificationFailure.NOT_IN_DIRECTORY, bic, requestId, 0, start);
    }
    List<URI> targets =
        gateway.isPresent()
            ? List.of(gateway.get())
            : participant.addresses(environment, VopEndpoint.CURRENT_VERSION, now, bic.get());
    if (targets.isEmpty()) {
      return fail(VerificationFailure.NOT_IN_DIRECTORY, bic, requestId, 0, start);
    }
    if (check.identifier().isPresent()
        && !participant.supportsScheme(check.identifier().get().scheme(), today)) {
      return fail(VerificationFailure.NOT_SUPPORTED, bic, requestId, 0, start);
    }
    Bic payeeBic = bic.get();
    VopCheck first =
        new VopCheck(
            requestId,
            clock.instant().atOffset(ZoneOffset.UTC),
            check.iban(),
            check.name().map(n -> outgoingName(n, participant, payeeBic)),
            check.identifier(),
            payeeBic,
            ownBic,
            check.accountInformation());
    byte[] body = MAPPER.writeValueAsBytes(EpcVopCodec.encodeRequest(first));
    int address = 0;
    CircuitBreaker breaker =
        breakers.computeIfAbsent(
            participant.bic().bic11(),
            id -> new CircuitBreaker(breakerThreshold, breakerOpenFor, clock));
    long end = start + deadline.toNanos();
    int attempts = 0;
    Attempt last = null;
    while (attempts < maxAttempts) {
      long remaining = end - System.nanoTime();
      if (remaining <= 0) {
        break;
      }
      if (!breaker.tryAcquire()) {
        if (last == null) {
          last = Attempt.stop(VerificationFailure.CIRCUIT_OPEN, Optional.empty(), Health.NEUTRAL);
        }
        break;
      }
      attempts++;
      Duration timeout = Duration.ofNanos(Math.min(attemptTimeout.toNanos(), remaining));
      last =
          send(
              targets.get(address),
              payeeBic,
              body,
              requestId,
              check.name().isPresent(),
              hasAgreement(participant, payeeBic),
              timeout);
      switch (last.health()) {
        case UP -> breaker.onSuccess();
        case DOWN -> breaker.onFailure();
        default -> breaker.onNeutral();
      }
      if (last.answer() != null) {
        return EuVerificationResult.answered(
            last.answer(), payeeBic, requestId, attempts, since(start));
      }
      if (!last.retry() || attempts >= maxAttempts) {
        break;
      }
      if (last.health() == Health.DOWN && address + 1 < targets.size()) {
        address++; // the backup address, if the directory lists one
      }
      Duration pause = pause(attempts, last.retryAfter());
      if (System.nanoTime() + pause.toNanos() >= end) {
        break;
      }
      if (!sleep(pause)) {
        last = Attempt.stop(VerificationFailure.INTERRUPTED, Optional.empty(), Health.NEUTRAL);
        break;
      }
    }
    VerificationFailure failure = last == null ? VerificationFailure.TIMEOUT : last.failure();
    Optional<VopErrorCode> code = last == null ? Optional.empty() : last.errorCode();
    return EuVerificationResult.failed(
        failure, code, Optional.of(payeeBic), requestId, attempts, since(start));
  }

  /**
   * The name as it is sent: converted to the basic Latin set unless the payee's PSP is one this PSP
   * has agreed to exchange other characters with.
   */
  private String outgoingName(String name, VopParticipant participant, Bic payeeBic) {
    if (hasAgreement(participant, payeeBic) || SepaCharacters.isBasic(name)) {
      return name;
    }
    return SepaCharacters.toBasic(name, EpcVopResponder.NAME_MAX);
  }

  /** Whether this PSP has agreed with the payee's PSP to exchange characters beyond basic Latin. */
  private boolean hasAgreement(VopParticipant participant, Bic payeeBic) {
    return characterAgreements.contains(participant.bic().bic11())
        || characterAgreements.contains(payeeBic.bic11());
  }

  private EuVerificationResult fail(
      VerificationFailure failure, Optional<Bic> bic, UUID requestId, int attempts, long start) {
    return EuVerificationResult.failed(
        failure, Optional.empty(), bic, requestId, attempts, since(start));
  }

  private enum Health {
    UP,
    DOWN,
    NEUTRAL
  }

  /** What one HTTP request gave. Exactly one of answer and failure is set. */
  private record Attempt(
      VopAnswer answer,
      VerificationFailure failure,
      Optional<VopErrorCode> errorCode,
      boolean retry,
      Optional<Duration> retryAfter,
      Health health) {

    static Attempt answer(VopAnswer a) {
      return new Attempt(a, null, Optional.empty(), false, Optional.empty(), Health.UP);
    }

    static Attempt stop(VerificationFailure f, Optional<VopErrorCode> c, Health h) {
      return new Attempt(null, f, c, false, Optional.empty(), h);
    }

    static Attempt again(VerificationFailure f, Optional<Duration> after) {
      return new Attempt(null, f, Optional.empty(), true, after, Health.DOWN);
    }
  }

  private Attempt send(
      URI uri,
      Bic bic,
      byte[] body,
      UUID requestId,
      boolean nameCheck,
      boolean agreed,
      Duration timeout) {
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .timeout(timeout)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, " + VopWire.PROBLEM_JSON)
            .header(VopWire.REQUEST_ID, requestId.toString())
            .header(VopWire.REQUEST_TIMESTAMP, VopTimestamp.format(clock.instant()))
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build();
    CompletableFuture<HttpResponse<byte[]>> future =
        http.sendAsync(request, new LimitedBodyHandler(maxResponseBytes));
    HttpResponse<byte[]> response;
    try {
      response = future.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      return Attempt.again(VerificationFailure.TIMEOUT, Optional.empty());
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      return Attempt.stop(VerificationFailure.INTERRUPTED, Optional.empty(), Health.NEUTRAL);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof HttpTimeoutException) {
        return Attempt.again(VerificationFailure.TIMEOUT, Optional.empty());
      }
      if (cause instanceof LimitedBodyHandler.TooLargeException) {
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
      }
      if (!(cause instanceof IOException)) {
        LOG.log(
            System.Logger.Level.WARNING,
            "Request to " + bic.value() + " failed: " + cause.getClass().getName());
      }
      return Attempt.again(VerificationFailure.CONNECTION_FAILED, Optional.empty());
    }
    return read(bic, response, requestId, nameCheck, agreed);
  }

  private Attempt read(
      Bic bic, HttpResponse<byte[]> response, UUID requestId, boolean nameCheck, boolean agreed) {
    int status = response.statusCode();
    byte[] body = response.body() == null ? new byte[0] : response.body();
    if (status == 200) {
      Optional<String> echoed = response.headers().firstValue(VopWire.REQUEST_ID);
      if (echoed.isPresent() && !echoed.get().equalsIgnoreCase(requestId.toString())) {
        LOG.log(System.Logger.Level.WARNING, "Answer from " + bic.value() + " has another id");
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
      }
      VopAnswer answer;
      try {
        answer = EpcVopCodec.decodeResponse(MAPPER.readValue(body, VopWire.Response.class));
      } catch (JacksonException | VopException e) {
        LOG.log(
            System.Logger.Level.WARNING,
            "Answer from " + bic.value() + " could not be read: " + e.getClass().getSimpleName());
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
      }
      if (answer.nameMatch().isPresent() != nameCheck) {
        LOG.log(
            System.Logger.Level.WARNING, "Answer from " + bic.value() + " is for another check");
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
      }
      // Without an agreement a response must be in the limited Latin set too (EPC288-23 II).
      if (!agreed
          && answer.matchedName().isPresent()
          && !SepaCharacters.isBasic(answer.matchedName().get())) {
        LOG.log(
            System.Logger.Level.WARNING,
            "Answer from " + bic.value() + " has characters outside the basic Latin set");
        return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
      }
      return Attempt.answer(answer);
    }
    Optional<VopErrorCode> code = errorCode(body);
    if (status == 401 || status == 403) {
      return Attempt.stop(VerificationFailure.UNAUTHORIZED, code, Health.UP);
    }
    if (status == 429) {
      return new Attempt(
          null, VerificationFailure.RATE_LIMITED, code, true, retryAfter(response), Health.NEUTRAL);
    }
    if (status >= 500) {
      boolean retry = status == 500 || status == 502 || status == 503 || status == 504;
      return retry
          ? Attempt.again(VerificationFailure.RESPONDER_ERROR, retryAfter(response))
          : Attempt.stop(VerificationFailure.RESPONDER_ERROR, code, Health.DOWN);
    }
    if (status >= 200 && status < 300) {
      return Attempt.stop(VerificationFailure.INVALID_RESPONSE, Optional.empty(), Health.UP);
    }
    return Attempt.stop(VerificationFailure.REJECTED, code, Health.UP);
  }

  private static Optional<VopErrorCode> errorCode(byte[] body) {
    if (body.length == 0) {
      return Optional.empty();
    }
    try {
      VopWire.ProblemBody problem = MAPPER.readValue(body, VopWire.ProblemBody.class);
      if (problem != null && problem.code() != null) {
        return Optional.of(VopErrorCode.valueOf(problem.code()));
      }
    } catch (JacksonException | IllegalArgumentException e) {
      // Not a problem body of the scheme; the status alone tells the failure.
    }
    return Optional.empty();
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
    return Duration.ofNanos(base / 2 + ThreadLocalRandom.current().nextLong(base / 2 + 1));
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

  private void notifyListeners(EuVerificationResult result) {
    for (Consumer<EuVerificationResult> l : listeners) {
      try {
        l.accept(result);
      } catch (RuntimeException e) {
        // A listener must never break a check.
        LOG.log(System.Logger.Level.WARNING, "Listener failed: " + e.getClass().getName());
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
          Thread t = new Thread(r, "payeematch-vop-requester-" + n.incrementAndGet());
          t.setDaemon(true);
          return t;
        },
        new ThreadPoolExecutor.AbortPolicy());
  }

  /** Builder for {@link EpcVopClient}. */
  public static final class Builder {

    private final HttpClient http;
    private final EpcDirectory directory;
    private final Bic ownBic;
    private IbanBicResolver resolver = IbanBicResolver.none();
    private URI gateway;
    private Duration attemptTimeout = Duration.ofSeconds(3);
    private Duration deadline = Duration.ofSeconds(5);
    private int maxAttempts = 2;
    private Duration backoff = Duration.ofMillis(100);
    private int maxResponseBytes = 16 * 1024;
    private int breakerThreshold = 5;
    private Duration breakerOpenFor = Duration.ofSeconds(30);
    private final List<Consumer<EuVerificationResult>> listeners = new ArrayList<>();
    private ExecutorService executor;
    private int asyncThreads = 16;
    private int asyncQueue = 1_000;
    private Clock clock = Clock.systemUTC();
    private EdsEnvironment environment = EdsEnvironment.LIVE;
    private final Set<String> characterAgreements = new java.util.HashSet<>();

    private Builder(HttpClient http, EpcDirectory directory, Bic ownBic) {
      if (http == null || directory == null || ownBic == null) {
        throw new IllegalArgumentException("http, directory and ownBic are required");
      }
      this.http = http;
      this.directory = directory;
      this.ownBic = ownBic;
    }

    /** Finds the payee's PSP when a check does not name it; by default none is found. */
    public Builder bicResolver(IbanBicResolver value) {
      if (value == null) {
        throw new IllegalArgumentException("bicResolver must not be null");
      }
      this.resolver = value;
      return this;
    }

    /**
     * Sends every request to this address instead of the payee's PSP's endpoint, for example to a
     * routing and verification mechanism (RVM) that forwards it. Like an endpoint in the EPC
     * Directory Service, it is the full address of the API, path included (for example {@code
     * https://rvm.example/vop/v1/payee-verifications}), and is used as given. The payee's PSP must
     * still be in the directory. Default none.
     */
    public Builder gateway(URI value) {
      if (value != null && !"https".equalsIgnoreCase(value.getScheme())) {
        throw new IllegalArgumentException("gateway must be an https URI");
      }
      this.gateway = value;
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

    /** Most HTTP requests per check; default 2. */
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

    /** Largest answer body read; default 16 KiB. */
    public Builder maxResponseBytes(int value) {
      if (value < 1) {
        throw new IllegalArgumentException("maxResponseBytes must be positive");
      }
      this.maxResponseBytes = value;
      return this;
    }

    /**
     * Stop calling a PSP after {@code failures} failed attempts in a row (timeouts, connection
     * failures, 5xx) and try again after {@code openFor}. Default 5 and 30 seconds.
     */
    public Builder circuitBreaker(int failures, Duration openFor) {
      if (failures < 1) {
        throw new IllegalArgumentException("failures must be at least 1");
      }
      this.breakerThreshold = failures;
      this.breakerOpenFor = positive(openFor, "openFor");
      return this;
    }

    /** Adds a listener told about every finished check. */
    public Builder listener(Consumer<EuVerificationResult> value) {
      if (value == null) {
        throw new IllegalArgumentException("listener must not be null");
      }
      listeners.add(value);
      return this;
    }

    /**
     * Executor for {@link EpcVopClient#verifyAsync}; it is not shut down by {@link
     * EpcVopClient#close()}. By default the client makes its own pool (see {@link #asyncPool}).
     */
    public Builder executor(ExecutorService value) {
      this.executor = value;
      return this;
    }

    /**
     * Size of the client's own pool for {@link EpcVopClient#verifyAsync}: threads and waiting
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

    /**
     * The PSPs this PSP has agreed with to exchange characters beyond the basic Latin set (API
     * specification 3.1). Names go to any other PSP converted to basic Latin; to these as given.
     * None by default.
     */
    public Builder characterAgreements(java.util.Collection<Bic> bics) {
      if (bics == null) {
        throw new IllegalArgumentException("bics must not be null");
      }
      characterAgreements.clear();
      bics.forEach(b -> characterAgreements.add(b.bic11()));
      return this;
    }

    /**
     * Which EDS records to use: live (the default) or test. Ignored when a gateway address is set.
     */
    public Builder environment(EdsEnvironment value) {
      if (value == null) {
        throw new IllegalArgumentException("environment must not be null");
      }
      this.environment = value;
      return this;
    }

    /** Clock for timestamps and the circuit breaker; for tests. */
    public Builder clock(Clock value) {
      if (value == null) {
        throw new IllegalArgumentException("clock must not be null");
      }
      this.clock = value;
      return this;
    }

    /** Builds the client. */
    public EpcVopClient build() {
      if (attemptTimeout.compareTo(deadline) > 0) {
        attemptTimeout = deadline;
      }
      return new EpcVopClient(this);
    }

    private static Duration positive(Duration value, String name) {
      if (value == null || value.isNegative() || value.isZero()) {
        throw new IllegalArgumentException(name + " must be positive");
      }
      return value;
    }
  }
}
