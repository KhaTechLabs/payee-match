package com.khatechlabs.payeematch.responder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes one audit line per request to the logger {@code payeematch.audit}, as {@code key=value}
 * pairs. Lines hold the outcome, reason code, status, requester, timing and, if configured, the
 * keyed account reference; never a name. Route the logger to the institution's audit store.
 *
 * @author Navjyot Joshi
 */
public final class LoggingResponderListener implements ResponderListener {

  private static final Logger AUDIT = LoggerFactory.getLogger("payeematch.audit");

  @Override
  public void onCheck(CheckRecord r) {
    if (!AUDIT.isInfoEnabled()) {
      return;
    }
    StringBuilder line = new StringBuilder(160);
    line.append("check at=").append(r.receivedAt());
    line.append(" status=").append(r.status());
    r.outcome().ifPresent(o -> line.append(" outcome=").append(o));
    r.reasonCode().ifPresent(c -> line.append(" reason=").append(c));
    r.problem().ifPresent(p -> line.append(" problem=\"").append(p).append('"'));
    r.clientId().ifPresent(c -> line.append(" client=\"").append(safe(c)).append('"'));
    r.accountReference().ifPresent(a -> line.append(" account=").append(a));
    line.append(" ms=").append(r.elapsed().toMillis());
    AUDIT.info(line.toString());
  }

  /** Keeps a client identifier from breaking the line or forging fields. */
  private static String safe(String text) {
    StringBuilder out = new StringBuilder(Math.min(text.length(), 128));
    for (int i = 0; i < text.length() && out.length() < 128; i++) {
      char ch = text.charAt(i);
      out.append(ch < 0x20 || ch == '"' || ch == '\\' || ch == 0x7f ? '_' : ch);
    }
    return out.toString();
  }
}
