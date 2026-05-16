package com.khalabs.payeematch.core;

/**
 * One word of a name in several comparison forms.
 *
 * @param lower lower-case, diacritics kept
 * @param norm lower-case with diacritics folded
 * @param canon norm with business abbreviations mapped to a canonical word
 * @param skel visual skeleton of the original characters, for lookalike detection
 * @param joinedToPrevious whether a hyphen joined this word to the one before it (Smith-Jones)
 * @author Navjyot Joshi
 */
record Token(String lower, String norm, String canon, String skel, boolean joinedToPrevious) {}
