package com.khatechlabs.payeematch.protocol.uk;

import com.khatechlabs.payeematch.protocol.AccountIdentifier;
import java.util.Optional;

/**
 * A UK account: sort code, eight-digit account number and, for some building society accounts, a
 * secondary reference such as a roll number.
 *
 * <p>Account numbers of other lengths must first be converted with {@link UkAccountNumbers}.
 *
 * @param sortCode the sort code
 * @param accountNumber exactly eight digits
 * @param secondaryReference roll number or other reference, if the account needs one
 *
 * @author Navjyot Joshi
 */
public record UkAccount(
    SortCode sortCode, String accountNumber, Optional<String> secondaryReference)
    implements AccountIdentifier {

  /** Longest secondary reference accepted, in characters. */
  public static final int MAX_SECONDARY_REFERENCE = 18;

  /** Validates. */
  public UkAccount {
    if (sortCode == null) {
      throw new IllegalArgumentException("sortCode must not be null");
    }
    if (accountNumber == null
        || accountNumber.length() != 8
        || !SortCode.allDigits(accountNumber)) {
      throw new IllegalArgumentException("account number must be eight digits");
    }
    secondaryReference =
        secondaryReference == null
            ? Optional.empty()
            : secondaryReference.map(String::strip).filter(s -> !s.isEmpty());
    secondaryReference.ifPresent(UkAccount::checkReference);
  }

  /** An account without a secondary reference. */
  public static UkAccount of(String sortCode, String accountNumber) {
    return new UkAccount(SortCode.parse(sortCode), accountNumber, Optional.empty());
  }

  private static void checkReference(String reference) {
    if (reference.length() > MAX_SECONDARY_REFERENCE) {
      throw new IllegalArgumentException(
          "secondary reference is longer than " + MAX_SECONDARY_REFERENCE + " characters");
    }
    for (int i = 0; i < reference.length(); i++) {
      char ch = reference.charAt(i);
      if (ch < 0x20 || ch > 0x7e) {
        throw new IllegalArgumentException("secondary reference has an unsupported character");
      }
    }
  }

  @Override
  public String country() {
    return "GB";
  }
}
