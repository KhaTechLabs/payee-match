package com.khatechlabs.payeematch.security.tls;

import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Finds certificates that expire soon, so an expiring transport or signing certificate is noticed
 * before connections start failing. Call it from a scheduled job or a health check.
 *
 * @author Navjyot Joshi
 */
public final class CertificateExpiry {

  /** A certificate that expires within the window, or has already expired. */
  public record Expiring(String alias, String subject, Instant notAfter, boolean expired) {}

  private CertificateExpiry() {}

  /** Certificates in the store, including chains, that expire within {@code window}. */
  public static List<Expiring> within(KeyStore store, Duration window, Clock clock)
      throws KeyStoreException {
    Instant now = clock.instant();
    Instant limit = now.plus(window);
    List<Expiring> out = new ArrayList<>();
    for (String alias : Collections.list(store.aliases())) {
      Certificate[] chain = store.getCertificateChain(alias);
      if (chain == null) {
        Certificate single = store.getCertificate(alias);
        chain = single == null ? new Certificate[0] : new Certificate[] {single};
      }
      for (Certificate c : chain) {
        if (c instanceof X509Certificate x) {
          Instant notAfter = x.getNotAfter().toInstant();
          if (!notAfter.isAfter(limit)) {
            out.add(
                new Expiring(
                    alias,
                    x.getSubjectX500Principal().getName(),
                    notAfter,
                    !notAfter.isAfter(now)));
          }
        }
      }
    }
    return out;
  }
}
