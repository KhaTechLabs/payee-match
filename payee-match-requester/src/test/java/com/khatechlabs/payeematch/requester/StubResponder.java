package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.JwsVerificationException;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tools.jackson.databind.json.JsonMapper;

/**
 * A responding institution on a local port. By default it checks the request signature, answers
 * with the real UK answer logic and signs the answer; tests can queue other behaviour for the next
 * requests.
 *
 * @author Navjyot Joshi
 */
final class StubResponder implements AutoCloseable {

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

  static final JsonMapper JSON = new JsonMapper();
  private static final Fixtures.TestCodec CODEC = new Fixtures.TestCodec();

  private final HttpServer server;
  private final ExecutorService threads = Executors.newCachedThreadPool();
  private final DetachedJwsSigner signer;
  private final DetachedJwsVerifier verifier;
  private final Queue<Behaviour> queued = new ConcurrentLinkedQueue<>();
  final List<Received> received = new CopyOnWriteArrayList<>();

  StubResponder(DetachedJwsSigner signer, DetachedJwsVerifier verifier) throws IOException {
    this.signer = signer;
    this.verifier = verifier;
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(threads);
    server.createContext(
        "/cop",
        exchange -> {
          try (exchange) {
            byte[] body = exchange.getRequestBody().readAllBytes();
            received.add(new Received(Map.copyOf(exchange.getRequestHeaders()), body));
            Behaviour b = queued.poll();
            (b == null ? (Behaviour) this::answer : b).handle(exchange, body);
          }
        });
    server.start();
  }

  URI uri() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/cop");
  }

  Participant participant(String id) {
    return new Participant(id, uri());
  }

  /** Queues behaviour for the next request. */
  StubResponder then(Behaviour b) {
    queued.add(b);
    return this;
  }

  /** Queues a plain status with an optional body. */
  StubResponder thenStatus(int status, String body, String... headerPairs) {
    return then(
        (ex, in) -> {
          for (int i = 0; i < headerPairs.length; i += 2) {
            ex.getResponseHeaders().add(headerPairs[i], headerPairs[i + 1]);
          }
          send(ex, status, body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8));
        });
  }

  /** The real answer: checks the signature, runs the UK answer logic and signs the answer. */
  void answer(HttpExchange exchange, byte[] body) throws IOException {
    if (verifier != null) {
      String sig = exchange.getRequestHeaders().getFirst("x-jws-signature");
      try {
        if (sig == null) {
          throw new JwsVerificationException("missing");
        }
        verifier.verify(sig, body);
      } catch (JwsVerificationException e) {
        exchange.getResponseHeaders().add("Content-Type", "application/problem+json");
        send(exchange, 400, "{\"title\":\"Invalid signature\",\"status\":400}".getBytes(UTF8));
        return;
      }
    }
    PayeeCheckRequest request =
        CODEC.decodeRequest(JSON.readValue(body, Fixtures.CheckRequest.class));
    PayeeCheckResponse response =
        Fixtures.RESPONDER.respond(request, Fixtures.lookup((UkAccount) request.account()));
    sendSigned(exchange, JSON.writeValueAsBytes(CODEC.encodeResponse(response)));
  }

  /** Sends {@code out} with status 200 and a signature from the responder's key. */
  void sendSigned(HttpExchange exchange, byte[] out) throws IOException {
    Headers h = exchange.getResponseHeaders();
    h.add("Content-Type", "application/json");
    if (signer != null) {
      h.add("x-jws-signature", signer.sign(out));
    }
    send(exchange, 200, out);
  }

  static void send(HttpExchange exchange, int status, byte[] out) throws IOException {
    exchange.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
    if (out.length > 0) {
      try (OutputStream os = exchange.getResponseBody()) {
        os.write(out);
      }
    }
  }

  private static final java.nio.charset.Charset UTF8 = StandardCharsets.UTF_8;

  @Override
  public void close() {
    server.stop(0);
    threads.shutdownNow();
  }
}
