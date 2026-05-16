package com.khalabs.payeematch.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

/**
 * Compares two parsed names: scores each word pair, finds the best one-to-one word alignment,
 * combines it into a weighted Dice score and derives reason codes and an outcome ceiling.
 *
 * @author Navjyot Joshi
 */
final class NameComparator {

  /** Result of one comparison. {@code ceiling} caps the outcome whatever the score says. */
  record Result(double score, MatchOutcome ceiling, EnumSet<ReasonCode> reasons) {}

  private enum Kind {
    EXACT,
    ABBREVIATION,
    HOMOGLYPH,
    INITIAL,
    NICKNAME,
    EDIT1,
    EDIT2,
    SIMILAR,
    NONE
  }

  private record TokenMatch(Kind kind, double value) {}

  private static final TokenMatch NO_MATCH = new TokenMatch(Kind.NONE, 0.0);
  private static final double INITIAL_VALUE = 0.85;
  private static final double NICKNAME_VALUE = 0.90;
  private static final double EDIT1_VALUE = 0.85;
  private static final double EDIT2_VALUE = 0.75;
  private static final double SIMILAR_VALUE = 0.70;
  private static final double SIMILAR_MIN_JW = 0.94;
  private static final int EXACT_SEARCH_LIMIT = 12;

  private static final double SURNAME_WEIGHT = 2.0;
  private static final double FIRST_WEIGHT = 1.5;
  private static final double MIDDLE_WEIGHT = 0.5;

  private NameComparator() {}

  static Result compare(ParsedName submitted, ParsedName registered, boolean personal, RulePack p) {
    List<Token> s = submitted.tokens();
    List<Token> c = registered.tokens();
    double[] ws = weights(s.size(), personal);
    double[] wc = weights(c.size(), personal);

    TokenMatch[][] matches = new TokenMatch[s.size()][c.size()];
    double[][] gain = new double[s.size()][c.size()];
    for (int i = 0; i < s.size(); i++) {
      for (int j = 0; j < c.size(); j++) {
        matches[i][j] = tokenMatch(s.get(i), c.get(j), personal, p);
        gain[i][j] = (ws[i] + wc[j]) / 2.0 * matches[i][j].value();
      }
    }

    int[] assignment = assign(gain, s.size(), c.size());
    EnumSet<ReasonCode> reasons = EnumSet.noneOf(ReasonCode.class);
    MatchOutcome ceiling = MatchOutcome.MATCH;

    double matched = 0.0;
    boolean[] usedC = new boolean[c.size()];
    int lastJ = -1;
    boolean inOrder = true;
    for (int i = 0; i < s.size(); i++) {
      int j = assignment[i];
      if (j < 0) {
        continue;
      }
      usedC[j] = true;
      matched += gain[i][j];
      if (j < lastJ) {
        inOrder = false;
      }
      lastJ = Math.max(lastJ, j);
      TokenMatch m = matches[i][j];
      switch (m.kind()) {
        case EXACT -> {
          if (!s.get(i).lower().equals(c.get(j).lower())) {
            reasons.add(ReasonCode.DIACRITIC_FOLDED);
          }
        }
        case ABBREVIATION -> reasons.add(ReasonCode.ABBREVIATION_EXPANDED);
        case INITIAL -> {
          reasons.add(ReasonCode.INITIAL_EXPANSION);
          ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
        }
        case NICKNAME -> {
          reasons.add(ReasonCode.NICKNAME_MATCH);
          ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
        }
        case EDIT1 -> {
          reasons.add(ReasonCode.EDIT_DIST_1);
          ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
        }
        case EDIT2 -> {
          reasons.add(ReasonCode.EDIT_DIST_2);
          ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
        }
        case SIMILAR -> {
          reasons.add(ReasonCode.SIMILAR_SPELLING);
          ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
        }
        default -> {
          // HOMOGLYPH and NONE never produce an assignment (value 0).
        }
      }
    }
    if (!inOrder) {
      reasons.add(ReasonCode.WORD_ORDER_DIFFERENT);
      ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
    }

    boolean[] usedS = new boolean[s.size()];
    for (int i = 0; i < s.size(); i++) {
      usedS[i] = assignment[i] >= 0;
    }
    for (int j = 0; j < c.size(); j++) {
      if (!usedC[j]) {
        boolean middle = personal && c.size() > 2 && j > 0 && j < c.size() - 1;
        reasons.add(middle ? ReasonCode.MIDDLE_NAME_OMITTED : ReasonCode.TOKENS_UNMATCHED);
      }
    }
    for (int i = 0; i < s.size(); i++) {
      if (!usedS[i]) {
        reasons.add(ReasonCode.TOKENS_UNMATCHED);
      }
    }

    if (submitted.homoglyphSuspect() || registered.homoglyphSuspect() || homoglyphPresent(s, c)) {
      reasons.add(ReasonCode.HOMOGLYPH_PENALTY);
      ceiling = MatchOutcome.NO_MATCH;
    }

    if (submitted.honorificStripped() || registered.honorificStripped()) {
      reasons.add(ReasonCode.TITLE_STRIPPED);
    }
    ceiling = MatchOutcome.weaker(ceiling, legalFormEffect(submitted, registered, reasons));

    double total = 0.0;
    for (double w : ws) {
      total += w;
    }
    for (double w : wc) {
      total += w;
    }
    double score = total == 0.0 ? 0.0 : Math.min(1.0, 2.0 * matched / total);
    return new Result(score, ceiling, reasons);
  }

