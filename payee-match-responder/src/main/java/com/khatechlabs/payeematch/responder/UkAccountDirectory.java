package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;

/**
 * Looks up an account in the responding institution's own systems. This is the one piece every
 * institution writes itself: the responder cannot know where accounts are kept.
 *
 * <pre>{@code
 * @Component
 * class LedgerDirectory implements UkAccountDirectory {
 *   public AccountLookup find(UkAccount account) {
 *     return ledger.byNumber(account.sortCode().digits(), account.accountNumber())
 *         .map(a -> AccountLookup.found(new RegisteredAccount(
 *             a.legalName(), a.type(), a.status(), a.tradingNames(), a.holders())))
 *         .orElse(AccountLookup.notFound());
 *   }
 * }
 * }</pre>
 *
 * <p>Implementations must be thread-safe. The call runs under the responder's time budget; a call
 * that takes longer is abandoned and the requester is told the check is not possible. An exception
 * is reported to the requester as an internal error without its message.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface UkAccountDirectory {

  /** What the institution holds for {@code account}. */
  AccountLookup find(UkAccount account);
}
