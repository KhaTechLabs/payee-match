package com.khatechlabs.payeematch.bench;

import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.uk.UkCopResponder;
import com.khatechlabs.payeematch.responder.ResponderEngine;
import com.khatechlabs.payeematch.responder.ResponderMode;
import com.khatechlabs.payeematch.responder.SignerCheck;
import com.khatechlabs.payeematch.sandbox.SandboxAccounts;
import com.khatechlabs.payeematch.sandbox.SandboxFormat;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * One request through {@link ResponderEngine#handle}: signature check, decoding, account lookup (in
 * memory), name matching, encoding and signing the answer. No network, TLS or HTTP framework, so
 * this is the responder's own CPU cost per request. Single thread.
 *
 * <p>{@code signing=NONE} leaves the cryptography out, so the difference to {@code ES256} and
 * {@code PS256} is the cost of checking one signature and making one. The replay cache is left out:
 * it adds one hash-map insert.
 *
 * @author Navjyot Joshi
 */
@BenchmarkMode({Mode.Throughput, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Thread)
public class ResponderEngineBenchmark {

  private static final String[] BODIES = {
    "{\"sortCode\":\"112233\",\"accountNumber\":\"10000001\",\"name\":\"Jonathan Smith\","
        + "\"accountType\":\"PERSONAL\"}",
    "{\"sortCode\":\"112233\",\"accountNumber\":\"10000001\",\"name\":\"Jonathon Smith\","
        + "\"accountType\":\"PERSONAL\"}",
    "{\"sortCode\":\"112233\",\"accountNumber\":\"10000003\",\"name\":\"Acme Trading Limited\","
        + "\"accountType\":\"BUSINESS\"}",
    "{\"sortCode\":\"112233\",\"accountNumber\":\"10000002\",\"name\":\"David Jones\","
        + "\"accountType\":\"PERSONAL\"}",
  };

  /** Message signing on requests and answers. */
  @Param({"NONE", "ES256", "PS256"})
  public String signing;

  private ResponderEngine engine;
  private ResponderEngine.Inbound[] requests;
  private int cursor;

  /** Builds the engine and signs the requests once per trial. */
  @Setup(Level.Trial)
  public void setUp() throws GeneralSecurityException {
    MessageSigning messageSigning = MessageSigning.none();
    DetachedJwsSigner requesterSigner = null;
    if (!signing.equals("NONE")) {
      JwsAlgorithm alg = JwsAlgorithm.valueOf(signing);
      KeyPair requester = keys(alg);
      KeyPair responder = keys(alg);
      requesterSigner = DetachedJwsSigner.builder(requester.getPrivate(), alg, "requester").build();
      messageSigning =
          MessageSigning.detachedJws(
              DetachedJwsSigner.builder(responder.getPrivate(), alg, "responder").build(),
              DetachedJwsVerifier.builder(
                      kid ->
                          kid.equals("requester")
                              ? Optional.of(requester.getPublic())
                              : Optional.empty())
                  .build());
    }
    SandboxAccounts accounts = SandboxAccounts.standard();
    PayeeMatcher matcher = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();
    engine =
        ResponderEngine.builder(
                new UkCopResponder(matcher), accounts::lookup, SandboxFormat.wireCodec())
            .mode(ResponderMode.PROXY)
            .messageSigning(messageSigning)
            .signerCheck(
                SignerCheck.keyOwner(
                    kid -> kid.equals("requester") ? Optional.of("requester") : Optional.empty()))
            .build();
    requests = new ResponderEngine.Inbound[BODIES.length];
    for (int i = 0; i < BODIES.length; i++) {
      byte[] body = BODIES[i].getBytes(StandardCharsets.UTF_8);
      ResponderEngine.Inbound in =
          ResponderEngine.Inbound.of(body).withForwardedClientId("requester");
      requests[i] = requesterSigner == null ? in : in.withSignature(requesterSigner.sign(body));
    }
    ResponderEngine.Outbound check = engine.handle(requests[0]);
    if (check.status() != 200) {
      throw new IllegalStateException("benchmark request failed: HTTP " + check.status());
    }
  }

  /** One request, cycling through a few different names and accounts. */
  @Benchmark
  public ResponderEngine.Outbound handle() {
    ResponderEngine.Inbound in = requests[cursor];
    cursor = (cursor + 1) % requests.length;
    return engine.handle(in);
  }

  private static KeyPair keys(JwsAlgorithm alg) throws GeneralSecurityException {
    if (alg == JwsAlgorithm.ES256) {
      KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
      g.initialize(new ECGenParameterSpec("secp256r1"));
      return g.generateKeyPair();
    }
    KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
    g.initialize(2048);
    return g.generateKeyPair();
  }
}
