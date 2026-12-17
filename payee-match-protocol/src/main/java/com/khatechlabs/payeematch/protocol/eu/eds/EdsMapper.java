package com.khatechlabs.payeematch.protocol.eu.eds;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EdsEnvironment;
import com.khatechlabs.payeematch.protocol.eu.OptionPeriod;
import com.khatechlabs.payeematch.protocol.eu.VopEndpoint;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopRole;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Checks what a reader found against the rules of the EPC schema (EDS local file specification
 * EPC057-25, XSD and JSON schema of 22 July 2025) and converts it to {@link VopParticipant}s.
 *
 * <p>Addresses for operations other than {@code postVerificationOfPayeeRequests} are skipped, as
 * are roles this library does not know. Everything else that breaks a rule rejects the file.
 *
 * @author Navjyot Joshi
 */
final class EdsMapper {

  /** The only operation the VOP scheme has. */
  static final String VOP_OPERATION = "postVerificationOfPayeeRequests";

  private static final Pattern BIC = Pattern.compile("[A-Z0-9]{11}");
  private static final Pattern NAN = Pattern.compile("PSD[A-Z]{2}-[A-Z]{2,8}-.{1,20}");
  private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");
  private static final Pattern ROLE = Pattern.compile("[A-Z]{6}");
  private static final Pattern OPTION = Pattern.compile("[A-Z0-9]{6}");
  private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
  private static final Pattern DATE_TIME =
      Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z");
  private static final Pattern NUMBER = Pattern.compile("[0-9]{1,2}");
  private static final Pattern EMAIL =
      Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");

  private static final int MAX_NANS = 5;
  private static final int MAX_CONTACTS = 5;
  private static final int MAX_NAME = 140;
  private static final int MAX_URI = 2048;
  private static final int MAX_NOTE = 1000;

  private EdsMapper() {}

  static EdsFile map(EdsRaw.File raw) {
    Optional<LocalDate> fileDate = Optional.empty();
    Optional<Instant> effective = Optional.empty();
    EdsRaw.Header h = raw.header();
    if (h != null) {
      if (!"eds-vop-v1".equals(h.product())) {
        throw new EdsFormatException("Not an EDS file for VOP: product must be eds-vop-v1");
      }
      if (!"full".equals(h.fileType())) {
        throw new EdsFormatException("Only a full EDS file is supported: fileType must be full");
      }
      fileDate = Optional.of(date(h.fileDate(), "fileDate", "file"));
      effective = Optional.of(dateTime(h.effectiveDateTime(), "effectiveDateTime", "file"));
    }
    List<VopParticipant> out = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    int n = 0;
    for (EdsRaw.Participant p : raw.participants()) {
      n++;
      VopParticipant mapped = participant(p, n);
      if (!seen.add(mapped.bic().bic11())) {
        throw new EdsFormatException("participant " + n + ": its BIC is listed twice in the file");
      }
      out.add(mapped);
    }
    return new EdsFile(fileDate, effective, out);
  }

  private static VopParticipant participant(EdsRaw.Participant p, int n) {
    String where = "participant " + n;
    String bicText = required(p.bic, "participantBic", where);
    pattern(BIC, bicText, "participantBic", where);
    Bic bic = Bic.parse(bicText);
    where = "participant " + n + " (" + bic + ")";
    String name = required(p.name, "participantName", where);
    if (name.length() > MAX_NAME) {
      throw new EdsFormatException(where + ": participantName is longer than " + MAX_NAME);
    }
    pattern(COUNTRY, required(p.countryCode, "countryCode", where), "countryCode", where);
    if (p.nans.size() > MAX_NANS) {
      throw new EdsFormatException(where + ": more than " + MAX_NANS + " nans");
    }
    Set<String> authorisations = new LinkedHashSet<>();
    for (String nan : p.nans) {
      authorisations.add(pattern(NAN, nan, "nan", where));
    }
    if (p.operationalContacts.size() > MAX_CONTACTS) {
      throw new EdsFormatException(where + ": more than " + MAX_CONTACTS + " operationalContacts");
    }
    for (String email : p.operationalContacts) {
      pattern(EMAIL, email, "operationalContact email", where);
    }
    if (p.schemeCodes.size() != 1 || !"VOP".equals(p.schemeCodes.get(0))) {
      throw new EdsFormatException(where + ": scheme must be one entry with code VOP");
    }
    Set<VopRole> roles = new LinkedHashSet<>();
    for (String role : p.roles) {
      pattern(ROLE, role, "role code", where);
      for (VopRole known : VopRole.values()) {
        if (known.name().equals(role)) {
          roles.add(known);
        }
      }
    }
    Map<String, OptionPeriod> options = new TreeMap<>();
    for (EdsRaw.Option o : p.options) {
      pattern(OPTION, o.code(), "option code", where);
      LocalDate from = date(o.readinessDate(), "option readinessDate", where);
      Optional<LocalDate> until =
          blank(o.leavingDate())
              ? Optional.empty()
              : Optional.of(date(o.leavingDate(), "option leavingDate", where));
      if (until.isPresent() && until.get().isBefore(from)) {
        throw new EdsFormatException(where + ": an option leaves before it starts");
      }
      options.put(o.code(), new OptionPeriod(from, until));
    }
    LocalDate readiness = date(p.readinessDate, "readinessDate", where);
    Optional<LocalDate> leaving =
        blank(p.leavingDate)
            ? Optional.empty()
            : Optional.of(date(p.leavingDate, "leavingDate", where));
    if (leaving.isPresent() && leaving.get().isBefore(readiness)) {
      throw new EdsFormatException(where + ": leavingDate is before readinessDate");
    }
    List<VopEndpoint> endpoints = new ArrayList<>();
    Set<Bic> held = new LinkedHashSet<>();
    for (EdsRaw.Uri u : p.uris) {
      if (!VOP_OPERATION.equals(u.operation())) {
        continue;
      }
      VopEndpoint e = endpoint(u, where);
      endpoints.add(e);
      held.addAll(e.accountHoldingBics());
    }
    return new VopParticipant(
        bic, authorisations, endpoints, options, roles, held, Optional.of(readiness), leaving);
  }

