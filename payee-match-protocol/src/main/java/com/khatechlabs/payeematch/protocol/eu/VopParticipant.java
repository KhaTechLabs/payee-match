package com.khatechlabs.payeematch.protocol.eu;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A participant of the VOP scheme as listed in the EPC Directory Service (EDS).
 *
 * <p>A participant may serve more than one bank: a routing and validation mechanism (RVM) answers
 * for the BICs in {@code accountHoldingBics}, while {@code bic} is the BIC that identifies the
 * participant itself and goes with its certificate.
 *
 * @param bic the participant's BIC (the EDS {@code participantBic})
 * @param authorisations the PSD2 identifiers of the participant's certificates, as written in their
 *     organizationIdentifier ({@code PSDDE-BAFIN-123456}); a request from this BIC must come with a
 *     certificate carrying one of them. Compared without regard to case
 * @param endpoints the API addresses, with environment, priority and validity; may be empty
 * @param options the scheme options the participant offers, by option code ({@code VERLEI}, {@code
 *     VERBIC}, {@code VCTXID}, {@code VCPROP} and so on), with the days they are in force
 * @param roles the roles in the scheme; empty when the entry does not say, which is read as
 *     allowing both
 * @param accountHoldingBics the BICs of the banks whose accounts this participant answers for, in
 *     addition to its own
 * @param readiness the first day of the participant's adherence, if known
 * @param leaving the last day of the participant's adherence, if it is leaving
 *
 * @author Navjyot Joshi
 */
