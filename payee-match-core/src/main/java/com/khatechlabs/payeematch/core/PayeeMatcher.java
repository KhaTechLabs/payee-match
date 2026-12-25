package com.khatechlabs.payeematch.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides whether a payee name supplied by a payer matches the name registered on an account.
 * Immutable and thread-safe; build once and share.
 *
 * <p>Deterministic: the same request, configuration and rule pack always give the same result. The
 * core never logs or transmits names.
 *
 * @author Navjyot Joshi
 */
public final class PayeeMatcher {

  private static final double CLAMP_EPSILON = 0.0001;

  private enum Kind {
    LEGAL,
    TRADING,
    JOINT_HOLDER
  }

  /** A registered name, parsed once so it is not re-tokenised for every submitted part. */
  private record Candidate(String display, Kind kind, ParsedName parsed) {}

  private record Scored(
      double score,
      MatchOutcome ceiling,
      EnumSet<ReasonCode> reasons,
      String display,
      MatchOutcome outcome) {}

  /** Parses each distinct text once per request and path; one instance per evaluation. */
  private static final class Parses {
    private final RulePack pack;
    private final boolean sepa;
    private final boolean phonetic;
    private Map<String, ParsedName> personal;
    private Map<String, ParsedName> business;

    Parses(RulePack pack, boolean sepa, boolean phonetic) {
      this.pack = pack;
      this.sepa = sepa;
      this.phonetic = phonetic;
    }

    ParsedName get(String text, boolean forPersonal) {
      Map<String, ParsedName> cache;
      if (forPersonal) {
        cache = personal == null ? (personal = new HashMap<>(8)) : personal;
      } else {
        cache = business == null ? (business = new HashMap<>(8)) : business;
      }
      ParsedName parsed = cache.get(text);
      if (parsed == null) {
        parsed = NameParser.parse(text, forPersonal, pack, sepa, phonetic);
        cache.put(text, parsed);
      }
      return parsed;
    }
  }

  private final MatchConfig config;
  private final Map<String, RulePack> packsByCountry;
  private final RulePack fallback;

  private PayeeMatcher(MatchConfig config, Map<String, RulePack> packs, RulePack fallback) {
    this.config = config;
    this.packsByCountry = packs;
    this.fallback = fallback;
  }

  /** Starts building a matcher. */
  public static Builder builder() {
    return new Builder();
  }

  /** The configuration this matcher was built with. */
  public MatchConfig config() {
    return config;
  }

  /** Compares the submitted name with the registered name(s) of the request. */
  public MatchResult evaluate(MatchRequest request) {
    checkLimits(request);
    RulePack pack =
        packsByCountry.getOrDefault(request.country().toUpperCase(Locale.ROOT), fallback);
    Parses parses = new Parses(pack, config.sepaConversionEquivalent(), config.phoneticMatch());
    return switch (request.accountType()) {
      case PERSONAL -> toResult(run(request, pack, parses, true), AccountType.PERSONAL, pack);
      case BUSINESS -> toResult(run(request, pack, parses, false), AccountType.BUSINESS, pack);
      case UNKNOWN -> {
        if (carriesLegalForm(request, pack, parses)) {
          yield toResult(run(request, pack, parses, false), AccountType.BUSINESS, pack);
        }
        Scored personal = run(request, pack, parses, true);
        Scored business = run(request, pack, parses, false);
        boolean businessWins = better(business, personal);
        yield businessWins
            ? toResult(business, AccountType.BUSINESS, pack)
            : toResult(personal, AccountType.PERSONAL, pack);
      }
    };
  }

  /** Evaluates many requests in order. */
  public List<MatchResult> evaluateAll(List<MatchRequest> requests) {
    List<MatchResult> out = new ArrayList<>(requests.size());
    for (MatchRequest r : requests) {
      out.add(evaluate(r));
    }
    return out;
  }

  /** Rejects oversize requests before any matching work. Messages never contain names. */
  private void checkLimits(MatchRequest request) {
    MatchLimits limits = config.limits();
    checkName("submittedName", request.submittedName(), limits);
    checkName("registeredName", request.registeredName(), limits);
    checkList("tradingNames", request.tradingNames(), limits);
    checkList("jointHolders", request.jointHolders(), limits);
  }

  private void checkHolders(String field, List<String> holders) {
    if (holders.size() > config.limits().maxListSize()) {
      throw new RequestLimitExceededException(
          field + " lists more than " + config.limits().maxListSize() + " holders");
    }
  }

