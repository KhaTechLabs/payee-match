package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.VopAccountLookup;
import java.util.Optional;

/**
 * The responding PSP's accounts, as the EU responder sees them. Implement it over your ledger or
 * customer system.
 *
 * <p>Called once per request, possibly on a worker thread with a time limit. Must be thread-safe.
 * An exception or a lookup that runs out of time is answered as "verification not possible" (NOAP),
 * as the scheme allows, and logged without the IBAN.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface EuAccountDirectory {

  /**
   * Looks up the account.
   *
   * @param iban the payee's IBAN
   * @param accountInformation additional information the payer gave about the account, such as a
   *     sub-account at an e-money institution (AT-C007), if any
   * @return what was found; {@link VopAccountLookup#notFound()} if the IBAN is not held here
   */
  VopAccountLookup find(Iban iban, Optional<String> accountInformation);
}
