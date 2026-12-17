package com.khatechlabs.payeematch.demo.ledger;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.responder.UkAccountDirectory;
import org.springframework.stereotype.Component;

/**
 * What the responder asks when another institution checks a name: is this account ours, and whose
 * is it? The starter finds this bean and calls it on a bounded thread pool with a time limit.
 *
 * <p>Return the facts; the library decides the outcome and reason code. A missing account gives
 * AC01, a sort code Demo Bank does not hold gives SCNS, and the account status gives OPTO, AC01 or
 * CASS.
 *
 * @author Navjyot Joshi
 */
@Component
public class LedgerDirectory implements UkAccountDirectory {

  private final Ledger ledger;

  /** Looks accounts up in {@code ledger}. */
  public LedgerDirectory(Ledger ledger) {
    this.ledger = ledger;
  }

  @Override
  public AccountLookup find(UkAccount account) {
    String sortCode = account.sortCode().digits();
    if (!ledger.servesSortCode(sortCode)) {
      return AccountLookup.sortCodeNotServed();
    }
    return ledger
        .find(sortCode, account.accountNumber())
        .map(
            a ->
                AccountLookup.found(
                    new RegisteredAccount(
                        a.holderName(),
                        a.business() ? AccountType.BUSINESS : AccountType.PERSONAL,
                        a.status(),
                        a.tradingNames(),
                        a.otherHolders())))
        .orElse(AccountLookup.notFound());
  }
}
