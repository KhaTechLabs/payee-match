package com.khatechlabs.payeematch.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a raw name into a {@link ParsedName} according to a rule pack.
 *
 * @author Navjyot Joshi
 */
final class NameParser {

  /** Shortest legal-form word in which a one-letter typo is still recognised. */
  static final int TYPO_MIN_LENGTH = 5;

  private NameParser() {}

  static ParsedName parse(String text, boolean personal, RulePack pack) {
    return parse(text, personal, pack, false, false);
  }

  /**
   * Parses a name. With {@code sepa} each word also gets its form under the EPC217-08 SEPA
   * conversion table; without it the table form is the lower-case word, which adds nothing to the
   * comparison, so matching is as if the table did not exist.
   */
  static ParsedName parse(String text, boolean personal, RulePack pack, boolean sepa, boolean phonetic) {
    if (sepa) {
      // Compatibility normalisation turns L-with-middle-dot into two words, but the table reads
      // it as the letter L, so Coŀlegi is the same name as Collegi.
      text = text.replace('Ŀ', 'L').replace('ŀ', 'l');
    }
    ParsedName parsed = parseWords(text, personal, pack, sepa, phonetic);
    if (!sepa || !hasLigature(text)) {
      return parsed;
    }
    // Compatibility normalisation turns the ligature ĳ into two letters before the table
    // can be read for them, so read the table form from the text with the ligatures written as the
    // table writes them. Used only when both parses give the same words.
    ParsedName table = parseWords(tableLigatures(text), personal, pack, true, phonetic);
    if (table.tokens().size() != parsed.tokens().size()) {
      return parsed;
    }
    List<Token> tokens = new ArrayList<>(parsed.tokens().size());
    for (int i = 0; i < parsed.tokens().size(); i++) {
      tokens.add(parsed.tokens().get(i).withTable(table.tokens().get(i).table()));
    }
    return new ParsedName(List.copyOf(tokens), parsed.honorificStripped(), parsed.legalForm(), parsed.legalFormText(), parsed.lookalikeWords());
  }

  /**
   * Joins each run of two or more one-character words of a business name into one word, so that
   * initials written with dots or spaces ("A.B.C.", "A B C") read the same as written together
   * ("ABC"). Personal names keep their initials apart: "J R Smith" has two initials.
   *
   * <p>A run that ends the name with a legal form written as single letters ("s.r.o.", "a.s.") is
   * split before the legal form, so that a one-character word in front of it ("Hall 3 s.r.o.", "C
   * &amp; K, a.s.") does not hide the legal form.
   */
  static List<TextNormalizer.Piece> joinSingleCharacters(List<TextNormalizer.Piece> pieces, RulePack pack) {
    List<TextNormalizer.Piece> out = new ArrayList<>(pieces.size());
    int i = 0;
    while (i < pieces.size()) {
      int end = i;
      while (end < pieces.size() && isSingleCharacter(pieces.get(end).text())) {
        end++;
      }
      if (end - i >= 2) {
        int split = end == pieces.size() ? legalFormStart(pieces, i, end, pack) : i;
        if (split > i) {
          out.add(join(pieces, i, split));
        }
        out.add(join(pieces, split, end));
        i = end;
      } else {
        out.add(pieces.get(i));
        i++;
      }
    }
    return out;
  }

  /**
   * The name without a legal form written before it (SARL Boulangerie Martin), or null if there is
   * none. Only forms the pack lists as leading ones count, spelt in plain letters, and a name that
   * already ends in a legal form keeps all its words.
   */
  static ParsedName withoutLeadingLegalForm(ParsedName name, RulePack pack) {
    List<Token> tokens = name.tokens();
    if (name.legalForm() != null) {
      return null;
    }
    for (RulePack.LegalForm form : pack.leadingLegalForms()) {
      int len = form.tokens().size();
      if (tokens.size() > len && startsWith(tokens, form.tokens())) {
        return new ParsedName(List.copyOf(tokens.subList(len, tokens.size())), name.honorificStripped(), form.canonical(), String.join(" ", form.tokens()), name.lookalikeWords());
      }
    }
    return null;
  }