  private static void checkList(String field, List<String> names, MatchLimits limits) {
    if (names.size() > limits.maxListSize()) {
      throw new RequestLimitExceededException(
          field + " has more than " + limits.maxListSize() + " entries");
    }
    for (String name : names) {
      checkName(field + " entry", name, limits);
    }
  }

  private static void checkName(String field, String name, MatchLimits limits) {
    if (name.length() > limits.maxNameLength()) {
      throw new RequestLimitExceededException(
          field + " is longer than " + limits.maxNameLength() + " characters");
    }
    if (TextNormalizer.countWords(TextNormalizer.nfkc(name)) > limits.maxTokens()) {
      throw new RequestLimitExceededException(
          field + " has more than " + limits.maxTokens() + " words");
    }
  }

  /**
   * A recognised legal form (Ltd, PLC...) on either name marks the account as a business. Without
   * this, extra words in a company name would be weighed as low-value middle names on the personal
   * path and could slip through.
   */
  private static boolean carriesLegalForm(MatchRequest request, RulePack pack, Parses parses) {
    String registeredLegal = splitTrading(request.registeredName(), pack).get(0);
    return parses.get(registeredLegal, false).legalForm() != null
        || parses.get(request.submittedName(), false).legalForm() != null;
  }

  private Scored run(MatchRequest request, RulePack pack, Parses parses, boolean personal) {
    List<Candidate> candidates = candidates(request, pack, parses, personal);
    Scored best = null;
    for (String variant : submittedVariants(request.submittedName(), pack)) {
      Scored scored = scoreVariant(variant, candidates, request, pack, parses, personal);
      // A lookalike in either half of a typed "A t/a B" decides the result: otherwise the clean
      // half would match and the spoofed half would go unseen.
      if (scored.reasons().contains(ReasonCode.HOMOGLYPH_PENALTY)) {
        return scored;
      }
      if (best == null || better(scored, best)) {
        best = scored;
      }
    }
    return best;
  }

  private static boolean better(Scored a, Scored b) {
    if (a.outcome().rank() != b.outcome().rank()) {
      return a.outcome().rank() > b.outcome().rank();
    }
    return a.score() > b.score();
  }

  private Scored scoreVariant(
      String variant,
      List<Candidate> candidates,
      MatchRequest request,
      RulePack pack,
      Parses parses,
      boolean personal) {
    List<String> parts = personal ? jointParts(variant, pack) : List.of(variant);
    checkHolders("submittedName", parts);
    if (parts.size() < 2) {
      return bestAgainst(parts.get(0), candidates, pack, parses, personal);
    }
    double min = 1.0;
    MatchOutcome ceiling = MatchOutcome.MATCH;
    EnumSet<ReasonCode> reasons = EnumSet.noneOf(ReasonCode.class);
    for (String part : parts) {
      Scored s = bestAgainst(part, candidates, pack, parses, true);
      min = Math.min(min, s.score());
      ceiling = MatchOutcome.weaker(ceiling, s.ceiling());
      reasons.addAll(s.reasons());
    }
    reasons.add(ReasonCode.JOINT_HOLDER_MATCH);
    return finish(min, ceiling, reasons, request.registeredName());
  }

