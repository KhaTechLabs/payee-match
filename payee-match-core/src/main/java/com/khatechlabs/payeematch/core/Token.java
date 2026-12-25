package com.khatechlabs.payeematch.core;

/**
 * One word of a name in several comparison forms.
 *
 * @param lower lower-case, diacritics kept
 * @param norm lower-case with diacritics folded
 * @param canon norm with business abbreviations mapped to a canonical word
 * @param alt the other accepted spelling of a word with umlauts and similar letters, written out as
 *     two letters (Müller as mueller, Øster as oester, Åsa as aasa, Sæther as sather); equal to
 *     {@code norm} when the word has none
 * @param transliterated whether the word was written in Greek or Cyrillic and {@code norm} holds
 *     its Latin transliteration
 * @param skel visual skeleton of the original characters, reading a capital I as an imitation of l;
 *     used to recognise lookalike honorifics and legal forms
 * @param pattern the skeleton with each capital I left open as i or l, for lookalike detection
 *     between two names (see {@link TextNormalizer#looksAlike})
 * @param joinedToPrevious whether a hyphen joined this word to the one before it (Smith-Jones)
 * @param table the word as the EPC217-08 SEPA conversion table writes it (Weiß as weis), letters
 *     and digits only; equal to {@code lower} for a word in plain letters
 * @param phonetic the sound-alike key of the word, or empty when phonetic matching is off or the
 *     word is not in plain letters
 * @param twoSpellings whether the word has a letter with two accepted spellings (ä, ö, ü, å, æ, ø,
 *     ß), so it may be compared letter by letter with {@link TextNormalizer#umlautEquivalent}
 *
 * @author Navjyot Joshi
 */
record Token(
    String lower,
    String norm,
    String canon,
    String alt,
    boolean transliterated,
    String skel,
    String pattern,
    boolean joinedToPrevious,
    String table,
    String phonetic,
    boolean twoSpellings) {

  /** This word with a different table form. */
  Token withTable(String newTable) {
    return new Token(
        lower,
        norm,
        canon,
        alt,
        transliterated,
        skel,
        pattern,
        joinedToPrevious,
        newTable,
        phonetic,
        twoSpellings);
  }

  /**
   * Whether the two words are the same after folding: equal folded forms, or one side's umlaut
   * written out as two letters (Müller and Mueller), letter by letter where a word has several
   * (Frøvænget and Froevaenget).
   */
  boolean sameFolded(Token other) {
    return norm.equals(other.norm)
        || alt.equals(other.norm)
        || norm.equals(other.alt)
        || table.equals(other.table)
        || ((twoSpellings || other.twoSpellings)
            && !transliterated
            && !other.transliterated
            && TextNormalizer.umlautEquivalent(lower, other.lower));
  }

  /**
   * Whether the two words look the same. A capital I matches i or l, because it can be either: the
   * letter i in a name held in capitals ({@code IMPERIAL}), or an imitation of l ({@code
   * ImperiaI}).
   */
  boolean looksLike(Token other) {
    return TextNormalizer.looksAlike(pattern, other.pattern);
  }
}
