package com.khatechlabs.payeematch.protocol.eu;

import java.time.LocalDate;
import java.util.Optional;

/**
 * When a scheme option, such as support for LEI as identification code, is in force: from its
 * readiness date, and until its leaving date if it has one (both days included).
 *
 * @param readiness the first day of the option
 * @param leaving the last day of the option, if it is to be removed
 *
 * @author Navjyot Joshi
 */
public record OptionPeriod(LocalDate readiness, Optional<LocalDate> leaving) {

  /** Validates. */
  public OptionPeriod {
    if (readiness == null) {
      throw new IllegalArgumentException("readiness must not be null");
    }
    leaving = leaving == null ? Optional.empty() : leaving;
    if (leaving.isPresent() && leaving.get().isBefore(readiness)) {
      throw new IllegalArgumentException("leaving date is before the readiness date");
    }
  }

  /** An option that has no end, from {@code readiness}. */
  public static OptionPeriod from(LocalDate readiness) {
    return new OptionPeriod(readiness, Optional.empty());
  }

  /** An option in force on every day. */
  public static OptionPeriod always() {
    return new OptionPeriod(LocalDate.MIN, Optional.empty());
  }

  /** Whether the option is in force on {@code day}. */
  public boolean isActiveOn(LocalDate day) {
    return !day.isBefore(readiness) && leaving.map(l -> !day.isAfter(l)).orElse(true);
  }
}
