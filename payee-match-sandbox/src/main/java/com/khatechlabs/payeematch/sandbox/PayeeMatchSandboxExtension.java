package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.requester.EpcVopClient;
import com.khatechlabs.payeematch.requester.UkCopClient;
import java.util.function.Supplier;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;

/**
 * Runs a {@link PayeeMatchSandbox} for a JUnit 5 test class.
 *
 * <pre>{@code
 * class PaymentFlowTest {
 *
 *   @RegisterExtension
 *   static final PayeeMatchSandboxExtension SANDBOX = new PayeeMatchSandboxExtension();
 *
 *   @Test
 *   void warnsOnCloseMatch(UkCopClient client) {
 *     VerificationResult r = client.verify(new PayeeCheckRequest(
 *         SandboxScenarios.PERSONAL, "Jonathon Smith", AccountType.PERSONAL));
 *     assertEquals(CheckOutcome.CLOSE_MATCH, r.outcome());
 *   }
 * }
 * }</pre>
 *
 * <p>Registered on a static field, one sandbox serves the whole class; on an instance field, each
 * test gets its own. Faults set with {@link PayeeMatchSandbox#fault} and the recorded checks are
 * cleared after each test. Test methods can take a {@link PayeeMatchSandbox} or a ready {@link
 * UkCopClient} or {@link EpcVopClient} as a parameter. It can also be used with
 * {@code @ExtendWith}, which gives the default sandbox.
 *
 * @author Navjyot Joshi
 */
public final class PayeeMatchSandboxExtension
    implements BeforeAllCallback,
        AfterAllCallback,
        BeforeEachCallback,
        AfterEachCallback,
        ParameterResolver {

  private final Supplier<PayeeMatchSandbox> factory;
  private PayeeMatchSandbox sandbox;
  private UkCopClient client;
  private EpcVopClient euClient;
  private boolean perClass;

  /** A sandbox with the default settings. */
  public PayeeMatchSandboxExtension() {
    this(PayeeMatchSandbox.builder());
  }

  /** A sandbox from {@code builder}, started when the tests start. */
  public PayeeMatchSandboxExtension(PayeeMatchSandbox.Builder builder) {
    if (builder == null) {
      throw new IllegalArgumentException("builder must not be null");
    }
    this.factory = builder::start;
  }

  /** The running sandbox. */
  public PayeeMatchSandbox sandbox() {
    if (sandbox == null) {
      throw new IllegalStateException("the sandbox is not running");
    }
    return sandbox;
  }

  /** A requester client for the running sandbox, made on first use. */
  public synchronized UkCopClient client() {
    if (client == null) {
      client = sandbox().newClient();
    }
    return client;
  }

  /** An EU requester client for the running sandbox, made on first use. */
  public synchronized EpcVopClient euClient() {
    if (euClient == null) {
      euClient = sandbox().newEuClient();
    }
    return euClient;
  }

  @Override
  public void beforeAll(ExtensionContext context) {
    perClass = true;
    startIfNeeded();
  }

  @Override
  public void beforeEach(ExtensionContext context) {
    startIfNeeded();
  }

  @Override
  public void afterEach(ExtensionContext context) {
    if (sandbox == null) {
      return;
    }
    if (perClass) {
      sandbox.reset();
    } else {
      stop();
    }
  }

  @Override
  public void afterAll(ExtensionContext context) {
    stop();
  }

  @Override
  public boolean supportsParameter(ParameterContext parameter, ExtensionContext context) {
    Class<?> type = parameter.getParameter().getType();
    return type == PayeeMatchSandbox.class
        || type == UkCopClient.class
        || type == EpcVopClient.class;
  }

  @Override
  public Object resolveParameter(ParameterContext parameter, ExtensionContext context) {
    startIfNeeded();
    Class<?> type = parameter.getParameter().getType();
    if (type == UkCopClient.class) {
      return client();
    }
    return type == EpcVopClient.class ? euClient() : sandbox();
  }

  private synchronized void startIfNeeded() {
    if (sandbox == null) {
      sandbox = factory.get();
    }
  }

  private synchronized void stop() {
    if (euClient != null) {
      euClient.close();
      euClient = null;
    }
    if (client != null) {
      client.close();
      client = null;
    }
    if (sandbox != null) {
      sandbox.close();
      sandbox = null;
    }
  }
}
