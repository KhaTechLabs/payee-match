package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.EpcVopResponder;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopRole;
import com.khatechlabs.payeematch.protocol.eu.VopWire;
import com.khatechlabs.payeematch.protocol.uk.SortCode;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.protocol.uk.UkCopResponder;
import com.khatechlabs.payeematch.requester.AuthorizationProvider;
import com.khatechlabs.payeematch.requester.ClientWireCodec;
import com.khatechlabs.payeematch.requester.EpcVopClient;
import com.khatechlabs.payeematch.requester.IbanBicResolver;
import com.khatechlabs.payeematch.requester.Participant;
import com.khatechlabs.payeematch.requester.ParticipantDirectory;
import com.khatechlabs.payeematch.requester.StaticParticipantDirectory;
import com.khatechlabs.payeematch.requester.UkCopClient;
import com.khatechlabs.payeematch.responder.CheckRecord;
import com.khatechlabs.payeematch.responder.EpcClientCheck;
import com.khatechlabs.payeematch.responder.EuResponderEngine;
import com.khatechlabs.payeematch.responder.ResponderEngine;
import com.khatechlabs.payeematch.responder.ResponderListener;
import com.khatechlabs.payeematch.responder.ResponderMode;
import com.khatechlabs.payeematch.responder.SignerCheck;
import com.khatechlabs.payeematch.responder.WireCodec;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.InMemoryReplayCache;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.khatechlabs.payeematch.security.oauth.ClientAssertion;
import com.khatechlabs.payeematch.security.oauth.ClientCredentialsTokenProvider;
import com.khatechlabs.payeematch.security.tls.TlsSetup;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLPeerUnverifiedException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A local UK Confirmation of Payee and EU Verification Of Payee responder for testing a requester:
 * synthetic accounts, real name matching and answers, mutual TLS, access tokens and message
 * signatures with throwaway keys, and faults on demand.
 *
 * <pre>{@code
 * try (PayeeMatchSandbox sandbox = PayeeMatchSandbox.builder().start()) {
 *   UkCopClient client = sandbox.newClient();
 *   VerificationResult r = client.verify(new PayeeCheckRequest(
 *       SandboxScenarios.PERSONAL, "Jonathon Smith", AccountType.PERSONAL));
 *   // CLOSE_MATCH, MBAM, "Jonathan Smith"
 * }
 * }</pre>
 *
 * <p>It runs on the JDK's own HTTP server, so it needs no framework. Three endpoints are served:
 * {@code POST /payee-match/uk/cop} for UK checks, {@code POST /token} for their access tokens
 * (client credentials with {@code private_key_jwt}), and {@code POST /vop/v1/payee-verifications}
 * for EU checks under the EPC specification, for the accounts in {@link SandboxEuScenarios} and
 * {@link SandboxEuAccounts}. The answer logic is the same {@link ResponderEngine} and {@link
 * EuResponderEngine} the responder starter uses.
 *
 * <p>Not for production: keys are throwaway and accounts are made up.
 *
 * @author Navjyot Joshi
 */
public final class PayeeMatchSandbox implements AutoCloseable {

  /** Path of the check endpoint. */
  public static final String CHECK_PATH = "/payee-match/uk/cop";

  /** Path of the token endpoint. */
  public static final String TOKEN_PATH = "/token";

  /** Path of the EU Verification Of Payee endpoint. */
  public static final String EU_CHECK_PATH = VopWire.PATH;

  /** Participant id of the sandbox in its directory. */
  public static final String PARTICIPANT_ID = "sandbox";

  private static final System.Logger LOG = System.getLogger(PayeeMatchSandbox.class.getName());
  private static final String SIGNATURE_HEADER = "x-jws-signature";
  private static final JsonMapper JSON = new JsonMapper();
  private static final Set<String> EU_SCHEMES = Set.of("LEI", "TXID");

  /** How requesters connect to the sandbox. */
  public enum Transport {
    /**
     * HTTPS with a client certificate and an access token bound to it, as in the scheme. The
     * default.
     */
    MUTUAL_TLS,
    /** HTTPS without a client certificate and without access tokens. */
    TLS,
    /** Plain HTTP without access tokens, for tools such as curl or a gateway in front. */
    PLAIN_HTTP
  }

  private final Transport transport;
  private final boolean signing;
  private final SandboxPki pki;
  private final SandboxAccounts accounts;
  private final SandboxEuAccounts euAccounts;
  private final Map<Bic, String> euRequesters;
  private final Set<Bic> euCharacterAgreements;
  private final EuResponderEngine euEngine;
  private final WireCodec codec;
  private final Map<String, Fault> baseFaults;
  private final Map<String, Fault> faults = new ConcurrentHashMap<>();
  private final Duration latencyMin;
  private final Duration latencyMax;
  private final double randomFaultRate;
  private final Fault randomFault;
  private final Random random;
  private final ResponderEngine engine;
  private final DetachedJwsSigner signer;
  private final TokenService tokens;
  private final HttpServer server;
  private final ExecutorService threads;
  private final String publicHost;
  private final List<CheckRecord> checks = new CopyOnWriteArrayList<>();
  private final AtomicInteger requests = new AtomicInteger();

