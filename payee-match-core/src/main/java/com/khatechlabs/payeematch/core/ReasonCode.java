package com.khatechlabs.payeematch.core;

/**
 * Stable, documented explanation codes attached to every {@link MatchResult}. Codes are part of the
 * public contract: adding is allowed, renaming or removing needs a major version.
 *
 * @author Navjyot Joshi
 */
public enum ReasonCode {
  /** Names are identical after case, whitespace and punctuation normalisation. */
  EXACT_NORMALIZED,
  /** A leading honorific such as Mr or Dr was ignored. */
  TITLE_STRIPPED,
  /** Names differ only by diacritics or letter variants such as the Polish l-stroke. */
  DIACRITIC_FOLDED,
  /** A legal-form suffix (Ltd, Limited, PLC) was ignored or treated as equivalent. */
  SUFFIX_NORMALIZED,
  /** Both names carry a legal form but they are different forms (for example Ltd and PLC). */
  LEGAL_FORM_MISMATCH,
  /** A word abbreviation such as Tech or Intl was expanded. */
  ABBREVIATION_EXPANDED,
  /** An initial was matched against a full name. */
  INITIAL_EXPANSION,
  /** A diminutive or nickname was matched against the formal name. */
  NICKNAME_MATCH,
  /** A single-character edit (typo, transposition) was tolerated. */
  EDIT_DIST_1,
  /** Two character edits were tolerated in a long word. */
  EDIT_DIST_2,
  /** Words differ only by letters that sound the same (Stefan and Stephan, Meier and Meyer). */
  PHONETIC_MATCH,
  /** Words are highly similar by Jaro-Winkler although not within edit tolerance. */
  SIMILAR_SPELLING,
  /** The same words appear in a different order. */
  WORD_ORDER_DIFFERENT,
  /**
   * A registered middle name the payer left out was ignored. Reported only when every other word
   * lines up; otherwise the word is {@link #TOKENS_UNMATCHED}.
   */
  MIDDLE_NAME_OMITTED,
  /** Part of a hyphenated (double-barrelled) surname was dropped or added. */
  COMPOUND_SURNAME_PARTIAL,
  /** One or more words found no counterpart on the other side. */
  TOKENS_UNMATCHED,
  /** The name matched one holder of a joint account. */
  JOINT_HOLDER_MATCH,
  /** The name matched a trading name rather than the legal name. */
  TRADING_NAME_MATCH,
  /** Lookalike characters (for example capital I for l, or Cyrillic letters) were detected. */
  HOMOGLYPH_PENALTY,
  /** The similarity score is below the configured close-match threshold. */
  BELOW_THRESHOLD,
  /**
   * A word written in Greek or Cyrillic matched its Latin spelling after transliteration (Иван and
   * Ivan).
   */
  TRANSLITERATED,
  /**
   * Only the surname was given for a personal name and it matches; reported as a close match when
   * {@link MatchConfig#surnameAloneIsCloseMatch} is set (EPC matching recommendations).
   */
  SURNAME_ONLY,
  /**
   * The registered personal name was given without its last word, such as a Spanish second surname
   * (José García for José García López); reported as a close match when {@link
   * MatchConfig#secondSurnameOmittedIsCloseMatch} is set.
   */
  SECOND_SURNAME_OMITTED,
  /**
   * The surname was given in its other gendered form, as the rule pack's surname endings define it
   * (Jana Novák for Jana Nováková, Ona Kazlauskas for Ona Kazlauskienė); reported as a close match.
   */
  SURNAME_GENDER_FORM,
  /**
   * Words that one name writes apart are written as one word in the other (Abdul Rahman and
   * Abdulrahman, De Souza and Desouza); at most a close match.
   */
  WORD_SPACING_DIFFERENT
}