  private static boolean startsWith(List<Token> tokens, List<String> head) {
    for (int i = 0; i < head.size(); i++) {
      if (tokens.get(i).transliterated() || !tokens.get(i).norm().equals(head.get(i))) {
        return false;
      }
    }
    return true;
  }

  private static boolean hasLigature(String text) {
    return text.indexOf(0x0132) >= 0 || text.indexOf(0x0133) >= 0;
  }

  private static String tableLigatures(String text) {
    return text.replace('Ĳ', 'I').replace('ĳ', 'i');
  }

  private static ParsedName parseWords(String text, boolean personal, RulePack pack, boolean sepa, boolean phonetic) {
    List<TextNormalizer.Piece> pieces = TextNormalizer.pieces(TextNormalizer.nfkc(text));
    if (!personal) {
      pieces = joinSingleCharacters(pieces, pack);
    }
    List<Token> tokens = new ArrayList<>();
    for (TextNormalizer.Piece piece : pieces) {
      String raw = piece.text();
      String lower = TextNormalizer.lower(raw);
      String latin = TextNormalizer.transliterate(lower);
      String norm = latin != null ? latin : TextNormalizer.fold(lower);
      String expanded = latin != null ? null : TextNormalizer.expand(lower);
      String alt = expanded != null ? expanded : norm;
      String canon = personal ? norm : pack.abbreviationCanonical(norm);
      String skel = TextNormalizer.skeleton(raw, lower, false);
      String pattern = raw.indexOf('I') < 0 ? skel : TextNormalizer.skeleton(raw, lower, true);
      tokens.add(new Token(lower, norm, canon, alt, latin != null, skel, pattern, piece.joinedToPrevious(), sepa ? TextNormalizer.tableForm(raw) : lower,
          phonetic && latin == null ? PhoneticKey.of(norm) : "", latin == null && TextNormalizer.hasTwoSpellings(lower)));
    }

    boolean honorificStripped = false;
    List<String> lookalikes = new ArrayList<>();
    String legalForm = null;
    String legalFormText = null;

    if (personal) {
      while (tokens.size() > 1) {
        Token first = tokens.get(0);
        boolean exact = pack.isHonorific(first.norm());
        if (!exact && !pack.isHonorific(first.skel())) {
          break;
        }
        if (!exact) {
          lookalikes.add(first.lower());
        }
        tokens.remove(0);
        honorificStripped = true;
      }
    } else {
      for (RulePack.LegalForm form : pack.legalForms()) {
        int len = form.tokens().size();
        if (tokens.size() <= len) {
          continue;
        }
        boolean exact = endsWith(tokens, form.tokens(), false);
        if (exact || endsWith(tokens, form.tokens(), true)) {
          if (!exact) {
            for (int i = tokens.size() - len; i < tokens.size(); i++) {
              lookalikes.add(tokens.get(i).lower());
            }
          }
          legalForm = form.canonical();
          legalFormText = String.join(" ", form.tokens());
          for (int i = 0; i < len; i++) {
            tokens.remove(tokens.size() - 1);
          }
          break;
        }
      }
      if (legalForm == null) {
        for (RulePack.LegalForm form : pack.legalForms()) {
          int len = form.tokens().size();
          if (tokens.size() > len && endsWithTypo(tokens, form.tokens())) {
            legalForm = form.canonical();
            List<String> typed = new ArrayList<>();
            for (int i = 0; i < len; i++) {
              typed.add(0, tokens.remove(tokens.size() - 1).norm());
            }
            // The text as typed, so a typo is reported as a normalised suffix.
            legalFormText = String.join(" ", typed);
            break;
          }
        }
      }
      while (tokens.size() > 1) {
        Token first = tokens.get(0);
        boolean exact = pack.isNoiseWord(first.norm());
        if (!exact && !pack.isNoiseWord(first.skel())) {
          break;
        }
        if (!exact) {
          lookalikes.add(first.lower());
        }
        tokens.remove(0);
      }
    }
    return new ParsedName(List.copyOf(tokens), honorificStripped, legalForm, legalFormText, lookalikes);
  }

