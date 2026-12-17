package com.khatechlabs.payeematch.protocol.uk;

/**
 * Result of a UK modulus check.
 *
 * @author Navjyot Joshi
 */
public enum ModulusResult {
  /** The account number is possible at this sort code. It may still not exist. */
  VALID,
  /** The account number cannot exist at this sort code; it was probably mistyped. */
  INVALID,
  /**
   * No rule covers this sort code, or the account is of a kind the rules cannot check (such as some
   * foreign currency accounts). Treat as valid unless other evidence says otherwise.
   */
  NOT_CHECKABLE
}
