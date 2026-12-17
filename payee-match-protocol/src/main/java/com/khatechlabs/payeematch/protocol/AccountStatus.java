package com.khatechlabs.payeematch.protocol;

/**
 * State of a registered account that decides whether its name may be checked at all.
 *
 * @author Navjyot Joshi
 */
public enum AccountStatus {
  /** Open, and its name can be checked. */
  ACTIVE,
  /** The holder has opted out of name checking. */
  OPTED_OUT,
  /** Moved to another provider through an account switching service. */
  SWITCHED,
  /** Closed. Treated like an account that does not exist, so no name is confirmed. */
  CLOSED,
  /** A kind of account the responder does not offer name checking for. */
  NOT_SUPPORTED
}
