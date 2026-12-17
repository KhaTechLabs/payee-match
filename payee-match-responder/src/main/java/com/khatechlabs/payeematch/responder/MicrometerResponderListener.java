package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Records every request as the timer {@code payeematch.responder.requests}, tagged with the HTTP
 * status, outcome and reason code. The spread of outcomes over time is itself a calibration signal:
 * a sudden rise in close matches usually means data or rules changed.
 *
 * @author Navjyot Joshi
 */
public final class MicrometerResponderListener implements ResponderListener {

  /** Name of the timer. */
  public static final String METRIC = "payeematch.responder.requests";

  private final MeterRegistry registry;

  /** Records into {@code registry}. */
  public MicrometerResponderListener(MeterRegistry registry) {
    if (registry == null) {
      throw new IllegalArgumentException("registry must not be null");
    }
    this.registry = registry;
  }

  @Override
  public void onCheck(CheckRecord r) {
    Timer.builder(METRIC)
        .description("Payee checks answered by the responder")
        .tag("status", Integer.toString(r.status()))
        .tag("outcome", r.outcome().map(CheckOutcome::name).orElse("none"))
        .tag("reason", r.reasonCode().orElse("none"))
        .register(registry)
        .record(r.elapsed());
  }
}
