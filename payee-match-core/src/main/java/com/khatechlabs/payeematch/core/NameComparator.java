package com.khatechlabs.payeematch.core;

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
  record Result(double score, MatchOutcome ceiling, EnumSet<ReasonCode> reasons) {
  }

  private enum Kind {
    EXACT, ABBREVIATION, HOMOGLYPH, INITIAL, NICKNAME, PHONETIC, EDIT1, EDIT2, SIMILAR, NONE
  }

  private record TokenMatch(Kind kind, double value) {
  }

  // Shared instances: a word pair costs no allocation to classify.
  private static final TokenMatch NO_MATCH = new TokenMatch(Kind.NONE, 0.0);
  private static final TokenMatch EXACT = new TokenMatch(Kind.EXACT, 1.0);
  private static final TokenMatch ABBREVIATION = new TokenMatch(Kind.ABBREVIATION, 1.0);
  private static final TokenMatch HOMOGLYPH = new TokenMatch(Kind.HOMOGLYPH, 0.0);
  private static final TokenMatch INITIAL = new TokenMatch(Kind.INITIAL, 0.85);
  private static final TokenMatch NICKNAME = new TokenMatch(Kind.NICKNAME, 0.90);
  private static final TokenMatch PHONETIC = new TokenMatch(Kind.PHONETIC, 0.80);
  private static final TokenMatch EDIT1 = new TokenMatch(Kind.EDIT1, 0.85);
  private static final TokenMatch EDIT2 = new TokenMatch(Kind.EDIT2, 0.75);
  private static final TokenMatch SIMILAR = new TokenMatch(Kind.SIMILAR, 0.70);
  // Shortest longer word for which one edit, two edits or a similar spelling count as a close
  // match.
  private static final int EDIT1_MIN_LENGTH = 4;
  private static final int EDIT2_MIN_LENGTH = 8;
  private static final int SIMILAR_MIN_LENGTH = 6;
  // Shortest word, on both sides, that may match by sound.
  private static final int PHONETIC_MIN_LENGTH = 4;
  private static final double SIMILAR_MIN_JW = 0.94;
  // Jaro-Winkler >= 0.94 needs Jaro >= 0.9, which needs shorter/longer length >= 0.7.
  private static final int SIMILAR_LENGTH_RATIO_PERCENT = 70;
  private static final int EXACT_SEARCH_LIMIT = 10;
  // Most words that may be one word on the other side (Van Der Berg and Vanderberg).
  private static final int MAX_SPLIT_WORDS = 3;
  // Longest leading legal form that may just as well be part of the name (SAS Institute).
  private static final int SHORT_LEGAL_FORM_LENGTH = 3;

  private static final double SURNAME_WEIGHT = 2.0;
  private static final double FIRST_WEIGHT = 1.5;
  private static final double MIDDLE_WEIGHT = 0.5;
  private static final double COMPOUND_PART_WEIGHT = 1.5;

  private NameComparator() {}

  /**
   * Compares two names. When the comparison is not already a match, a business name is compared
   * again without a legal form written before it (SARL Boulangerie Martin), and the better score is
   * used. A lookalike is never overridden.
   */
  static Result compare(ParsedName submitted, ParsedName registered, boolean personal, RulePack p, double matchThreshold) {
    Result best = compareSpacing(submitted, registered, personal, p, matchThreshold);
    if (personal || isSettled(best, matchThreshold)) {
      return best;
    }
    ParsedName strippedSubmitted = NameParser.withoutLeadingLegalForm(submitted, p);
    ParsedName strippedRegistered = NameParser.withoutLeadingLegalForm(registered, p);
    if (strippedSubmitted == null && strippedRegistered == null) {
      return best;
    }
    ParsedName s = strippedSubmitted == null ? submitted : strippedSubmitted;
    ParsedName c = strippedRegistered == null ? registered : strippedRegistered;
    Result stripped = compareSpacing(s, c, false, p, matchThreshold);
    if (stripped.ceiling() == MatchOutcome.NO_MATCH || stripped.score() <= best.score()) {
      return best;
    }
    EnumSet<ReasonCode> reasons = stripped.reasons().clone();
    if (!reasons.contains(ReasonCode.LEGAL_FORM_MISMATCH)) {
      reasons.add(ReasonCode.SUFFIX_NORMALIZED);
    }
    boolean mayBePartOfName = (strippedSubmitted != null && isShort(s.legalFormText())) || (strippedRegistered != null && isShort(c.legalFormText()));
    boolean sameForm = s.legalFormText() != null && s.legalFormText().equals(c.legalFormText());
    MatchOutcome ceiling = mayBePartOfName && !sameForm ? MatchOutcome.weaker(stripped.ceiling(), MatchOutcome.CLOSE_MATCH) : stripped.ceiling();
    return new Result(stripped.score(), ceiling, reasons);
  }

  /** Whether no further reading of the names can improve the result: a lookalike, or a match. */
  private static boolean isSettled(Result r, double matchThreshold) {
    return r.ceiling() == MatchOutcome.NO_MATCH || (r.ceiling() == MatchOutcome.MATCH && r.score() >= matchThreshold);
  }

  private static boolean isShort(String legalFormText) {
    return legalFormText.length() <= SHORT_LEGAL_FORM_LENGTH;
  }

  /**
   * Compares two names. When the plain comparison is not already a match, words that one side wrote
   * apart and the other as one word (Abdul Rahman and Abdulrahman) are joined and the names compared
   * again; if that scores better it is used, at most as a close match. A lookalike found by the
   * plain comparison is never overridden.
   */
  private static Result compareSpacing(ParsedName submitted, ParsedName registered, boolean personal, RulePack p, double matchThreshold) {
    Result best = compareHyphenated(submitted, registered, personal, p);
    if (isSettled(best, matchThreshold)) {
      return best;
    }
    ParsedName joinedSubmitted = joinSplitWords(submitted, registered);
    ParsedName joinedRegistered = joinSplitWords(registered, submitted);
    if (joinedSubmitted == null && joinedRegistered == null) {
      return best;
    }
    Result joined = compareTokens(joinedSubmitted == null ? submitted : joinedSubmitted, joinedRegistered == null ? registered : joinedRegistered, personal, p);
    if (joined.score() <= best.score()) {
      return best;
    }
    EnumSet<ReasonCode> reasons = joined.reasons().clone();
    reasons.add(ReasonCode.WORD_SPACING_DIFFERENT);
    return new Result(joined.score(), MatchOutcome.weaker(joined.ceiling(), MatchOutcome.CLOSE_MATCH), reasons);
  }

  /**
   * Compares two names. A hyphenated word that one side wrote run together (SmithJones for
   * Smith-Jones) is retried with hyphenated words merged; if that scores better it counts as one
   * edit, so at most a close match.
   */
  private static Result compareHyphenated(ParsedName submitted, ParsedName registered, boolean personal, RulePack p) {
    Result base = compareTokens(submitted, registered, personal, p);
    ParsedName mergedSubmitted = mergeHyphenated(submitted);
    ParsedName mergedRegistered = mergeHyphenated(registered);
    if (mergedSubmitted == null && mergedRegistered == null) {
      return base;
    }
    Result merged = compareTokens(mergedSubmitted == null ? submitted : mergedSubmitted, mergedRegistered == null ? registered : mergedRegistered, personal, p);
    if (merged.score() <= base.score()) {
      return base;
    }
    EnumSet<ReasonCode> reasons = merged.reasons().clone();
    reasons.add(ReasonCode.EDIT_DIST_1);
    return new Result(merged.score(), MatchOutcome.weaker(merged.ceiling(), MatchOutcome.CLOSE_MATCH), reasons);
  }

  /**
   * Whether the submitted personal name is one word that is the registered surname, or one part of
   * a double-barrelled surname, and the registered name has a first name too ("Dupont" for Jean
   * Dupont).
   */
  static boolean isSurnameAlone(ParsedName submitted, ParsedName registered) {
    List<Token> s = submitted.tokens();
    List<Token> c = registered.tokens();
    if (s.size() != 1 || c.size() < 2) {
      return false;
    }
    int first = Math.max(1, Math.min(compoundStart(c), c.size() - 1));
    for (int j = first; j < c.size(); j++) {
      if (s.get(0).sameFolded(c.get(j))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether the submitted personal name is the registered name without its last word, every other
   * word the same and in order, with at least two words left ("José García" for José García López).
   * In Spain the last word is usually the second surname, which people often leave out.
   */
  static boolean isSecondSurnameOmitted(ParsedName submitted, ParsedName registered) {
    List<Token> s = submitted.tokens();
    List<Token> c = registered.tokens();
    if (s.size() < 2 || s.size() != c.size() - 1) {
      return false;
    }
    for (int i = 0; i < s.size(); i++) {
      if (!s.get(i).sameFolded(c.get(i))) {
        return false;
      }
    }
    return true;
  }

  /**
   * Whether the two personal names differ only in the form of their last word, which the pack knows
   * as the male and female forms of one surname (Jana Novák for Jana Nováková). Every other word is
   * the same and in the same place, and there are at least two words. Only the last word counts,
   * because some endings also tell given names apart (Andreas and Andrea, Martin and Martina).
   */
  static boolean isOtherSurnameForm(ParsedName submitted, ParsedName registered, RulePack pack) {
    List<Token> s = submitted.tokens();
    List<Token> c = registered.tokens();
    int last = s.size() - 1;
    if (last < 1 || s.size() != c.size()) {
      return false;
    }
    for (int i = 0; i < last; i++) {
      if (!s.get(i).sameFolded(c.get(i))) {
        return false;
      }
    }
    return pack.areSurnameForms(s.get(last).norm(), c.get(last).norm());
  }

  /** Joins words that a hyphen connected into single words; returns null if there are none. */
  private static ParsedName mergeHyphenated(ParsedName name) {
    boolean any = false;
    for (Token t : name.tokens()) {
      any |= t.joinedToPrevious();
    }
    if (!any) {
      return null;
    }
    List<Token> out = new ArrayList<>();
    for (Token t : name.tokens()) {
      if (t.joinedToPrevious() && !out.isEmpty()) {
        Token prev = out.remove(out.size() - 1);
        out.add(join(prev, t));
      } else {
        out.add(t);
      }
    }
    if (out.size() == name.tokens().size()) {
      return null;
    }
    return withTokens(name, out);
  }

  private static ParsedName joinSplitWords(ParsedName name, ParsedName other) {
    List<Token> joined = joinSplitWords(name.tokens(), other.tokens());
    return joined == null ? null : withTokens(name, joined);
  }

  /**
   * Joins each run of two or three neighbouring words that together spell one word of the other
   * name; returns null if there is none. Only an exact spelling counts, so joining cannot bring
   * different names closer (Abdul Rahman and Abdulrahim).
   *
   * <p>Most names have nothing to join, and a long name has many runs, so a run is first ruled out
   * by its first letter and its length, without building anything.
   */
  static List<Token> joinSplitWords(List<Token> tokens, List<Token> other) {
    long firstLetters = 0;
    int longest = 0;
    for (int j = 0; j < other.size(); j++) {
      Token word = other.get(j);
      firstLetters |= firstLetterBit(word);
      longest = Math.max(longest, longestSpelling(word));
    }
    List<Token> out = null;
    int i = 0;
    while (i < tokens.size()) {
      Token joined = null;
      int length = (firstLetters & firstLetterBit(tokens.get(i))) == 0 ? 1 : Math.min(MAX_SPLIT_WORDS, tokens.size() - i);
      while (length >= 2 && joined == null) {
        joined = joinIfOneWord(tokens, i, length, other, longest);
        if (joined == null) {
          length--;
        }
      }
      if (joined != null) {
        if (out == null) {
          out = new ArrayList<>(tokens.subList(0, i));
        }
        out.add(joined);
        i += length;
      } else {
        if (out != null) {
          out.add(tokens.get(i));
        }
        i++;
      }
    }
    return out;
  }

  /** One bit for the word's first letter; letters may share a bit, so only a missing bit tells. */
  private static long firstLetterBit(Token word) {
    return word.norm().isEmpty() ? 0 : 1L << (word.norm().charAt(0) & 63);
  }

  /** Length of the longest spelling of the word that {@link Token#sameFolded} accepts. */
  private static int longestSpelling(Token word) {
    int folded = Math.max(Math.max(word.norm().length(), word.alt().length()), word.table().length());
    return Math.max(folded, longestWrittenOut(word.lower().length(), word.twoSpellings()));
  }

  // A letter with two spellings is written out as at most two letters.
  private static int longestWrittenOut(int length, boolean twoSpellings) {
    return twoSpellings ? 2 * length : length;
  }

  private static Token joinIfOneWord(List<Token> tokens, int from, int length, List<Token> other, int longest) {
    int norm = 0;
    int alt = 0;
    int table = 0;
    int lower = 0;
    boolean twoSpellings = false;
    for (int k = from; k < from + length; k++) {
      Token t = tokens.get(k);
      norm += t.norm().length();
      alt += t.alt().length();
      table += t.table().length();
      lower += t.lower().length();
      twoSpellings |= t.twoSpellings();
    }
    if (Math.min(Math.min(norm, alt), Math.min(table, lower)) > longest) {
      return null;
    }
    Token joined = null;
    for (int j = 0; j < other.size(); j++) {
      Token word = other.get(j);
      if (!sameFirstLetter(tokens.get(from), word)) {
        continue;
      }
      // The lengths must fit one of the comparisons in Token.sameFolded.
      int wordNorm = word.norm().length();
      int wordLower = word.lower().length();
      boolean mayFit = norm == wordNorm || alt == wordNorm || norm == word.alt().length() || table == word.table().length()
          || ((twoSpellings || word.twoSpellings()) && lower <= longestWrittenOut(wordLower, word.twoSpellings()) && wordLower <= longestWrittenOut(lower, twoSpellings));
      if (!mayFit) {
        continue;
      }
      if (joined == null) {
        joined = tokens.get(from);
        for (int k = from + 1; k < from + length; k++) {
          joined = join(joined, tokens.get(k));
        }
      }
      if (joined.sameFolded(word)) {
        return joined;
      }
    }
    return null;
  }

  private static boolean sameFirstLetter(Token a, Token b) {
    return !a.norm().isEmpty() && !b.norm().isEmpty() && a.norm().charAt(0) == b.norm().charAt(0);
  }

  static Token join(Token a, Token b) {
    return new Token(a.lower() + b.lower(), a.norm() + b.norm(), a.canon() + b.canon(), a.alt() + b.alt(), a.transliterated() || b.transliterated(), a.skel() + b.skel(), a.pattern() + b.pattern(),
        a.joinedToPrevious(), a.table() + b.table(), a.phonetic().isEmpty() || b.phonetic().isEmpty() ? "" : a.phonetic() + b.phonetic(), a.twoSpellings() || b.twoSpellings());
  }

  private static ParsedName withTokens(ParsedName name, List<Token> tokens) {
    return new ParsedName(List.copyOf(tokens), name.honorificStripped(), name.legalForm(), name.legalFormText(), name.lookalikeWords());
  }

  private static Result compareTokens(ParsedName submitted, ParsedName registered, boolean personal, RulePack p) {
    // Matching by sound is for personal names, and for a business name only when both carry the
    // same legal form, because sound-alike company names are a way to impersonate one.
    boolean phonetic = personal || (submitted.legalForm() != null && submitted.legalForm().equals(registered.legalForm()));
    List<Token> s = submitted.tokens();
    List<Token> c = registered.tokens();
    double[] ws = weights(s, personal);
    double[] wc = weights(c, personal);

    int cols = c.size();
    TokenMatch[] matches = new TokenMatch[s.size() * cols];
    double[] gain = new double[s.size() * cols];
    for (int i = 0; i < s.size(); i++) {
      for (int j = 0; j < cols; j++) {
        TokenMatch m = tokenMatch(s.get(i), c.get(j), personal, p, phonetic);
        matches[i * cols + j] = m;
        gain[i * cols + j] = (ws[i] + wc[j]) / 2.0 * m.value();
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
      matched += gain[i * cols + j];
      if (j < lastJ) {
        inOrder = false;
      }
      lastJ = Math.max(lastJ, j);
      TokenMatch m = matches[i * cols + j];
      switch (m.kind()) {
        case EXACT -> {
          Token a = s.get(i);
          Token b = c.get(j);
          if (a.transliterated() != b.transliterated()) {
            reasons.add(ReasonCode.TRANSLITERATED);
          } else if (!a.lower().equals(b.lower())) {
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
        case PHONETIC -> {
          reasons.add(ReasonCode.PHONETIC_MATCH);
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
    boolean allSubmittedUsed = true;
    for (int i = 0; i < s.size(); i++) {
      usedS[i] = assignment[i] >= 0;
      allSubmittedUsed &= usedS[i];
    }
    int compoundS = personal ? compoundStart(s) : s.size();
    int compoundC = personal ? compoundStart(c) : c.size();
    // A middle name counts as omitted only when the rest lines up: every submitted word was
    // matched, and so were the registered first name and surname (any part of a double-barrelled
    // one). Otherwise the word is simply unmatched ("John Peter Smith" against "John Paul Smith",
    // or two unrelated names).
    boolean middleCanBeOmitted = personal && c.size() > 2 && allSubmittedUsed && usedC[0];
    if (middleCanBeOmitted) {
      boolean surnameUsed = false;
      for (int j = Math.min(compoundC, c.size() - 1); j < c.size(); j++) {
        surnameUsed |= usedC[j];
      }
      middleCanBeOmitted = surnameUsed;
    }
    for (int j = 0; j < c.size(); j++) {
      if (usedC[j]) {
        continue;
      }
      if (j >= compoundC) {
        reasons.add(ReasonCode.COMPOUND_SURNAME_PARTIAL);
        ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
      } else {
        boolean middle = middleCanBeOmitted && j > 0 && j < c.size() - 1;
        reasons.add(middle ? ReasonCode.MIDDLE_NAME_OMITTED : ReasonCode.TOKENS_UNMATCHED);
      }
    }
    for (int i = 0; i < s.size(); i++) {
      if (usedS[i]) {
        continue;
      }
      if (i >= compoundS) {
        reasons.add(ReasonCode.COMPOUND_SURNAME_PARTIAL);
        ceiling = MatchOutcome.weaker(ceiling, MatchOutcome.CLOSE_MATCH);
      } else {
        reasons.add(ReasonCode.TOKENS_UNMATCHED);
      }
    }

    if (disguised(submitted, registered) || disguised(registered, submitted) || homoglyphPresent(s, c) || hasMixedScriptWord(submitted)) {
      reasons.add(ReasonCode.HOMOGLYPH_PENALTY);
      ceiling = MatchOutcome.NO_MATCH;
    }

    if (submitted.honorificStripped() || registered.honorificStripped()) {
      reasons.add(ReasonCode.TITLE_STRIPPED);
    }
    legalFormEffect(submitted, registered, reasons);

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

  /**
   * Records how the legal forms relate. Any cap for a mismatch is applied by the matcher, because
   * it is configurable.
   */
  private static void legalFormEffect(ParsedName submitted, ParsedName registered, EnumSet<ReasonCode> reasons) {
    String a = submitted.legalForm();
    String b = registered.legalForm();
    if (a == null && b == null) {
      return;
    }
    if (a == null || b == null) {
      reasons.add(ReasonCode.SUFFIX_NORMALIZED);
    } else if (!a.equals(b)) {
      reasons.add(ReasonCode.LEGAL_FORM_MISMATCH);
    } else if (!submitted.legalFormText().equals(registered.legalFormText())) {
      reasons.add(ReasonCode.SUFFIX_NORMALIZED);
    }
  }

  /**
   * Whether the typed name mixes scripts in a way no real name does: a word that mixes Latin with
   * Greek or Cyrillic letters, which is a spoof even when the other name has nothing to compare it
   * with (for example in an unrecognised legal form); or, in a name that also has Latin words, a
   * Greek or Cyrillic word made only of letters that look like Latin ones, such as a Cyrillic а
   * standing for the word "a" in "Rent а Pin".
   */
  private static boolean hasMixedScriptWord(ParsedName submitted) {
    boolean latinWord = false;
    boolean lookalikeWord = false;
    for (Token t : submitted.tokens()) {
      if (TextNormalizer.isMixedScript(t.lower())) {
        return true;
      }
      if (t.transliterated()) {
        lookalikeWord |= isAsciiLetters(t.skel());
      } else if (hasLetter(t.lower())) {
        latinWord = true;
      }
    }
    return latinWord && lookalikeWord;
  }

  private static boolean isAsciiLetters(String s) {
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch < 'a' || ch > 'z') {
        return false;
      }
    }
    return !s.isEmpty();
  }

  private static boolean hasLetter(String s) {
    for (int i = 0; i < s.length(); i++) {
      if (Character.isLetter(s.charAt(i))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a word of {@code name} was only recognised as a legal form, honorific or noise word
   * through lookalike characters, and the other name does not contain that same word. "Kelvin Ip"
   * against itself is genuine although "Ip" looks like the legal form "LP"; "Acme Ip" against "Acme
   * LP" is a disguise.
   */
  private static boolean disguised(ParsedName name, ParsedName other) {
    for (String word : name.lookalikeWords()) {
      boolean shared = other.lookalikeWords().contains(word);
      for (Token t : other.tokens()) {
        shared |= t.lower().equals(word);
      }
      if (!shared) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether any submitted word looks identical to a registered word without being equal. Checked
   * over all word pairs, not only unmatched ones: a spoofed word can otherwise be paired with a
   * different but similar word (Karim, Karam) and escape notice. Words with an exact twin on the
   * other side are genuine and are paired off first, one to one, so they are not compared for
   * lookalikes: otherwise "Iv Lv" against itself would be flagged, because a capital I can stand
   * for l. Pairing one to one matters when a word repeats: in "Davies &amp; Davies" with the first
   * Davies spelt with a Cyrillic a, the genuine second Davies must not hide the spoofed one.
   */
  private static boolean homoglyphPresent(List<Token> s, List<Token> c) {
    boolean[] sTwin = new boolean[s.size()];
    boolean[] cTwin = new boolean[c.size()];
    for (int i = 0; i < s.size(); i++) {
      for (int j = 0; j < c.size(); j++) {
        if (!cTwin[j] && s.get(i).sameFolded(c.get(j))) {
          sTwin[i] = true;
          cTwin[j] = true;
          break;
        }
      }
    }
    for (int i = 0; i < s.size(); i++) {
      if (sTwin[i]) {
        continue;
      }
      Token a = s.get(i);
      for (int j = 0; j < c.size(); j++) {
        Token b = c.get(j);
        if (!cTwin[j] && !a.sameFolded(b) && a.looksLike(b)) {
          return true;
        }
      }
    }
    return false;
  }

  /** Surname-like last word weighs most, first name next, middle names least. */
  private static double[] weights(List<Token> tokens, boolean personal) {
    int n = tokens.size();
    double[] w = new double[n];
    if (n == 0) {
      return w;
    }
    if (!personal) {
      Arrays.fill(w, 1.0);
    } else if (n == 1) {
      w[0] = SURNAME_WEIGHT;
    } else {
      Arrays.fill(w, MIDDLE_WEIGHT);
      w[0] = FIRST_WEIGHT;
      w[n - 1] = SURNAME_WEIGHT;
      // Every part of a double-barrelled surname weighs the same, so dropping either half is
      // penalised alike.
      for (int k = compoundStart(tokens); k < n; k++) {
        w[k] = COMPOUND_PART_WEIGHT;
      }
    }
    return w;
  }

  /**
   * Index where the trailing hyphenated group of a personal name starts (Smith-Jones), or the token
   * count when the last word is not hyphenated. Such a group is a double-barrelled surname.
   */
  private static int compoundStart(List<Token> tokens) {
    int n = tokens.size();
    int g = n - 1;
    while (g > 0 && tokens.get(g).joinedToPrevious()) {
      g--;
    }
    return n - g > 1 ? g : n;
  }

  private static int shortestOf(String x, String y) {
    return Math.min(x.length(), y.length());
  }

  private static TokenMatch tokenMatch(Token a, Token b, boolean personal, RulePack p, boolean phonetic) {
    if (a.sameFolded(b)) {
      return EXACT;
    }
    if (a.canon().equals(b.canon())) {
      return ABBREVIATION;
    }
    if (a.looksLike(b)) {
      return HOMOGLYPH;
    }
    String x = a.norm();
    String y = b.norm();
    if (personal) {
      if ((x.length() == 1 && y.length() > 1 && y.startsWith(x)) || (y.length() == 1 && x.length() > 1 && x.startsWith(y))) {
        return INITIAL;
      }
      if (p.sharesNicknameGroup(x, y)) {
        return NICKNAME;
      }
    }
    int longest = Math.max(x.length(), y.length());
    if (longest < EDIT1_MIN_LENGTH) {
      return NO_MATCH;
    }
    // A distance of 2 counts only for long words, so shorter ones need only know whether it is 1.
    int limit = longest >= EDIT2_MIN_LENGTH ? 2 : 1;
    int distance = EditDistance.distance(x, y, limit);
    if (distance == 1) {
      return EDIT1;
    }
    if (distance == 2 && limit == 2) {
      return EDIT2;
    }
    if (phonetic && shortestOf(x, y) >= PHONETIC_MIN_LENGTH && !a.phonetic().isEmpty() && a.phonetic().equals(b.phonetic())) {
      return PHONETIC;
    }
    int shortest = Math.min(x.length(), y.length());
    if (longest >= SIMILAR_MIN_LENGTH && shortest * 100 >= longest * SIMILAR_LENGTH_RATIO_PERCENT && JaroWinkler.similarity(x, y) >= SIMILAR_MIN_JW) {
      return SIMILAR;
    }
    return NO_MATCH;
  }

  /**
   * Best one-to-one assignment of submitted words to registered words maximising total gain. Exact
   * search for typical names, greedy fallback for unusually long ones. Returns, per submitted word,
   * the registered index or -1.
   */
  private static int[] assign(double[] gain, int n, int m) {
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

  private static void greedy(double[] gain, int n, int m, int[] result) {
    List<int[]> pairs = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < m; j++) {
        if (gain[i * m + j] > 0) {
          pairs.add(new int[]{i, j});
        }
      }
    }
    pairs.sort(Comparator.<int[]>comparingDouble(pair -> -gain[pair[0] * m + pair[1]]).thenComparingInt(pair -> pair[0]).thenComparingInt(pair -> pair[1]));
    boolean[] usedC = new boolean[m];
    for (int[] pair : pairs) {
      if (result[pair[0]] < 0 && !usedC[pair[1]]) {
        result[pair[0]] = pair[1];
        usedC[pair[1]] = true;
      }
    }
  }

  /**
   * Dynamic programme over submitted index and a bitmask of used registered words, filled from the
   * last submitted word back. Row i only ever sees masks with at most i words used, so the others
   * are skipped.
   */
  private static final class ExactSolver {
    private final double[] gain;
    private final int n;
    private final int m;
    private final double[] table;

    ExactSolver(double[] gain, int n, int m) {
      this.gain = gain;
      this.n = n;
      this.m = m;
      int size = 1 << m;
      this.table = new double[(n + 1) * size];
      for (int i = n - 1; i >= 0; i--) {
        int row = i * size;
        int next = row + size;
        for (int mask = 0; mask < size; mask++) {
          if (Integer.bitCount(mask) > i) {
            continue;
          }
          double best = table[next + mask];
          for (int j = 0; j < m; j++) {
            double g = gain[i * m + j];
            if (g > 0 && (mask & (1 << j)) == 0) {
              best = Math.max(best, g + table[next + (mask | (1 << j))]);
            }
          }
          table[row + mask] = best;
        }
      }
    }

    double best(int i, int mask) {
      return table[(i << m) + mask];
    }

    void solve(int[] result) {
      int mask = 0;
      for (int i = 0; i < n; i++) {
        double target = best(i, mask);
        int chosen = -1;
        if (best(i + 1, mask) < target) {
          for (int j = 0; j < m && chosen < 0; j++) {
            if ((mask & (1 << j)) == 0 && gain[i * m + j] > 0 && Math.abs(gain[i * m + j] + best(i + 1, mask | (1 << j)) - target) < 1e-12) {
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