  private Scored bestAgainst(
      String submitted,
      List<Candidate> candidates,
      RulePack pack,
      Parses parses,
      boolean personal) {
    ParsedName s = parses.get(submitted, personal);
    Scored best = null;
    for (Candidate cand : candidates) {
      ParsedName c = cand.parsed();
      NameComparator.Result r = NameComparator.compare(s, c, personal, pack);
      MatchOutcome ceiling = r.ceiling();
      EnumSet<ReasonCode> reasons = r.reasons();
      if (reasons.contains(ReasonCode.LEGAL_FORM_MISMATCH)) {
        ceiling = MatchOutcome.weaker(ceiling, config.legalFormMismatch());
      }
      if (!personal && reasons.contains(ReasonCode.TOKENS_UNMATCHED)) {
        ceiling = MatchOutcome.weaker(ceiling, config.unmatchedBusinessWords());
      }
      if (!personal
          && config.abbreviationIsCloseMatch()
          && reasons.contains(ReasonCode.ABBREVIATION_EXPANDED)) {
        ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
      }
      if (cand.kind() == Kind.JOINT_HOLDER && !config.singleJointHolderCanMatch()) {
        ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
      }
      if (cand.kind() == Kind.TRADING && !config.tradingNameCanMatch()) {
        ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
      }
      Scored scored = finish(r.score(), ceiling, reasons, cand.display());
      if (personal
          && config.surnameAloneIsCloseMatch()
          && scored.outcome() == MatchOutcome.NO_MATCH
          && ceiling != MatchOutcome.NO_MATCH
          && NameComparator.isSurnameAlone(s, c)) {
        reasons.add(ReasonCode.SURNAME_ONLY);
        scored =
            new Scored(
                Math.max(r.score(), config.closeMatchThreshold()),
                ceiling,
                reasons,
                cand.display(),
                MatchOutcome.CLOSE_MATCH);
      }
      if (personal
          && config.secondSurnameOmittedIsCloseMatch()
          && scored.outcome() == MatchOutcome.NO_MATCH
          && ceiling != MatchOutcome.NO_MATCH
          && NameComparator.isSecondSurnameOmitted(s, c)) {
        reasons.remove(ReasonCode.TOKENS_UNMATCHED);
        reasons.add(ReasonCode.SECOND_SURNAME_OMITTED);
        scored =
            new Scored(
                Math.max(r.score(), config.closeMatchThreshold()),
                ceiling,
                reasons,
                cand.display(),
                MatchOutcome.CLOSE_MATCH);
      }
      // Also named when spelling alone already made it close (Ozols and Ozola), to say why.
      if (personal
          && scored.outcome() != MatchOutcome.MATCH
          && ceiling != MatchOutcome.NO_MATCH
          && NameComparator.isOtherSurnameForm(s, c, pack)) {
        reasons.remove(ReasonCode.TOKENS_UNMATCHED);
        reasons.add(ReasonCode.SURNAME_GENDER_FORM);
        scored =
            new Scored(
                Math.max(r.score(), config.closeMatchThreshold()),
                ceiling,
                reasons,
                cand.display(),
                MatchOutcome.CLOSE_MATCH);
      }
      if (scored.outcome() != MatchOutcome.NO_MATCH) {
        if (cand.kind() == Kind.JOINT_HOLDER) {
          scored.reasons().add(ReasonCode.JOINT_HOLDER_MATCH);
        } else if (cand.kind() == Kind.TRADING) {
          scored.reasons().add(ReasonCode.TRADING_NAME_MATCH);
        }
      }
      if (best == null || better(scored, best)) {
        best = scored;
      }
    }
    return best;
  }

  private Scored finish(
      double score, MatchOutcome ceiling, EnumSet<ReasonCode> reasons, String display) {
    MatchOutcome mapped =
        score >= config.matchThreshold()
            ? MatchOutcome.MATCH
            : score >= config.closeMatchThreshold()
                ? MatchOutcome.CLOSE_MATCH
                : MatchOutcome.NO_MATCH;
    MatchOutcome outcome = MatchOutcome.weaker(mapped, ceiling);
    return new Scored(score, ceiling, reasons, display, outcome);
  }

  private MatchResult toResult(Scored best, AccountType effectiveType, RulePack pack) {
    MatchOutcome outcome = best.outcome();
    double score = best.score();
    if (outcome == MatchOutcome.CLOSE_MATCH && score >= config.matchThreshold()) {
      score = config.matchThreshold() - CLAMP_EPSILON;
    } else if (outcome == MatchOutcome.NO_MATCH && score >= config.closeMatchThreshold()) {
      score = config.closeMatchThreshold() - CLAMP_EPSILON;
    }
    EnumSet<ReasonCode> reasons = best.reasons();
    if (outcome == MatchOutcome.NO_MATCH && !reasons.contains(ReasonCode.HOMOGLYPH_PENALTY)) {
      reasons.add(ReasonCode.BELOW_THRESHOLD);
    }
    if (reasons.isEmpty()) {
      reasons.add(ReasonCode.EXACT_NORMALIZED);
    }
    Optional<String> disclosed =
        config.disclosurePolicy().allows(outcome, effectiveType)
            ? Optional.of(best.display())
            : Optional.empty();
    double rounded = Math.round(score * 10000.0) / 10000.0;
    return new MatchResult(outcome, rounded, reasons, disclosed, pack.ruleSetVersion());
  }

  private static Candidate candidate(String display, Kind kind, Parses parses, boolean personal) {
    return new Candidate(display, kind, parses.get(display, personal));
  }