  /**
   * Where a legal form written as single letters starts within the run of one-character words from
   * {@code from} to {@code end}, leaving at least one word before it; {@code from} if none does.
   */
  private static int legalFormStart(List<TextNormalizer.Piece> pieces, int from, int end, RulePack pack) {
    if (isLegalFormWord(pieces, from, end, pack)) {
      return from; // the whole run is the legal form: "L.L.P."
    }
    for (int k = from + 1; k <= end - 2; k++) {
      if (isLegalFormWord(pieces, k, end, pack)) {
        return k;
      }
    }
    return from;
  }

  private static boolean isLegalFormWord(List<TextNormalizer.Piece> pieces, int from, int end, RulePack pack) {
    StringBuilder joined = new StringBuilder();
    for (int m = from; m < end; m++) {
      joined.append(pieces.get(m).text());
    }
    String word = TextNormalizer.fold(TextNormalizer.lower(joined.toString()));
    for (RulePack.LegalForm form : pack.legalForms()) {
      if (form.tokens().size() == 1 && form.tokens().get(0).equals(word)) {
        return true;
      }
    }
    return false;
  }

  /** The words from {@code from} to {@code end} joined into one; a single word is kept as it is. */
  private static TextNormalizer.Piece join(List<TextNormalizer.Piece> pieces, int from, int end) {
    if (end - from == 1) {
      return pieces.get(from);
    }
    StringBuilder joined = new StringBuilder();
    for (int k = from; k < end; k++) {
      joined.append(pieces.get(k).text());
    }
    return new TextNormalizer.Piece(joined.toString(), pieces.get(from).joinedToPrevious());
  }

  private static boolean isSingleCharacter(String word) {
    return word.codePointCount(0, word.length()) == 1;
  }

  /**
   * Whether the tokens end with the given words with one typo: every word equal except one, of at
   * least {@link #TYPO_MIN_LENGTH} letters, one edit away ("Limted", "Limietd"). Short forms such
   * as LTD or LLP must be exact, since one edit turns them into another form.
   */
  private static boolean endsWithTypo(List<Token> tokens, List<String> tail) {
    int offset = tokens.size() - tail.size();
    int typos = 0;
    for (int i = 0; i < tail.size(); i++) {
      String have = tokens.get(offset + i).norm();
      String want = tail.get(i);
      if (have.equals(want)) {
        continue;
      }
      if (want.length() < TYPO_MIN_LENGTH || !isAsciiLetters(have) || EditDistance.distance(have, want, 1) != 1) {
        return false;
      }
      typos++;
    }
    return typos == 1;
  }

  /**
   * Plain a to z only: a word with lookalike characters must not pass as a typo of a legal form,
   * where it would be dropped without the lookalike being noticed.
   */
  private static boolean isAsciiLetters(String word) {
    for (int i = 0; i < word.length(); i++) {
      char ch = word.charAt(i);
      if (ch < 'a' || ch > 'z') {
        return false;
      }
    }
    return true;
  }

  /**
   * Whether the tokens end with the given words, compared by folded form or by skeleton; by folded
   * form an umlaut may also be written out (beschraenkter for beschränkter).
   */
  private static boolean endsWith(List<Token> tokens, List<String> tail, boolean bySkeleton) {
    int offset = tokens.size() - tail.size();
    for (int i = 0; i < tail.size(); i++) {
      Token t = tokens.get(offset + i);
      String have = bySkeleton ? t.skel() : t.norm();
      String want = tail.get(i);
      if (!have.equals(want) && (bySkeleton || t.transliterated() || want.length() < TYPO_MIN_LENGTH || !TextNormalizer.writtenOut(have, want))) {
        return false;
      }
    }
    return true;
  }
}
