package com.khalabs.payeematch.demo.eu;

import com.khalabs.payeematch.core.AccountType;
import com.khalabs.payeematch.protocol.RegisteredAccount;
import com.khalabs.payeematch.protocol.eu.Iban;
import com.khalabs.payeematch.protocol.eu.VopAccountLookup;
import com.khalabs.payeematch.responder.EuAccountDirectory;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * What the EU responder asks when another PSP verifies a payee: is this IBAN ours, and whose is it?
 * The starter finds this bean and calls it on a bounded thread pool with a time limit.
 *
 * <p>Return the facts; the library decides the answer. An IBAN not held here, or a closed or
 * switched account, is answered NOAP ("verification not possible"), as the scheme asks.
 *
 * @author Navjyot Joshi
 */
@Component
public class EuLedgerDirectory implements EuAccountDirectory {

  private final EuLedger ledger;

  /** Looks accounts up in {@code ledger}. */
  public EuLedgerDirectory(EuLedger ledger) {
    this.ledger = ledger;
  }

  @Override
  public VopAccountLookup find(Iban iban, Optional<String> accountInformation) {
    return ledger
        .find(iban)
        .map(
            a ->
                VopAccountLookup.found(
                    new RegisteredAccount(
                        a.holderName(),
                        a.business() ? AccountType.BUSINESS : AccountType.PERSONAL,
                        a.status(),
                        a.tradingNames(),
                        a.otherHolders()),
                    a.identifiers()))
        .orElse(VopAccountLookup.notFound());
  }
}
