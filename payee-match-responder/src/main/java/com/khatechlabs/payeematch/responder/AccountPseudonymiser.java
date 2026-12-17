package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Replaces an account with a keyed hash (HMAC-SHA256) so audit records can be correlated without
 * holding account numbers. A plain hash would not do: UK account numbers are few enough to try them
 * all. Keep the key secret and the same across instances.
 *
 * <p>Thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class AccountPseudonymiser {

  /** Shortest key accepted, in bytes. */
  public static final int MIN_KEY_BYTES = 32;

  private final SecretKeySpec key;

  /** Uses {@code key}, at least {@link #MIN_KEY_BYTES} bytes long. */
  public AccountPseudonymiser(byte[] key) {
    if (key == null || key.length < MIN_KEY_BYTES) {
      throw new IllegalArgumentException(
          "audit identifier key must be at least " + MIN_KEY_BYTES + " bytes");
    }
    this.key = new SecretKeySpec(key.clone(), "HmacSHA256");
  }

  /** The reference for {@code account}: 22 URL-safe characters. */
  public String reference(UkAccount account) {
    return hmac(
        account.sortCode().digits()
            + ":"
            + account.accountNumber()
            + account.secondaryReference().map(r -> ":" + r).orElse(""));
  }

  /**
   * The reference for an IBAN: 22 URL-safe characters, computed over a prefixed text so it is kept
   * apart from UK references.
   */
  public String reference(Iban iban) {
    return hmac("iban:" + iban.value());
  }

  private String hmac(String text) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      byte[] digest = mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
      byte[] head = new byte[16];
      System.arraycopy(digest, 0, head, 0, head.length);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(head);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is unavailable", e);
    }
  }
}
