package com.khatechlabs.payeematch.demo.eu;

import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import java.util.List;

/**
 * A euro account as Demo Bank's core banking system holds it.
 *
 * @param iban the account's IBAN
 * @param holderName legal name of the holder, or of the first holder of a joint account
 * @param business whether it is a business account
 * @param status open, closed or switched away
 * @param tradingNames names a business trades under, if any
 * @param otherHolders further holders of a joint account
 * @param identifiers the holder's identification codes, such as an LEI, that payers may check
 *
 * @author Navjyot Joshi
 */
public record EuLedgerAccount(
    Iban iban,
    String holderName,
    boolean business,
    AccountStatus status,
    List<String> tradingNames,
    List<String> otherHolders,
    List<PartyIdentifier> identifiers) {

  /** Copies the lists. */
  public EuLedgerAccount {
    tradingNames = List.copyOf(tradingNames);
    otherHolders = List.copyOf(otherHolders);
    identifiers = List.copyOf(identifiers);
  }

  /** Leaves out the holder, so an account in a log line names no one. */
  @Override
  public String toString() {
    return "EuLedgerAccount[redacted]";
  }
}
