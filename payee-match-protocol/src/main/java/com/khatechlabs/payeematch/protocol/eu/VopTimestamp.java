package com.khatechlabs.payeematch.protocol.eu;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The timestamp format of the {@code X-Request-Timestamp} and {@code X-Response-Timestamp} headers:
 * ISO 8601 with a time zone, milliseconds without trailing zeros ({@code 2025-07-10T14:36:25.46Z},
 * not {@code .460Z}; {@code 2025-07-10T14:36:25Z} for whole seconds).
 *
 * @author Navjyot Joshi
 */
public final class VopTimestamp {

  /** The pattern the specification gives for this format. */
  private static final Pattern FORMAT =
      Pattern.compile(
          "[0-9]{4}(-[0-9]{2}){2}T[0-9]{2}(:[0-9]{2}){2}(\\.[0-9]{0,2}[1-9])?"
              + "(Z|([-+][0-9]{2}(:[0-9]{2})?))");

  private VopTimestamp() {}

  /** Writes {@code instant} in UTC, truncated to milliseconds, without trailing zeros. */
  public static String format(Instant instant) {
    OffsetDateTime t = instant.truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC);
    String base =
        String.format(
            Locale.ROOT,
            "%04d-%02d-%02dT%02d:%02d:%02d",
            t.getYear(),
            t.getMonthValue(),
            t.getDayOfMonth(),
            t.getHour(),
            t.getMinute(),
            t.getSecond());
    int millis = t.getNano() / 1_000_000;
    if (millis == 0) {
      return base + "Z";
    }
    String fraction = String.format(Locale.ROOT, "%03d", millis);
    int end = fraction.length();
    while (fraction.charAt(end - 1) == '0') {
      end--;
    }
    return base + "." + fraction.substring(0, end) + "Z";
  }

  /**
   * Reads a timestamp.
   *
   * @throws VopException with {@link VopErrorCode#TIMESTAMP_INVALID} if it is missing or not in the
   *     format
   */
  public static OffsetDateTime parse(String text) {
    if (text == null || !FORMAT.matcher(text).matches()) {
      throw new VopException(
          VopErrorCode.TIMESTAMP_INVALID, "Timestamp missing or not in the required format", null);
    }
    String iso = text;
    // A numeric offset may omit its minutes (+02); java.time needs them.
    if (!iso.endsWith("Z") && iso.charAt(iso.length() - 3) != ':') {
      iso = iso + ":00";
    }
    try {
      return OffsetDateTime.parse(iso);
    } catch (DateTimeParseException e) {
      throw new VopException(VopErrorCode.TIMESTAMP_INVALID, "Timestamp is not a valid time", null);
    }
  }

  /**
   * Reads a request timestamp and checks that it lies in the accepted window around {@code now}.
   *
   * @param maxAge how far in the past it may be
   * @param maxAhead how far in the future it may be, to allow for clock differences
   * @throws VopException with {@link VopErrorCode#TIMESTAMP_INVALID} otherwise
   */
  public static OffsetDateTime check(String text, Instant now, Duration maxAge, Duration maxAhead) {
    OffsetDateTime t = parse(text);
    Instant at = t.toInstant();
    if (at.isAfter(now.plus(maxAhead))) {
      throw new VopException(VopErrorCode.TIMESTAMP_INVALID, "Timestamp is in the future", null);
    }
    if (at.isBefore(now.minus(maxAge))) {
      throw new VopException(VopErrorCode.TIMESTAMP_INVALID, "Timestamp is too old", null);
    }
    return t;
  }
}
