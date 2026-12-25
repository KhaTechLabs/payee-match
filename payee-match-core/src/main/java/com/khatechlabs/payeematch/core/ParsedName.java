package com.khatechlabs.payeematch.core;

import java.util.List;

/**
 * A name reduced to comparable tokens.
 *
 * @param tokens words to compare, after honorific, legal-form and noise removal
 * @param honorificStripped whether a leading honorific was removed
 * @param legalForm canonical legal form removed from the end, or null
 * @param legalFormText the spelling of that legal form as normalised tokens, or null
 * @param lookalikeWords lower-case words that were only recognised as a legal form, honorific or
 *     noise word after mapping lookalike characters (for example a Cyrillic letter inside
 *     "Limited")
 *
 * @author Navjyot Joshi
 */
record ParsedName(
    List<Token> tokens,
    boolean honorificStripped,
    String legalForm,
    String legalFormText,
    List<String> lookalikeWords) {

  /** Copies the list. */
  ParsedName {
    lookalikeWords = List.copyOf(lookalikeWords);
  }
}
