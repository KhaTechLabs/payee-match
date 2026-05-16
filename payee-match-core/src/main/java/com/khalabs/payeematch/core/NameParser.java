package com.khalabs.payeematch.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a raw name into a {@link ParsedName} according to a rule pack.
 *
 * @author Navjyot Joshi
 */
final class NameParser {

  private NameParser() {}

  static ParsedName parse(String text, boolean personal, RulePack pack) {
    List<Token> tokens = new ArrayList<>();
    for (TextNormalizer.Piece piece : TextNormalizer.pieces(TextNormalizer.nfkc(text))) {
      String raw = piece.text();
      String lower = TextNormalizer.lower(raw);
      String norm = TextNormalizer.fold(lower);
      String canon = personal ? norm : pack.abbreviationCanonical(norm);
      tokens.add(
          new Token(
              lower, norm, canon, TextNormalizer.skeleton(raw, lower), piece.joinedToPrevious()));
    }

    boolean honorificStripped = false;
    boolean suspect = false;
    String legalForm = null;
    String legalFormText = null;

    if (personal) {
      while (tokens.size() > 1) {
        Token first = tokens.get(0);
        boolean exact = pack.isHonorific(first.norm());
        if (!exact && !pack.isHonorific(first.skel())) {
          break;
        }
        suspect |= !exact;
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
          suspect |= !exact;
          legalForm = form.canonical();
          legalFormText = String.join(" ", form.tokens());
          for (int i = 0; i < len; i++) {
            tokens.remove(tokens.size() - 1);
          }
          break;
        }
      }
      while (tokens.size() > 1) {
        Token first = tokens.get(0);
        boolean exact = pack.isNoiseWord(first.norm());
        if (!exact && !pack.isNoiseWord(first.skel())) {
          break;
        }
        suspect |= !exact;
        tokens.remove(0);
      }
    }
    return new ParsedName(
        List.copyOf(tokens), honorificStripped, legalForm, legalFormText, suspect);
  }

  /** Whether the tokens end with the given words, compared by folded form or by skeleton. */
  private static boolean endsWith(List<Token> tokens, List<String> tail, boolean bySkeleton) {
    int offset = tokens.size() - tail.size();
    for (int i = 0; i < tail.size(); i++) {
      Token t = tokens.get(offset + i);
      String have = bySkeleton ? t.skel() : t.norm();
      if (!have.equals(tail.get(i))) {
        return false;
      }
    }
    return true;
  }
}
