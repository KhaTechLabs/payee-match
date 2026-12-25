package com.khatechlabs.payeematch.demo.ledger;

import com.khatechlabs.payeematch.protocol.AccountStatus;
import java.util.List;

/**
 * An account as Demo Bank's core banking system holds it. A real bank has its own model; the
 * directory maps it to what the responder needs.
 *
 * @param sortCode six digits
 * @param accountNumber eight digits
 * @param holderName legal name of the holder, or of the first holder of a joint account
 * @param business whether it is a business account
 * @param status open, opted out of name checks, closed or switched away
 * @param tradingNames names a business trades under, if any
 * @param otherHolders further holders of a joint account
 *
 * @author Navjyot Joshi
 */
public record LedgerAccount(
    String sortCode,
    String accountNumber,
    String holderName,
    boolean business,
    AccountStatus status,
    List<String> tradingNames,
    List<String> otherHolders) {

  /** Copies the lists. */
  public LedgerAccount {
    tradingNames = List.copyOf(tradingNames);
    otherHolders = List.copyOf(otherHolders);
  }

  /** Leaves out the holder and the account, so an account in a log line names no one. */
  @Override
  public String toString() {
    return "LedgerAccount[redacted]";
  }
}