  private static MatchOutcome legalFormEffect(
      ParsedName submitted, ParsedName registered, EnumSet<ReasonCode> reasons) {
    String a = submitted.legalForm();
    String b = registered.legalForm();
    if (a == null && b == null) {
      return MatchOutcome.MATCH;
    }
    if (a == null || b == null) {
      reasons.add(ReasonCode.SUFFIX_NORMALIZED);
      return MatchOutcome.MATCH;
    }
    if (!a.equals(b)) {
      reasons.add(ReasonCode.LEGAL_FORM_MISMATCH);
      return MatchOutcome.CLOSE_MATCH;
    }
    if (!submitted.legalFormText().equals(registered.legalFormText())) {
      reasons.add(ReasonCode.SUFFIX_NORMALIZED);
    }
    return MatchOutcome.MATCH;
  }

  /**
   * Whether any submitted word looks identical to a registered word without being equal. Checked
   * over all word pairs, not only unmatched ones: a spoofed word can otherwise be paired with a
   * different but similar word (Karim, Karam) and escape notice.
   */
  private static boolean homoglyphPresent(List<Token> s, List<Token> c) {
    for (Token a : s) {
      for (Token b : c) {
        if (!a.norm().equals(b.norm()) && a.skel().equals(b.skel())) {
          return true;
        }
      }
    }
    return false;
  }

  /** Surname-like last word weighs most, first name next, middle names least. */
  private static double[] weights(int n, boolean personal) {
    double[] w = new double[n];
    if (!personal) {
      Arrays.fill(w, 1.0);
    } else if (n == 1) {
      w[0] = SURNAME_WEIGHT;
    } else {
      Arrays.fill(w, MIDDLE_WEIGHT);
      w[0] = FIRST_WEIGHT;
      w[n - 1] = SURNAME_WEIGHT;
    }
    return w;
  }