  private static VopEndpoint endpoint(EdsRaw.Uri u, String where) {
    String env = required(u.environment(), "environment", where);
    EdsEnvironment environment =
        switch (env) {
          case "L" -> EdsEnvironment.LIVE;
          case "T" -> EdsEnvironment.TEST;
          default -> throw new EdsFormatException(where + ": environment must be L or T");
        };
    String text = required(u.apiUri(), "apiUri", where);
    if (text.length() > MAX_URI) {
      throw new EdsFormatException(where + ": apiUri is longer than " + MAX_URI);
    }
    URI uri;
    try {
      uri = new URI(text);
    } catch (URISyntaxException e) {
      throw new EdsFormatException(where + ": apiUri is not a valid address");
    }
    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
      throw new EdsFormatException(where + ": apiUri must be an https address");
    }
    int version = number(u.apiVersion(), "apiVersion", where);
    int priority = number(u.priorityNumber(), "priorityNumber", where);
    if (priority < 1) {
      throw new EdsFormatException(where + ": priorityNumber starts at 1");
    }
    if (u.accountHoldingBics() == null || u.accountHoldingBics().isEmpty()) {
      throw new EdsFormatException(where + ": an address needs at least one accountHoldingBic");
    }
    Set<Bic> bics = new LinkedHashSet<>();
    for (String b : u.accountHoldingBics()) {
      pattern(BIC, b, "accountHoldingBic", where);
      bics.add(Bic.parse(b));
    }
    Instant from = dateTime(u.startDateTime(), "startDateTime", where);
    Optional<Instant> until =
        blank(u.endDateTime())
            ? Optional.empty()
            : Optional.of(dateTime(u.endDateTime(), "endDateTime", where));
    if (until.isPresent() && !until.get().isAfter(from)) {
      throw new EdsFormatException(where + ": endDateTime is not after startDateTime");
    }
    if (u.note() != null && u.note().length() > MAX_NOTE) {
      throw new EdsFormatException(where + ": note is longer than " + MAX_NOTE);
    }
    return new VopEndpoint(uri, environment, version, priority, from, until, bics);
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }

  private static String required(String value, String field, String where) {
    if (blank(value)) {
      throw new EdsFormatException(where + ": " + field + " is missing");
    }
    return value.strip();
  }

  private static String pattern(Pattern p, String value, String field, String where) {
    if (value == null || !p.matcher(value).matches()) {
      throw new EdsFormatException(where + ": " + field + " is not in the form the EDS defines");
    }
    return value;
  }

  private static int number(String value, String field, String where) {
    String v = required(value, field, where);
    pattern(NUMBER, v, field, where);
    return Integer.parseInt(v);
  }

  private static LocalDate date(String value, String field, String where) {
    String v = required(value, field, where);
    pattern(DATE, v, field, where);
    try {
      return LocalDate.parse(v);
    } catch (DateTimeParseException e) {
      throw new EdsFormatException(where + ": " + field + " is not a real date");
    }
  }

  private static Instant dateTime(String value, String field, String where) {
    String v = required(value, field, where);
    pattern(DATE_TIME, v, field, where);
    try {
      return Instant.parse(v);
    } catch (DateTimeParseException e) {
      throw new EdsFormatException(where + ": " + field + " is not a real date and time");
    }
  }
}
