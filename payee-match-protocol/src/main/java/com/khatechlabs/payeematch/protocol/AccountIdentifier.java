package com.khatechlabs.payeematch.protocol;

/**
 * Identifies the payee's account in a scheme-specific way. UK accounts use a sort code and account
 * number ({@link com.khatechlabs.payeematch.protocol.uk.UkAccount}); other schemes add their own
 * identifier types.
 *
 * @author Navjyot Joshi
 */
public interface AccountIdentifier {

  /** ISO 3166 alpha-2 country whose rule pack applies to names held for this account. */
  String country();
}
