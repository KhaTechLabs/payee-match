package com.khalabs.payeematch.core;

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

  private static final Pattern JOINT =
      Pattern.compile("\\s+(?:and|&)\\s+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final double CLAMP_EPSILON = 0.0001;

  private enum Kind {
    LEGAL,
    TRADING,
    JOINT_HOLDER
  }

  private record Candidate(String display, Kind kind) {}

  private record Scored(
      double score,
      MatchOutcome ceiling,
      EnumSet<ReasonCode> reasons,
      Candidate candidate,
      MatchOutcome outcome) {}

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

  /** Compares the submitted name with the registered name(s) of the request. */
  public MatchResult evaluate(MatchRequest request) {
    RulePack pack =
        packsByCountry.getOrDefault(request.country().toUpperCase(Locale.ROOT), fallback);
    return switch (request.accountType()) {
      case PERSONAL -> toResult(run(request, pack, true), AccountType.PERSONAL, pack);
      case BUSINESS -> toResult(run(request, pack, false), AccountType.BUSINESS, pack);
      case UNKNOWN -> {
        if (carriesLegalForm(request, pack)) {
          yield toResult(run(request, pack, false), AccountType.BUSINESS, pack);
        }
        Scored personal = run(request, pack, true);
        Scored business = run(request, pack, false);
        boolean businessWins = better(business, personal);
        yield businessWins
            ? toResult(business, AccountType.BUSINESS, pack)
            : toResult(personal, AccountType.PERSONAL, pack);
      }
    };
  }

  /**
   * A recognised legal form (Ltd, PLC...) on either name marks the account as a business. Without
   * this, extra words in a company name would be weighed as low-value middle names on the personal
   * path and could slip through.
   */
  private static boolean carriesLegalForm(MatchRequest request, RulePack pack) {
    String registeredLegal = splitTrading(request.registeredName(), pack).get(0);
    return NameParser.parse(registeredLegal, false, pack).legalForm() != null
        || NameParser.parse(request.submittedName(), false, pack).legalForm() != null;
  }

  private Scored run(MatchRequest request, RulePack pack, boolean personal) {
    List<Candidate> candidates = candidates(request, pack, personal);
    Scored best = null;
    for (String variant : submittedVariants(request.submittedName(), pack)) {
      Scored scored = scoreVariant(variant, candidates, request, pack, personal);
      if (best == null || better(scored, best)) {
        best = scored;
      }
    }
    return best;
  }

  /** Evaluates many requests in order. */
  public List<MatchResult> evaluateAll(List<MatchRequest> requests) {
    List<MatchResult> out = new ArrayList<>(requests.size());
    for (MatchRequest r : requests) {
      out.add(evaluate(r));
    }
    return out;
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
      boolean personal) {
    List<String> parts = personal ? jointParts(variant, pack) : List.of(variant);
    if (parts.size() < 2) {
      return bestAgainst(parts.get(0), candidates, pack, personal);
    }
    double min = 1.0;
    MatchOutcome ceiling = MatchOutcome.MATCH;
    EnumSet<ReasonCode> reasons = EnumSet.noneOf(ReasonCode.class);
    for (String part : parts) {
      Scored s = bestAgainst(part, candidates, pack, true);
      min = Math.min(min, s.score());
      ceiling = MatchOutcome.weaker(ceiling, s.ceiling());
      reasons.addAll(s.reasons());
    }
    reasons.add(ReasonCode.JOINT_HOLDER_MATCH);
    Candidate whole = new Candidate(request.registeredName(), Kind.LEGAL);
    return finish(min, ceiling, reasons, whole);
  }

  private Scored bestAgainst(
      String submitted, List<Candidate> candidates, RulePack pack, boolean personal) {
    ParsedName s = NameParser.parse(submitted, personal, pack);
    Scored best = null;
    for (Candidate cand : candidates) {
      ParsedName c = NameParser.parse(cand.display(), personal, pack);
      NameComparator.Result r = NameComparator.compare(s, c, personal, pack);
      MatchOutcome ceiling = r.ceiling();
      EnumSet<ReasonCode> reasons = r.reasons().clone();
      if (cand.kind() == Kind.JOINT_HOLDER && !config.singleJointHolderCanMatch()) {
        ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
      }
      if (cand.kind() == Kind.TRADING && !config.tradingNameCanMatch()) {
        ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
      }
      Scored scored = finish(r.score(), ceiling, reasons, cand);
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
      double score, MatchOutcome ceiling, EnumSet<ReasonCode> reasons, Candidate cand) {
    MatchOutcome mapped =
        score >= config.matchThreshold()
            ? MatchOutcome.MATCH
            : score >= config.closeMatchThreshold()
                ? MatchOutcome.CLOSE_MATCH
                : MatchOutcome.NO_MATCH;
    MatchOutcome outcome = MatchOutcome.weaker(mapped, ceiling);
    return new Scored(score, ceiling, reasons, cand, outcome);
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
            ? Optional.of(best.candidate().display())
            : Optional.empty();
    double rounded = Math.round(score * 10000.0) / 10000.0;
    return new MatchResult(outcome, rounded, reasons, disclosed, pack.ruleSetVersion());
  }

  /** Candidate registered names: legal name, embedded and separate trading names, joint holders. */
  private List<Candidate> candidates(MatchRequest request, RulePack pack, boolean personal) {
    List<Candidate> out = new ArrayList<>();
    List<String> split = splitTrading(request.registeredName(), pack);
    String legal = split.get(0);
    if (personal) {
      List<String> holders = jointParts(legal, pack);
      Kind kind = holders.size() > 1 ? Kind.JOINT_HOLDER : Kind.LEGAL;
      for (String holder : holders) {
        out.add(new Candidate(holder, kind));
      }
    } else {
      out.add(new Candidate(legal, Kind.LEGAL));
    }
    for (int i = 1; i < split.size(); i++) {
      out.add(new Candidate(split.get(i), Kind.TRADING));
    }
    for (String trading : request.tradingNames()) {
      out.add(new Candidate(trading, Kind.TRADING));
    }
    for (String holder : request.jointHolders()) {
      out.add(new Candidate(holder, Kind.JOINT_HOLDER));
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
    List<String> parts = new ArrayList<>();
    int start = 0;
    Matcher m = JOINT.matcher(name);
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
    private MatchConfig config = MatchConfig.defaults();
    private final Map<String, RulePack> packs = new HashMap<>();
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