  private PayeeMatchSandbox(Builder b) throws IOException {
    this.transport = b.transport;
    this.signing = b.signing;
    this.pki = b.pki != null ? b.pki : SandboxPki.generate(b.serverNames.toArray(new String[0]));
    this.accounts = b.accounts;
    this.euAccounts = b.euAccounts;
    this.euRequesters = Map.copyOf(b.euRequesters);
    this.euCharacterAgreements = Set.copyOf(b.euCharacterAgreements);
    this.codec = b.codec;
    this.baseFaults = Map.copyOf(b.faults);
    this.latencyMin = b.latencyMin;
    this.latencyMax = b.latencyMax;
    this.randomFaultRate = b.randomFaultRate;
    this.randomFault = b.randomFault;
    this.random = new Random(b.seed);
    this.publicHost = b.publicHost;

    this.signer =
        DetachedJwsSigner.builder(
                pki.responderSigningKeys().getPrivate(),
                JwsAlgorithm.ES256,
                SandboxPki.RESPONDER_KID)
            .build();
    this.tokens = new TokenService(Clock.systemUTC());
    tokens.register(
        SandboxPki.CLIENT_ID, SandboxPki.REQUESTER_KID, pki.requesterSigningKeys().getPublic());
    b.extraClients.forEach((kid, c) -> tokens.register(c.id(), kid, c.key()));

    MessageSigning messageSigning =
        signing
            ? MessageSigning.detachedJws(
                signer,
                DetachedJwsVerifier.builder(
                        kid ->
                            SandboxPki.REQUESTER_KID.equals(kid)
                                ? Optional.of(pki.requesterSigningKeys().getPublic())
                                : Optional.ofNullable(b.extraSigningKeys.get(kid)))
                    .replayCache(new InMemoryReplayCache(100_000, Clock.systemUTC()))
                    .build())
            : MessageSigning.none();
    List<ResponderListener> listeners = new ArrayList<>(b.listeners);
    listeners.add(checks::add);
    ResponderEngine.Builder eb =
        ResponderEngine.builder(new UkCopResponder(b.matcher), accounts::lookup, codec)
            .mode(transport == Transport.MUTUAL_TLS ? ResponderMode.DIRECT : ResponderMode.PROXY)
            .messageSigning(messageSigning)
            .signatureHeader(SIGNATURE_HEADER)
            .listeners(listeners);
    if (transport == Transport.MUTUAL_TLS) {
      // Each signing key belongs to one registered requester, as in a scheme directory.
      Map<String, String> owners = new LinkedHashMap<>();
      owners.put(SandboxPki.REQUESTER_KID, SandboxPki.CLIENT_ID);
      b.extraClients.forEach((kid, c) -> owners.put(kid, c.id()));
      eb.accessTokenVerifier(tokens)
          .signerCheck(SignerCheck.keyOwner(kid -> Optional.ofNullable(owners.get(kid))));
    } else {
      // Without mutual TLS no requester is authenticated, so there is no one to tie keys to.
      eb.signerCheck(SignerCheck.anySigner());
    }
    this.engine = eb.build();

    AtomicInteger n = new AtomicInteger();
    this.threads =
        Executors.newCachedThreadPool(
            r -> {
              Thread t = new Thread(r, "payeematch-sandbox-" + n.incrementAndGet());
              t.setDaemon(true);
              return t;
            });
    InetSocketAddress address = new InetSocketAddress(b.bindHost, b.port);
    if (transport == Transport.PLAIN_HTTP) {
      server = HttpServer.create(address, 0);
    } else {
      TlsSetup tls = pki.serverTls(transport == Transport.MUTUAL_TLS);
      HttpsServer https = HttpsServer.create(address, 0);
      https.setHttpsConfigurator(
          new HttpsConfigurator(tls.context()) {
            @Override
            public void configure(HttpsParameters params) {
              params.setSSLParameters(tls.parameters());
            }
          });
      server = https;
    }
    server.setExecutor(threads);
    this.euEngine =
        EuResponderEngine.builder(
                new EpcVopResponder(b.euMatcher, EU_SCHEMES, euCharacterAgreements),
                (iban, info) -> euAccounts.lookup(iban),
                new EpcClientCheck(euDirectory(), false))
            .ownBics(Set.of(SandboxEuScenarios.BIC))
            .listeners(listeners)
            .build();
    server.createContext(CHECK_PATH, this::check);
    server.createContext(TOKEN_PATH, this::token);
    server.createContext(EU_CHECK_PATH, this::euCheck);
    server.start();
  }

  /** Starts a sandbox with the default settings. */
  public static PayeeMatchSandbox start() {
    return builder().start();
  }

