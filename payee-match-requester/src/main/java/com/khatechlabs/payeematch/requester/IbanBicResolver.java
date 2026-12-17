package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Finds the PSP that holds an IBAN, so that a Verification Of Payee request can be sent to it. The
 * EPC Directory Service lists PSPs by BIC, not by IBAN; the BIC comes from the payment itself when
 * the payer gave it, or from an IBAN-to-BIC table such as a national bank-code register or a
 * commercial IBAN directory. Implementations must be thread-safe and fast.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface IbanBicResolver {

  /** The BIC of the PSP that holds {@code iban}, if known. */
  Optional<Bic> find(Iban iban);

  /** A resolver that knows no IBAN: every check must name the payee's PSP. */
  static IbanBicResolver none() {
    return iban -> Optional.empty();
  }

  /**
   * A resolver from a fixed table of IBAN prefixes. A key is the country code followed by the start
   * of the BBAN, usually the bank code, without the check digits: {@code DE37040044} matches {@code
   * DE89 3704 0044 0532 0130 00}. Spaces in keys are ignored and the longest matching key wins.
   *
   * @throws IllegalArgumentException if a key is shorter than 3 characters or a value is null
   */
  static IbanBicResolver byPrefix(Map<String, Bic> table) {
    if (table == null) {
      throw new IllegalArgumentException("table must not be null");
    }
    TreeMap<String, Bic> copy = new TreeMap<>();
    table.forEach(
        (k, v) -> {
          String key = k == null ? "" : k.replace(" ", "").toUpperCase(Locale.ROOT);
          if (key.length() < 3 || v == null) {
            throw new IllegalArgumentException(
                "Each key needs a country code and a bank code, and a BIC");
          }
          copy.put(key, v);
        });
    return iban -> {
      String domestic = iban.country() + iban.bban();
      for (int n = domestic.length(); n >= 3; n--) {
        Bic bic = copy.get(domestic.substring(0, n));
        if (bic != null) {
          return Optional.of(bic);
        }
      }
      return Optional.empty();
    };
  }
}