public record VopParticipant(
    Bic bic,
    Set<String> authorisations,
    List<VopEndpoint> endpoints,
    Map<String, OptionPeriod> options,
    Set<VopRole> roles,
    Set<Bic> accountHoldingBics,
    Optional<LocalDate> readiness,
    Optional<LocalDate> leaving) {

  private static final Set<String> ISO_CODES =
      Set.of(
          "BANK", "CBID", "CHID", "CINC", "COID", "CUST", "DUNS", "EMPL", "GS1G", "SREN", "SRET",
          "TXID", "BDID", "BOID");

  /** Validates and copies. */
  public VopParticipant {
    if (bic == null) {
      throw new IllegalArgumentException("bic must not be null");
    }
    authorisations = upper(authorisations);
    endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
    TreeMap<String, OptionPeriod> copy = new TreeMap<>();
    if (options != null) {
      options.forEach((k, v) -> copy.put(k.toUpperCase(Locale.ROOT), v));
    }
    options = Collections.unmodifiableMap(copy);
    roles = roles == null ? Set.of() : Set.copyOf(roles);
    accountHoldingBics = accountHoldingBics == null ? Set.of() : Set.copyOf(accountHoldingBics);
    readiness = readiness == null ? Optional.empty() : readiness;
    leaving = leaving == null ? Optional.empty() : leaving;
  }

  /**
   * A participant with one live address and the given identification-code names, in force at all
   * times. A name that is {@code LEI} or {@code BIC} becomes the option {@code VERLEI} or {@code
   * VERBIC}; one of the ISO codes ({@code TXID} and so on) becomes {@code VC} and the code; any
   * other name stands for {@code VCPROP}.
   */
  public VopParticipant(
      Bic bic,
      Set<String> authorisations,
      Optional<URI> endpoint,
      Set<String> identificationSchemes) {
    this(
        bic,
        authorisations,
        endpoint == null
            ? List.of()
            : endpoint.map(u -> List.of(VopEndpoint.live(u))).orElse(List.of()),
        optionsFor(identificationSchemes),
        Set.of(),
        Set.of(),
        Optional.empty(),
        Optional.empty());
  }

  /** The option code that stands for supporting an identification code of this name. */
  public static String optionFor(String scheme) {
    String s = scheme.toUpperCase(Locale.ROOT);
    return switch (s) {
      case "LEI" -> "VERLEI";
      case "BIC" -> "VERBIC";
      default -> ISO_CODES.contains(s) ? "VC" + s : "VCPROP";
    };
  }

  /** Whether {@code authorisation} (as in a certificate) is one of this participant's. */
  public boolean hasAuthorisation(String authorisation) {
    return authorisation != null && authorisations.contains(authorisation.toUpperCase(Locale.ROOT));
  }

  /** Whether the participant answers requests: it has the role, or the entry names no roles. */
  public boolean canRespond() {
    return roles.isEmpty() || roles.contains(VopRole.RESPON);
  }

  /** Whether the participant sends requests: it has the role, or the entry names no roles. */
  public boolean canRequest() {
    return roles.isEmpty() || roles.contains(VopRole.REQUES);
  }

  /** Whether the participant adheres to the scheme on {@code day}. */
  public boolean isActiveOn(LocalDate day) {
    return readiness.map(r -> !day.isBefore(r)).orElse(true)
        && leaving.map(l -> !day.isAfter(l)).orElse(true);
  }

  /**
   * The identification-code names supported on {@code day}: {@code LEI}, {@code BIC} and the ISO
   * codes by name. Support for a proprietary code is shown by {@link #supportsProprietaryCodes}.
   */
  public Set<String> identificationSchemes(LocalDate day) {
    return schemes(day);
  }

  /** The names of all identification codes the entry declares, whatever their dates. */
  public Set<String> identificationSchemes() {
    return schemes(null);
  }

  /** Whether a proprietary identification code is supported on {@code day} ({@code VCPROP}). */
  public boolean supportsProprietaryCodes(LocalDate day) {
    OptionPeriod p = options.get("VCPROP");
    return p != null && p.isActiveOn(day);
  }

  /**
   * Whether an identification code of this scheme name (as in the request) is supported on {@code
   * day}: LEI, BIC and the ISO codes by their option, any other name by {@code VCPROP}.
   */
  public boolean supportsScheme(String scheme, LocalDate day) {
    OptionPeriod p = options.get(optionFor(scheme));
    return p != null && p.isActiveOn(day);
  }

  /**
   * The addresses to try for {@code environment} at {@code now}, primary first: only records that
   * are valid at {@code now} and serve {@code apiVersion}, in priority order.
   */
  public List<URI> addresses(EdsEnvironment environment, int apiVersion, Instant now) {
    return addresses(environment, apiVersion, now, null);
  }

  /**
   * As {@link #addresses(EdsEnvironment, int, Instant)}, but only the addresses that answer for the
   * account of a bank with BIC {@code payeeBic}. A {@code null} BIC takes every address.
   */
  public List<URI> addresses(
      EdsEnvironment environment, int apiVersion, Instant now, Bic payeeBic) {
    List<VopEndpoint> valid = new ArrayList<>();
    for (VopEndpoint e : endpoints) {
      if (e.environment() == environment
          && e.apiVersion() == apiVersion
          && e.isValidAt(now)
          && (payeeBic == null || e.serves(payeeBic))) {
        valid.add(e);
      }
    }
    valid.sort(Comparator.comparingInt(VopEndpoint::priority));
    return valid.stream().map(VopEndpoint::uri).distinct().toList();
  }

  private static Map<String, OptionPeriod> optionsFor(Set<String> schemes) {
    Map<String, OptionPeriod> out = new TreeMap<>();
    if (schemes != null) {
      for (String s : schemes) {
        out.put(optionFor(s), OptionPeriod.always());
      }
    }
    return out;
  }

  private static Set<String> upper(Set<String> values) {
    if (values == null) {
      return Set.of();
    }
    TreeSet<String> out = new TreeSet<>();
    for (String v : values) {
      out.add(v.toUpperCase(Locale.ROOT));
    }
    return Collections.unmodifiableSet(out);
  }

  private Set<String> schemes(LocalDate day) {
    TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    options.forEach(
        (code, period) -> {
          if (day != null && !period.isActiveOn(day)) {
            return;
          }
          if (code.equals("VERLEI")) {
            out.add("LEI");
          } else if (code.equals("VERBIC")) {
            out.add("BIC");
          } else if (code.startsWith("VC") && !code.equals("VCPROP")) {
            out.add(code.substring(2));
          }
        });
    return out;
  }
}