  /** Starts a builder with the standard accounts and faults. */
  public static Builder builder() {
    return new Builder();
  }

  // --- Addresses and client set-up -----------------------------------------------------------

  /** Port the sandbox listens on. */
  public int port() {
    return server.getAddress().getPort();
  }

  /** Base address, for example {@code https://127.0.0.1:53211}. */
  public URI baseUri() {
    String scheme = transport == Transport.PLAIN_HTTP ? "http" : "https";
    return URI.create(scheme + "://" + publicHost + ":" + port());
  }

  /** Address of the check endpoint. */
  public URI checkUri() {
    return baseUri().resolve(CHECK_PATH);
  }

  /** Address of the token endpoint. */
  public URI tokenUri() {
    return baseUri().resolve(TOKEN_PATH);
  }

  /** Address of the EU Verification Of Payee endpoint. */
  public URI euCheckUri() {
    return baseUri().resolve(EU_CHECK_PATH);
  }

  /** How requesters connect. */
  public Transport transport() {
    return transport;
  }

  /** Whether messages are signed. */
  public boolean signing() {
    return signing;
  }

  /** The EU accounts the sandbox holds. */
  public SandboxEuAccounts euAccounts() {
    return euAccounts;
  }

  /** The sandbox's keys and certificates. */
  public SandboxPki pki() {
    return pki;
  }

  /** The accounts the sandbox holds. */
  public SandboxAccounts accounts() {
    return accounts;
  }

  /**
   * Writes what a requester in another process needs to {@code dir}: the certificates and keys
   * ({@link SandboxPki#writeTo}), {@code accounts.csv}, and {@code sandbox.properties} with the
   * check and token addresses, client id and key identifiers, and for EU checks {@code
   * eu-accounts.csv} and the BICs. See {@code docs/sandbox.md}.
   */
  public void writeTo(Path dir) throws IOException {
    pki.writeTo(dir);
    try (Writer w = Files.newBufferedWriter(dir.resolve("accounts.csv"), StandardCharsets.UTF_8)) {
      accounts.writeCsv(w);
    }
    try (Writer w =
        Files.newBufferedWriter(dir.resolve("eu-accounts.csv"), StandardCharsets.UTF_8)) {
      euAccounts.writeCsv(w);
    }
    String props =
        "# Payee Match sandbox: addresses and identifiers for a requester. Test use only.\n"
            + "check.uri="
            + checkUri()
            + "\ntoken.uri="
            + tokenUri()
            + "\ntransport="
            + transport.name().toLowerCase(Locale.ROOT).replace('_', '-')
            + "\nsigning="
            + signing
            + "\nsignature.header=x-jws-signature"
            + "\nclient.id="
            + SandboxPki.CLIENT_ID
            + "\nrequester.kid="
            + SandboxPki.REQUESTER_KID
            + "\nresponder.kid="
            + SandboxPki.RESPONDER_KID
            + "\neu.check.uri="
            + euCheckUri()
            + "\neu.bic="
            + SandboxEuScenarios.BIC.value()
            + "\neu.requester.bic="
            + SandboxEuScenarios.REQUESTER_BIC.value()
            + "\neu.requester.authorisation="
            + SandboxPki.REQUESTER_AUTHORISATION
            + "\n";
    Files.writeString(dir.resolve("sandbox.properties"), props, StandardCharsets.UTF_8);
  }

  /** The sandbox as a participant. */
  public Participant participant() {
    return new Participant(PARTICIPANT_ID, checkUri());
  }

  /**
   * A directory that routes the sandbox's sort codes, and {@link SandboxScenarios#NOT_SERVED}, to
   * the sandbox.
   */
  public ParticipantDirectory directory() {
    StaticParticipantDirectory.Builder d = StaticParticipantDirectory.builder();
    Participant p = participant();
    for (SortCode s : accounts.sortCodes()) {
      d.add(s.digits(), p);
    }
    if (!accounts.sortCodes().contains(SandboxScenarios.NOT_SERVED)) {
      d.add(SandboxScenarios.NOT_SERVED.digits(), p);
    }
    return d.build();
  }