  /** Candidate registered names: legal name, embedded and separate trading names, joint holders. */
  private List<Candidate> candidates(
      MatchRequest request, RulePack pack, Parses parses, boolean personal) {
    List<Candidate> out = new ArrayList<>();
    List<String> split = splitTrading(request.registeredName(), pack);
    String legal = split.get(0);
    if (personal) {
      List<String> holders = jointParts(legal, pack);
      checkHolders("registeredName", holders);
      Kind kind = holders.size() > 1 ? Kind.JOINT_HOLDER : Kind.LEGAL;
      for (String holder : holders) {
        out.add(candidate(holder, kind, parses, personal));
      }
    } else {
      out.add(candidate(legal, Kind.LEGAL, parses, personal));
    }
    for (int i = 1; i < split.size(); i++) {
      out.add(candidate(split.get(i), Kind.TRADING, parses, personal));
    }
    for (String trading : request.tradingNames()) {
      out.add(candidate(trading, Kind.TRADING, parses, personal));
    }
    for (String holder : request.jointHolders()) {
      out.add(candidate(holder, Kind.JOINT_HOLDER, parses, personal));
    }
    return out;
  }

  /** The submitted name, or its legal and trading parts when it embeds a trading marker. */
  private static List<String> submittedVariants(String submitted, RulePack pack) {
    List<String> split = splitTrading(submitted, pack);
    return split.size() > 1 ? split : List.of(submitted);
  }

  /** Splits "A t/a B" into [A, B]; returns [name] when there is no usable marker. */
  private static List<String> splitTrading(String name, RulePack pack) {
    Pattern marker = pack.tradingMarker();
    if (marker == null) {
      return List.of(name);
    }
    Matcher m = marker.matcher(name);
    if (!m.find()) {
      return List.of(name);
    }
    String legal = name.substring(0, m.start()).strip();
    String trading = name.substring(m.end()).strip();
    if (legal.isEmpty() || trading.isEmpty()) {
      return List.of(name);
    }
    return List.of(legal, trading);
  }

  /**
   * Splits joint holders ("David and Sarah Jenkins") and shares a trailing surname with bare first
   * names. Parts that are only honorifics ("Mr", "Mrs") are dropped.
   */
  private static List<String> jointParts(String name, RulePack pack) {
    if (!pack.mayContainJoint(name)) {
      String single = name.strip();
      return List.of(single.isEmpty() ? name : single);
    }
    List<String> parts = new ArrayList<>();
    int start = 0;
    Matcher m = pack.jointPattern().matcher(name);
    while (m.find()) {
      parts.add(name.substring(start, m.start()).strip());
      start = m.end();
    }
    parts.add(name.substring(start).strip());

    List<String> kept = new ArrayList<>();
    for (String part : parts) {
      List<String> tokens = TextNormalizer.normalizedTokens(part);
      boolean onlyHonorifics = !tokens.isEmpty();
      for (String t : tokens) {
        onlyHonorifics &= pack.isHonorific(t);
      }
      if (!tokens.isEmpty() && !onlyHonorifics) {
        kept.add(part);
      }
    }
    if (kept.size() < 2) {
      return kept.isEmpty() ? List.of(name) : kept;
    }
    String last = kept.get(kept.size() - 1);
    List<String> lastTokens = TextNormalizer.tokenize(TextNormalizer.nfkc(last));
    if (lastTokens.size() < 2) {
      return kept;
    }
    String surname = lastTokens.get(lastTokens.size() - 1);
    List<String> completed = new ArrayList<>();
    for (int i = 0; i < kept.size() - 1; i++) {
      String part = kept.get(i);
      int words = TextNormalizer.tokenize(TextNormalizer.nfkc(part)).size();
      completed.add(words == 1 ? part + " " + surname : part);
    }
    completed.add(last);
    return completed;
  }

  /** Builder for {@link PayeeMatcher}. */
  public static final class Builder {
    private final Map<String, RulePack> packs = new HashMap<>();
    private MatchConfig config = MatchConfig.defaults();
    private RulePack fallback = RulePack.generic();

    private Builder() {}

    /** Sets thresholds and policies. */
    public Builder config(MatchConfig value) {
      this.config = value;
      return this;
    }

    /** Registers a rule pack for each country it declares. */
    public Builder rulePack(RulePack pack) {
      for (String country : pack.countries()) {
        packs.put(country, pack);
      }
      return this;
    }

    /** Pack used for countries without a registered pack; defaults to {@link RulePack#generic}. */
    public Builder fallbackRulePack(RulePack pack) {
      this.fallback = pack;
      return this;
    }

    /** Builds the matcher. */
    public PayeeMatcher build() {
      return new PayeeMatcher(config, Map.copyOf(packs), fallback);
    }
  }
}
