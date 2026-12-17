package com.khatechlabs.payeematch.core;

/**
 * Kind of account holder; selects the personal or business matching path.
 *
 * @author Navjyot Joshi
 */
public enum AccountType {
  /** Natural person, possibly with joint holders. */
  PERSONAL,
  /** Legal entity or sole trader operating a business account. */
  BUSINESS,
  /**
   * The account type is not known. If either name carries a recognised legal form (Ltd, PLC...) the
   * business path is used. Otherwise the matcher runs both the personal and the business path and
   * keeps the better result, so it can be more lenient than a correctly typed request. This is the
   * default when no type is given.
   */
  UNKNOWN
}