  /** An HTTP client set up for this sandbox: its client certificate and trusted CA. */
  public HttpClient httpClient() {
    HttpClient.Builder h =
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5));
    if (transport != Transport.PLAIN_HTTP) {
      TlsSetup tls = pki.clientTls();
      h.sslContext(tls.context()).sslParameters(tls.parameters());
    }
    return h.build();
  }

  /** A token provider for the sandbox's token endpoint, as the sandbox requester. */
  public ClientCredentialsTokenProvider tokenProvider(HttpClient http) {
    ClientAssertion assertion =
        new ClientAssertion(
            pki.requesterSigningKeys().getPrivate(),
            JwsAlgorithm.ES256,
            SandboxPki.REQUESTER_KID,
            SandboxPki.CLIENT_ID,
            tokenUri().toString(),
            Duration.ofMinutes(1),
            Clock.systemUTC());
    return ClientCredentialsTokenProvider.builder(tokenUri(), assertion, http).build();
  }

  /**
   * A requester client builder with everything set for this sandbox: TLS, tokens, signing and the
   * directory. Pass the codec for the sandbox's message format ({@link
   * SandboxFormat#clientCodec()}) or your own if the sandbox was given your codec.
   */
  public UkCopClient.Builder clientBuilder(ClientWireCodec clientCodec) {
    HttpClient http = httpClient();
    UkCopClient.Builder b =
        UkCopClient.builder(http, directory(), clientCodec)
            .messageSigning(signing ? pki.requesterSigning() : MessageSigning.none());
    if (transport == Transport.MUTUAL_TLS) {
      b.authorization(AuthorizationProvider.clientCredentials(p -> tokenProvider(http)));
    }
    return b;
  }

  /** A requester client for this sandbox and its own message format. Close it when done. */
  public UkCopClient newClient() {
    return clientBuilder(SandboxFormat.clientCodec()).build();
  }

  /**
   * The sandbox's copy of the EPC Directory Service: the sandbox PSP with its endpoint and the
   * identification schemes it checks ({@code LEI}, {@code TXID}), and the requesters allowed to
   * call it with their PSD2 identifiers.
   */
  public EpcDirectory euDirectory() {
    List<VopParticipant> list = new ArrayList<>();
    list.add(
        withRoles(
            new VopParticipant(
                SandboxEuScenarios.BIC, Set.of(), Optional.of(euCheckUri()), EU_SCHEMES),
            VopRole.RESPON));
    euRequesters.forEach(
        (bic, authorisation) ->
            list.add(
                withRoles(
                    new VopParticipant(bic, Set.of(authorisation), Optional.empty(), Set.of()),
                    VopRole.REQUES)));
    return StaticEpcDirectory.of(list);
  }

  /**
   * Finds the PSP for the sandbox's IBANs: bank code {@value SandboxEuScenarios#BANK_CODE} is the
   * sandbox, {@value SandboxEuScenarios#NOT_IN_SCHEME_BANK_CODE} a PSP outside the scheme.
   */
  public IbanBicResolver euBicResolver() {
    return IbanBicResolver.byPrefix(
        Map.of(
            "DE" + SandboxEuScenarios.BANK_CODE,
            SandboxEuScenarios.BIC,
            "DE" + SandboxEuScenarios.NOT_IN_SCHEME_BANK_CODE,
            SandboxEuScenarios.NOT_IN_SCHEME_BIC));
  }

  /**
   * An EU requester client builder with everything set for this sandbox: TLS with the requester
   * certificate, the directory, the IBAN resolver and {@link SandboxEuScenarios#REQUESTER_BIC}.
   */
  public EpcVopClient.Builder euClientBuilder() {
    EpcVopClient.Builder client =
        EpcVopClient.builder(httpClient(), euDirectory(), SandboxEuScenarios.REQUESTER_BIC)
            .bicResolver(euBicResolver());
    if (euCharacterAgreements.contains(SandboxEuScenarios.REQUESTER_BIC)) {
      // Both sides have the agreement, so names go out and come back beyond basic Latin.
      client.characterAgreements(List.of(SandboxEuScenarios.BIC));
    }
    return client;
  }

  /** An EU requester client for this sandbox. Close it when done. */
  public EpcVopClient newEuClient() {
    return euClientBuilder().build();
  }

  // --- Faults and records ----------------------------------------------------------------------

  /** Makes checks for {@code account} meet {@code fault} until {@link #reset()}. */
  public PayeeMatchSandbox fault(UkAccount account, Fault fault) {
    if (account == null || fault == null) {
      throw new IllegalArgumentException("account and fault are required");
    }
    faults.put(key(account), fault);
    return this;
  }

  /** Makes EU checks for {@code iban} meet {@code fault} until {@link #reset()}. */
  public PayeeMatchSandbox fault(Iban iban, Fault fault) {
    if (iban == null || fault == null) {
      throw new IllegalArgumentException("iban and fault are required");
    }
    faults.put(iban.value(), fault);
    return this;
  }

  /** Checks answered by the matching engine, oldest first. Faults that skip it are not listed. */
  public List<CheckRecord> checks() {
    return List.copyOf(checks);
  }

  /** Requests received at the UK and EU check endpoints, faults included. */
  public int requestCount() {
    return requests.get();
  }

  /** Forgets faults set with {@link #fault} and the recorded checks. */
  public void reset() {
    faults.clear();
    checks.clear();
    requests.set(0);
  }

  /** Stops the server. */
  @Override
  public void close() {
    server.stop(0);
    threads.shutdownNow();
    try {
      threads.awaitTermination(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** The same participant with one role, as the EDS lists the sandbox PSP and its requesters. */
  private static VopParticipant withRoles(VopParticipant p, VopRole role) {
    return new VopParticipant(
        p.bic(),
        p.authorisations(),
        p.endpoints(),
        p.options(),
        Set.of(role),
        p.accountHoldingBics(),
        p.readiness(),
        p.leaving());
  }

  // --- HTTP ------------------------------------------------------------------------------------

  private void check(HttpExchange ex) throws IOException {
    try (ex) {
      if (!"POST".equals(ex.getRequestMethod())) {
        ex.getResponseHeaders().add("Allow", "POST");
        send(ex, 405, "application/problem+json", problem(405, "Method not allowed"));
        return;
      }
      if (!CHECK_PATH.equals(ex.getRequestURI().getPath())) {
        send(ex, 404, "application/problem+json", problem(404, "Not found"));
        return;
      }
      requests.incrementAndGet();
      byte[] body;
      try (InputStream in = ex.getRequestBody()) {
        body = in.readNBytes(engine.maxBodyBytes() + 1);
      }
      pause(latency());
      Fault fault = faultFor(accountKey(body));
      if (fault != null) {
        switch (fault.kind()) {
          case DELAY -> pause(fault.delay());
          case STATUS -> {
            fault
                .retryAfter()
                .ifPresent(
                    d -> ex.getResponseHeaders().add("Retry-After", Long.toString(d.toSeconds())));
            send(
                ex,
                fault.status(),
                "application/problem+json",
                problem(fault.status(), title(fault.status())));
            return;
          }
          case MALFORMED_BODY -> {
            byte[] out = "{\"outcome\":".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add(SIGNATURE_HEADER, signer.sign(out));
            send(ex, 200, "application/json", out);
            return;
          }
          case CLOSE_CONNECTION -> {
            return; // Closing the exchange before any response closes the connection.
          }
          default -> {
            // BAD_SIGNATURE: answered normally below, then the signature is replaced.
          }
        }
      }
      ResponderEngine.Outbound out = engine.handle(inbound(ex, body));
      Map<String, String> headers = new LinkedHashMap<>(out.headers());
      if (fault != null && fault.kind() == Fault.Kind.BAD_SIGNATURE) {
        headers.put(
            SIGNATURE_HEADER, signer.sign("{\"tampered\":true}".getBytes(StandardCharsets.UTF_8)));
      }
      headers.forEach((k, v) -> ex.getResponseHeaders().add(k, v));
      send(ex, out.status(), out.contentType(), out.body());
    } catch (IOException | UncheckedIOException e) {
      LOG.log(System.Logger.Level.DEBUG, "Check request failed: " + e.getClass().getName());
    }
  }

  private void euCheck(HttpExchange ex) throws IOException {
    try (ex) {
      if (!"POST".equals(ex.getRequestMethod())) {
        ex.getResponseHeaders().add("Allow", "POST");
        send(ex, 405, VopWire.PROBLEM_JSON, problem(405, "Method not allowed"));
        return;
      }
      if (!EU_CHECK_PATH.equals(ex.getRequestURI().getPath())) {
        send(ex, 404, VopWire.PROBLEM_JSON, problem(404, "Not found"));
        return;
      }
      requests.incrementAndGet();
      byte[] body;
      try (InputStream in = ex.getRequestBody()) {
        body = in.readNBytes(euEngine.maxBodyBytes() + 1);
      }
      pause(latency());
      Fault fault = faultFor(ibanKey(body));
      if (fault != null) {
        switch (fault.kind()) {
          case DELAY -> pause(fault.delay());
          case STATUS -> {
            fault
                .retryAfter()
                .ifPresent(
                    d -> ex.getResponseHeaders().add("Retry-After", Long.toString(d.toSeconds())));
            send(
                ex,
                fault.status(),
                VopWire.PROBLEM_JSON,
                problem(fault.status(), title(fault.status())));
            return;
          }
          case MALFORMED_BODY -> {
            send(
                ex,
                200,
                "application/json",
                "{\"partyNameMatch\":".getBytes(StandardCharsets.UTF_8));
            return;
          }
          case CLOSE_CONNECTION -> {
            return;
          }
          default -> {
            // BAD_SIGNATURE: the scheme signs nothing, so the request is answered normally.
          }
        }
      }
      // Without mutual TLS no requester is authenticated: act as if the sandbox requester called.
      X509Certificate cert =
          clientCertificate(ex)
              .orElse(transport == Transport.MUTUAL_TLS ? null : pki.clientCertificate());
      ResponderEngine.Outbound out =
          euEngine.handle(
              EuResponderEngine.Inbound.of(
                  body,
                  ex.getRequestHeaders().getFirst(VopWire.REQUEST_ID),
                  ex.getRequestHeaders().getFirst(VopWire.REQUEST_TIMESTAMP),
                  cert));
      out.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
      send(ex, out.status(), out.contentType(), out.body());
    } catch (IOException | UncheckedIOException e) {
      LOG.log(System.Logger.Level.DEBUG, "EU check request failed: " + e.getClass().getName());
    }
  }

  private static Optional<String> ibanKey(byte[] body) {
    try {
      JsonNode iban = JSON.readTree(body).at("/partyAccount/iban");
      return iban.isString() ? Optional.of(iban.asString()) : Optional.empty();
    } catch (JacksonException e) {
      return Optional.empty();
    }
  }

  private void token(HttpExchange ex) throws IOException {
    try (ex) {
      if (!"POST".equals(ex.getRequestMethod())) {
        ex.getResponseHeaders().add("Allow", "POST");
        send(
            ex,
            405,
            "application/json",
            "{\"error\":\"invalid_request\"}".getBytes(StandardCharsets.UTF_8));
        return;
      }
      String form;
      try (InputStream in = ex.getRequestBody()) {
        form = new String(in.readNBytes(16 * 1024), StandardCharsets.UTF_8);
      }
      TokenService.Answer a = tokens.token(form, clientCertificate(ex));
      ex.getResponseHeaders().add("Cache-Control", "no-store");
      send(ex, a.status(), "application/json", a.json().getBytes(StandardCharsets.UTF_8));
    }
  }

  private ResponderEngine.Inbound inbound(HttpExchange ex, byte[] body) {
    ResponderEngine.Inbound in = ResponderEngine.Inbound.of(body);
    String sig = ex.getRequestHeaders().getFirst(SIGNATURE_HEADER);
    if (sig != null) {
      in = in.withSignature(sig);
    }
    String auth = ex.getRequestHeaders().getFirst("Authorization");
    if (auth != null) {
      in = in.withAuthorization(auth);
    }
    Optional<X509Certificate> cert = clientCertificate(ex);
    if (cert.isPresent()) {
      in = in.withClientCertificate(cert.get());
    }
    return in;
  }

  private static Optional<X509Certificate> clientCertificate(HttpExchange ex) {
    if (!(ex instanceof HttpsExchange https)) {
      return Optional.empty();
    }
    try {
      Certificate[] chain = https.getSSLSession().getPeerCertificates();
      return chain.length > 0 && chain[0] instanceof X509Certificate x
          ? Optional.of(x)
          : Optional.empty();
    } catch (SSLPeerUnverifiedException e) {
      return Optional.empty();
    }
  }

  private Fault faultFor(Optional<String> k) {
    if (k.isPresent()) {
      Fault f = faults.get(k.get());
      if (f == null) {
        f = baseFaults.get(k.get());
      }
      if (f != null) {
        return f;
      }
    }
    if (randomFault != null) {
      synchronized (random) {
        if (random.nextDouble() < randomFaultRate) {
          return randomFault;
        }
      }
    }
    return null;
  }

  private Optional<String> accountKey(byte[] body) {
    try {
      PayeeCheckRequest r = codec.decodeRequest(body);
      return r.account() instanceof UkAccount a ? Optional.of(key(a)) : Optional.empty();
    } catch (RuntimeException e) {
      // The codec is your code; a body it cannot read has no key.
      return Optional.empty();
    }
  }

  private Duration latency() {
    if (latencyMax.isZero()) {
      return Duration.ZERO;
    }
    long span = latencyMax.toMillis() - latencyMin.toMillis();
    long extra;
    synchronized (random) {
      extra = span <= 0 ? 0 : (long) (random.nextDouble() * span);
    }
    return latencyMin.plusMillis(extra);
  }

  private static void pause(Duration d) {
    if (d.isZero()) {
      return;
    }
    try {
      Thread.sleep(d.toMillis());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void send(HttpExchange ex, int status, String type, byte[] body)
      throws IOException {
    ex.getResponseHeaders().set("Content-Type", type);
    ex.getResponseHeaders().set("Cache-Control", "no-store");
    ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
    if (body.length > 0) {
      try (OutputStream os = ex.getResponseBody()) {
        os.write(body);
      }
    }
  }

  private static byte[] problem(int status, String title) {
    return ("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status + "}")
        .getBytes(StandardCharsets.UTF_8);
  }

  private static String title(int status) {
    return switch (status) {
      case 429 -> "Too many requests";
      case 500 -> "Internal error";
      case 502 -> "Bad gateway";
      case 503 -> "Service unavailable";
      case 504 -> "Gateway timeout";
      default -> status < 500 ? "Request refused" : "Server error";
    };
  }

  private static String key(UkAccount a) {
    return a.sortCode().digits() + a.accountNumber();
  }

  /** Builder for {@link PayeeMatchSandbox}. */
  public static final class Builder {

    private record ExtraClient(String id, java.security.PublicKey key) {}

    private final List<String> serverNames = new ArrayList<>();
    private final Map<Bic, String> euRequesters =
        new LinkedHashMap<>(
            Map.of(SandboxEuScenarios.REQUESTER_BIC, SandboxPki.REQUESTER_AUTHORISATION));
    private final Set<Bic> euCharacterAgreements = new LinkedHashSet<>();
    private final Map<String, Fault> faults = new LinkedHashMap<>(standardFaults());
    private final List<ResponderListener> listeners = new ArrayList<>();
    private final Map<String, ExtraClient> extraClients = new LinkedHashMap<>();
    private final Map<String, java.security.PublicKey> extraSigningKeys = new LinkedHashMap<>();

    private Transport transport = Transport.MUTUAL_TLS;
    private boolean signing = true;
    private SandboxPki pki;
    private SandboxAccounts accounts = SandboxAccounts.standard();
    private SandboxEuAccounts euAccounts = SandboxEuAccounts.standard();
    private PayeeMatcher euMatcher;
    private WireCodec codec = SandboxFormat.wireCodec();
    private PayeeMatcher matcher;
    private Duration latencyMin = Duration.ZERO;
    private Duration latencyMax = Duration.ZERO;
    private double randomFaultRate;
    private Fault randomFault;
    private long seed = 1L;
    private String bindHost = "127.0.0.1";
    private String publicHost;
    private int port;

    private Builder() {}

    /** How requesters connect; default {@link Transport#MUTUAL_TLS}. */
    public Builder transport(Transport value) {
      if (value == null) {
        throw new IllegalArgumentException("transport must not be null");
      }
      this.transport = value;
      return this;
    }

    /** Whether requests must be signed and answers are signed; default true. */
    public Builder signing(boolean value) {
      this.signing = value;
      return this;
    }

    /** Keys and certificates to use; new ones by default. */
    public Builder pki(SandboxPki value) {
      this.pki = value;
      return this;
    }

    /** Extra names for the server certificate, for example a Docker container name. */
    public Builder serverName(String name) {
      serverNames.add(name);
      return this;
    }

    /** Accounts to hold; {@link SandboxAccounts#standard()} by default. */
    public Builder accounts(SandboxAccounts value) {
      if (value == null) {
        throw new IllegalArgumentException("accounts must not be null");
      }
      this.accounts = value;
      return this;
    }

    /**
     * Message format; {@link SandboxFormat#wireCodec()} by default. Give your own to test with the
     * scheme's real messages.
     */
    public Builder wireCodec(WireCodec value) {
      if (value == null) {
        throw new IllegalArgumentException("wireCodec must not be null");
      }
      this.codec = value;
      return this;
    }

    /** EU accounts to hold; {@link SandboxEuAccounts#standard()} by default. */
    public Builder euAccounts(SandboxEuAccounts value) {
      if (value == null) {
        throw new IllegalArgumentException("euAccounts must not be null");
      }
      this.euAccounts = value;
      return this;
    }

    /**
     * Matcher for EU names; by default the EU rule pack with {@link
     * MatchConfig#epcRecommendations()}.
     */
    public Builder euMatcher(PayeeMatcher value) {
      this.euMatcher = value;
      return this;
    }

    /**
     * Lets another EU requester call the sandbox: requests with {@code bic} as requesting agent are
     * accepted from a client certificate carrying the PSD2 identifier {@code authorisation} (such
     * as {@code PSDXX-SBX-MYBANK}). The certificate must still be issued by the sandbox CA.
     */
    public Builder euRequester(Bic bic, String authorisation) {
      if (bic == null || authorisation == null || authorisation.isBlank()) {
        throw new IllegalArgumentException("bic and authorisation are required");
      }
      euRequesters.put(bic, authorisation);
      return this;
    }

    /**
     * Gives the sandbox a character agreement (API specification 3.1) with the EU requester {@code
     * bic}: it accepts names beyond basic Latin from that requester and returns close-match names
     * as held. Without one, the sandbox refuses such names with 400 and returns basic Latin. For
     * the built-in requester ({@link SandboxEuScenarios#REQUESTER_BIC}), {@link #euClientBuilder()}
     * also sends names as given to the sandbox.
     */
    public Builder euCharacterAgreement(Bic bic) {
      if (bic == null) {
        throw new IllegalArgumentException("bic must not be null");
      }
      euCharacterAgreements.add(bic);
      return this;
    }

    /** Matcher for names; the UK rule pack with default settings by default. */
    public Builder matcher(PayeeMatcher value) {
      this.matcher = value;
      return this;
    }

    /** Makes checks for {@code account} always meet {@code fault}. */
    public Builder fault(UkAccount account, Fault fault) {
      if (account == null || fault == null) {
        throw new IllegalArgumentException("account and fault are required");
      }
      faults.put(key(account), fault);
      return this;
    }

    /** Makes EU checks for {@code iban} always meet {@code fault}. */
    public Builder fault(Iban iban, Fault fault) {
      if (iban == null || fault == null) {
        throw new IllegalArgumentException("iban and fault are required");
      }
      faults.put(iban.value(), fault);
      return this;
    }

    /**
     * Removes the faults of the {@code FAULT_} accounts in {@link SandboxScenarios} and {@link
     * SandboxEuScenarios}.
     */
    public Builder noStandardFaults() {
      standardFaults().keySet().forEach(faults::remove);
      return this;
    }

    /** Waits a random time between {@code min} and {@code max} before every check. */
    public Builder latency(Duration min, Duration max) {
      if (min == null || max == null || min.isNegative() || max.compareTo(min) < 0) {
        throw new IllegalArgumentException("need 0 <= min <= max");
      }
      this.latencyMin = min;
      this.latencyMax = max;
      return this;
    }

    /** Makes a share {@code rate} (0 to 1) of all other checks meet {@code fault}. */
    public Builder randomFault(double rate, Fault fault) {
      if (rate < 0 || rate > 1 || fault == null) {
        throw new IllegalArgumentException("rate must be between 0 and 1, and fault is required");
      }
      this.randomFaultRate = rate;
      this.randomFault = fault;
      return this;
    }

    /** Seed for random latency and faults, so runs repeat; default 1. */
    public Builder seed(long value) {
      this.seed = value;
      return this;
    }

    /** Address to listen on; default {@code 127.0.0.1}. Use {@code 0.0.0.0} in a container. */
    public Builder bindHost(String value) {
      this.bindHost = value;
      return this;
    }

    /** Host name in the addresses the sandbox reports; default the bind address. */
    public Builder publicHost(String value) {
      this.publicHost = value;
      return this;
    }

    /** Port to listen on; default 0, a free port. */
    public Builder port(int value) {
      if (value < 0 || value > 65_535) {
        throw new IllegalArgumentException("port out of range");
      }
      this.port = value;
      return this;
    }

    /** Adds a listener told about every check the matching engine answered. */
    public Builder listener(ResponderListener value) {
      listeners.add(value);
      return this;
    }

    /**
     * Lets another requester use the sandbox: {@code clientId} gets tokens with assertions signed
     * by {@code key} under {@code kid}, and its message signatures are checked with the same key.
     * It still needs a client certificate from the sandbox CA for mutual TLS.
     */
    public Builder requester(String clientId, String kid, java.security.PublicKey key) {
      if (clientId == null || kid == null || key == null) {
        throw new IllegalArgumentException("clientId, kid and key are required");
      }
      extraClients.put(kid, new ExtraClient(clientId, key));
      extraSigningKeys.put(kid, key);
      return this;
    }

    /** Starts the sandbox. */
    public PayeeMatchSandbox start() {
      if (matcher == null) {
        matcher = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();
      }
      if (euMatcher == null) {
        euMatcher =
            PayeeMatcher.builder()
                .rulePack(RulePack.classpath("eu"))
                .config(MatchConfig.epcRecommendations())
                .build();
      }
      if (publicHost == null) {
        publicHost = "0.0.0.0".equals(bindHost) || "::".equals(bindHost) ? "localhost" : bindHost;
      }
      try {
        return new PayeeMatchSandbox(this);
      } catch (IOException e) {
        throw new UncheckedIOException("Sandbox could not start", e);
      }
    }

    private static Map<String, Fault> standardFaults() {
      Map<String, Fault> m = new LinkedHashMap<>();
      m.put(key(SandboxScenarios.FAULT_TIMEOUT), Fault.delay(Duration.ofSeconds(10)));
      m.put(key(SandboxScenarios.FAULT_SERVER_ERROR), Fault.status(500));
      m.put(key(SandboxScenarios.FAULT_UNAVAILABLE), Fault.status(503, Duration.ofSeconds(1)));
      m.put(key(SandboxScenarios.FAULT_RATE_LIMITED), Fault.status(429, Duration.ofSeconds(1)));
      m.put(key(SandboxScenarios.FAULT_MALFORMED), Fault.malformedBody());
      m.put(key(SandboxScenarios.FAULT_BAD_SIGNATURE), Fault.badSignature());
      m.put(key(SandboxScenarios.FAULT_CONNECTION_CLOSED), Fault.closeConnection());
      m.put(key(SandboxScenarios.FAULT_SLOW), Fault.delay(Duration.ofSeconds(1)));
      m.put(SandboxEuScenarios.FAULT_TIMEOUT.value(), Fault.delay(Duration.ofSeconds(10)));
      m.put(SandboxEuScenarios.FAULT_SERVER_ERROR.value(), Fault.status(500));
      m.put(SandboxEuScenarios.FAULT_UNAVAILABLE.value(), Fault.status(503, Duration.ofSeconds(1)));
      m.put(
          SandboxEuScenarios.FAULT_RATE_LIMITED.value(), Fault.status(429, Duration.ofSeconds(1)));
      m.put(SandboxEuScenarios.FAULT_MALFORMED.value(), Fault.malformedBody());
      m.put(SandboxEuScenarios.FAULT_CONNECTION_CLOSED.value(), Fault.closeConnection());
      m.put(SandboxEuScenarios.FAULT_SLOW.value(), Fault.delay(Duration.ofSeconds(1)));
      return m;
    }
  }
}