  private static TokenMatch tokenMatch(Token a, Token b, boolean personal, RulePack p) {
    if (a.norm().equals(b.norm())) {
      return new TokenMatch(Kind.EXACT, 1.0);
    }
    if (a.canon().equals(b.canon())) {
      return new TokenMatch(Kind.ABBREVIATION, 1.0);
    }
    if (a.skel().equals(b.skel())) {
      return new TokenMatch(Kind.HOMOGLYPH, 0.0);
    }
    String x = a.norm();
    String y = b.norm();
    if (personal) {
      if ((x.length() == 1 && y.length() > 1 && y.startsWith(x))
          || (y.length() == 1 && x.length() > 1 && x.startsWith(y))) {
        return new TokenMatch(Kind.INITIAL, INITIAL_VALUE);
      }
      if (p.sharesNicknameGroup(x, y)) {
        return new TokenMatch(Kind.NICKNAME, NICKNAME_VALUE);
      }
    }
    int longest = Math.max(x.length(), y.length());
    int distance = EditDistance.distance(x, y);
    if (distance == 1 && longest >= 4) {
      return new TokenMatch(Kind.EDIT1, EDIT1_VALUE);
    }
    if (distance == 2 && longest >= 8) {
      return new TokenMatch(Kind.EDIT2, EDIT2_VALUE);
    }
    if (longest >= 6 && JaroWinkler.similarity(x, y) >= SIMILAR_MIN_JW) {
      return new TokenMatch(Kind.SIMILAR, SIMILAR_VALUE);
    }
    return NO_MATCH;
  }

  /**
   * Best one-to-one assignment of submitted words to registered words maximising total gain. Exact
   * search for typical names, greedy fallback for unusually long ones. Returns, per submitted word,
   * the registered index or -1.
   */
  private static int[] assign(double[][] gain, int n, int m) {
    int[] result = new int[n];
    Arrays.fill(result, -1);
    if (n == 0 || m == 0) {
      return result;
    }
    if (m <= EXACT_SEARCH_LIMIT) {
      new ExactSolver(gain, n, m).solve(result);
    } else {
      greedy(gain, n, m, result);
    }
    return result;
  }

  private static void greedy(double[][] gain, int n, int m, int[] result) {
    List<int[]> pairs = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < m; j++) {
        if (gain[i][j] > 0) {
          pairs.add(new int[] {i, j});
        }
      }
    }
    pairs.sort(
        Comparator.<int[]>comparingDouble(pair -> -gain[pair[0]][pair[1]])
            .thenComparingInt(pair -> pair[0])
            .thenComparingInt(pair -> pair[1]));
    boolean[] usedC = new boolean[m];
    for (int[] pair : pairs) {
      if (result[pair[0]] < 0 && !usedC[pair[1]]) {
        result[pair[0]] = pair[1];
        usedC[pair[1]] = true;
      }
    }
  }

  /** Dynamic programme over submitted index and a bitmask of used registered words. */
  private static final class ExactSolver {
    private final double[][] gain;
    private final int n;
    private final int m;
    private final double[] memo;

    ExactSolver(double[][] gain, int n, int m) {
      this.gain = gain;
      this.n = n;
      this.m = m;
      this.memo = new double[(n + 1) << m];
      Arrays.fill(memo, Double.NaN);
    }

    double best(int i, int mask) {
      if (i == n) {
        return 0.0;
      }
      int key = (i << m) | mask;
      if (!Double.isNaN(memo[key])) {
        return memo[key];
      }
      double best = best(i + 1, mask);
      for (int j = 0; j < m; j++) {
        if ((mask & (1 << j)) == 0 && gain[i][j] > 0) {
          best = Math.max(best, gain[i][j] + best(i + 1, mask | (1 << j)));
        }
      }
      memo[key] = best;
      return best;
    }

    void solve(int[] result) {
      int mask = 0;
      for (int i = 0; i < n; i++) {
        double target = best(i, mask);
        int chosen = -1;
        if (best(i + 1, mask) < target) {
          for (int j = 0; j < m && chosen < 0; j++) {
            if ((mask & (1 << j)) == 0
                && gain[i][j] > 0
                && Math.abs(gain[i][j] + best(i + 1, mask | (1 << j)) - target) < 1e-12) {
              chosen = j;
            }
          }
        }
        result[i] = chosen;
        if (chosen >= 0) {
          mask |= 1 << chosen;
        }
      }
    }
  }
}
