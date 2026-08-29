package com.khalabs.payeematch.core;

/**
 * One word of a name in several comparison forms.
 *
 * @param lower lower-case, diacritics kept
 * @param norm lower-case with diacritics folded
 * @param canon norm with business abbreviations mapped to a canonical word
 * @param skel visual skeleton of the original characters, reading a capital I as an imitation of l;
 *     used to recognise lookalike honorifics and legal forms
 * @param pattern the skeleton with each capital I left open as i or l, for lookalike detection
 *     between two names (see {@link TextNormalizer#looksAlike})
 * @param joinedToPrevious whether a hyphen joined this word to the one before it (Smith-Jones)
 * @author Navjyot Joshi
 */
record Token(
    String lower,
    String norm,
    String canon,
    String skel,
    String pattern,
    boolean joinedToPrevious) {

  /**
   * Whether the two words look the same. A capital I matches i or l, because it can be either: the
   * letter i in a name held in capitals ({@code IMPERIAL}), or an imitation of l ({@code
   * ImperiaI}).
   */
  boolean looksLike(Token other) {
    return TextNormalizer.looksAlike(pattern, other.pattern);
  }
}
