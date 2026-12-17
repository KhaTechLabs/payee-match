package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcVopCodec;
import com.khatechlabs.payeematch.protocol.eu.EpcVopResponder;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import com.khatechlabs.payeematch.protocol.eu.VopAccountLookup;
import com.khatechlabs.payeematch.protocol.eu.VopCheck;
import com.khatechlabs.payeematch.protocol.eu.VopException;
import com.khatechlabs.payeematch.protocol.eu.VopTimestamp;
import com.khatechlabs.payeematch.protocol.eu.VopWire;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * A responding PSP on a local port. By default it answers with the real EPC answer logic for two
 * accounts; tests can queue other behaviour for the next requests.
 *
 * @author Navjyot Joshi
 */
final class StubVopResponder implements AutoCloseable {

  static final String PERSON_IBAN = "DE89370400440532013000";
  static final String COMPANY_IBAN = "DE62370400440532013001";
  static final String LEI = "5299009N8OZ9BFHT6V31";

  /** One received request. The body array is only read by tests. */
  @SuppressWarnings("ArrayRecordComponent")
  record Received(Map<String, List<String>> headers, byte[] body) {
    String header(String name) {
      for (Map.Entry<String, List<String>> e : headers.entrySet()) {
        if (e.getKey().equalsIgnoreCase(name)) {
          return e.getValue().get(0);
        }
      }
      return null;
    }
  }

  /** What to do with one request. */
  @FunctionalInterface
  interface Behaviour {
    void handle(HttpExchange exchange, byte[] body) throws IOException;
  }

  static final JsonMapper STRICT =
      JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  private static final EpcVopResponder RESPONDER =
      new EpcVopResponder(
          PayeeMatcher.builder()
              .rulePack(RulePack.classpath("eu"))
              .config(MatchConfig.epcRecommendations())
              .build(),
          Set.of("LEI"),
          Set.of(Bic.parse("BNPAFRPP")));

  private final HttpServer server;
  private final ExecutorService threads = Executors.newCachedThreadPool();
  private final Queue<Behaviour> queued = new ConcurrentLinkedQueue<>();
  final List<Received> received = new CopyOnWriteArrayList<>();

  StubVopResponder() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(threads);
    com.sun.net.httpserver.HttpHandler handler =
        exchange -> {
          try (exchange) {
            byte[] body = exchange.getRequestBody().readAllBytes();
            received.add(new Received(Map.copyOf(exchange.getRequestHeaders()), body));
            Behaviour b = queued.poll();
            (b == null ? (Behaviour) StubVopResponder::answer : b).handle(exchange, body);
          }
        };
    server.createContext(VopWire.PATH, handler);
    server.createContext(PREFIXED_PATH, handler);
    server.start();
  }

  /** A second path the stub answers on, to show that the directory's address is used as given. */
  static final String PREFIXED_PATH = "/api" + VopWire.PATH;

  /** The same endpoint under {@link #PREFIXED_PATH}. */
  URI prefixedEndpoint() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + PREFIXED_PATH);
  }

  /** The full endpoint address, path included, as the EPC Directory Service lists it. */
  URI endpoint() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + VopWire.PATH);
  }

  /** Handles the next request with {@code b} instead of answering. */
  void then(Behaviour b) {
    queued.add(b);
  }

  static void answer(HttpExchange ex, byte[] body) throws IOException {
    String id = ex.getRequestHeaders().getFirst(VopWire.REQUEST_ID);
    try {
      VopCheck check =
          EpcVopCodec.decodeRequest(
              id,
              ex.getRequestHeaders().getFirst(VopWire.REQUEST_TIMESTAMP),
              STRICT.readValue(body, VopWire.Request.class));
      VopAccountLookup lookup =
          switch (check.iban().value()) {
            case PERSON_IBAN ->
                VopAccountLookup.found(RegisteredAccount.of("Jürgen Müller", AccountType.PERSONAL));
            case COMPANY_IBAN ->
                VopAccountLookup.found(
                    RegisteredAccount.of("Acme Handels GmbH", AccountType.BUSINESS),
                    List.of(PartyIdentifier.lei(LEI)));
            default -> VopAccountLookup.notFound();
          };
      VopWire.Response response = EpcVopCodec.encodeResponse(RESPONDER.respond(check, lookup));
      ex.getResponseHeaders().add(VopWire.REQUEST_ID, id);
      send(ex, 200, "application/json", STRICT.writeValueAsBytes(response));
    } catch (VopException e) {
      send(
          ex, e.code().status(), VopWire.PROBLEM_JSON, STRICT.writeValueAsBytes(e.toProblemBody()));
    }
  }

  static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
    ex.getResponseHeaders().add("Content-Type", type);
    ex.getResponseHeaders().add(VopWire.RESPONSE_TIMESTAMP, VopTimestamp.format(Instant.now()));
    ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
    if (body.length > 0) {
      try (OutputStream out = ex.getResponseBody()) {
        out.write(body);
      }
    }
  }

  static void sendJson(HttpExchange ex, int status, String json) throws IOException {
    String type = status == 200 ? "application/json" : VopWire.PROBLEM_JSON;
    send(ex, status, type, json.getBytes(StandardCharsets.UTF_8));
  }

  @Override
  public void close() {
    server.stop(0);
    threads.shutdownNow();
  }
}
