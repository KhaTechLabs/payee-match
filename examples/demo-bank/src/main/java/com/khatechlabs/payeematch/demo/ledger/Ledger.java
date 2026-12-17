package com.khatechlabs.payeematch.demo.ledger;

import com.khatechlabs.payeematch.protocol.AccountStatus;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Stands in for Demo Bank's core banking system: a fixed set of made-up accounts on sort code
 * {@value #SORT_CODE}. A real bank queries its own systems here, usually through an indexed lookup
 * by sort code and account number.
 *
 * @author Navjyot Joshi
 */
@Component
public class Ledger {

  /** Demo Bank's only sort code. Made up. */
  public static final String SORT_CODE = "445566";

  private static final List<LedgerAccount> ACCOUNTS =
      List.of(
          personal("20000001", "Amelia Hughes"),
          new LedgerAccount(
              SORT_CODE,
              "20000002",
              "Thomas Wright",
              false,
              AccountStatus.ACTIVE,
              List.of(),
              List.of("Grace Wright")),
          new LedgerAccount(
              SORT_CODE,
              "20000003",
              "Riverside Bakery Limited",
              true,
              AccountStatus.ACTIVE,
              List.of("Riverside Bakes"),
              List.of()),
          new LedgerAccount(
              SORT_CODE,
              "20000004",
              "Daniel Okafor",
              true,
              AccountStatus.ACTIVE,
              List.of("Okafor Electrical"),
              List.of()),
          withStatus("20000005", "Sophie Turner", AccountStatus.OPTED_OUT),
          withStatus("20000006", "Harry Evans", AccountStatus.CLOSED),
          withStatus("20000007", "Chloe Baker", AccountStatus.SWITCHED));

  private final Map<String, LedgerAccount> byNumber =
      ACCOUNTS.stream()
          .collect(Collectors.toUnmodifiableMap(LedgerAccount::accountNumber, Function.identity()));

  /** Whether Demo Bank holds accounts on {@code sortCode}. */
  public boolean servesSortCode(String sortCode) {
    return SORT_CODE.equals(sortCode);
  }

  /** The account with this sort code and number, if Demo Bank holds it. */
  public Optional<LedgerAccount> find(String sortCode, String accountNumber) {
    if (!servesSortCode(sortCode)) {
      return Optional.empty();
    }
    return Optional.ofNullable(byNumber.get(accountNumber));
  }

  /** Every account, for the README and tests. */
  public List<LedgerAccount> all() {
    return ACCOUNTS;
  }

  private static LedgerAccount personal(String number, String name) {
    return withStatus(number, name, AccountStatus.ACTIVE);
  }

  private static LedgerAccount withStatus(String number, String name, AccountStatus status) {
    return new LedgerAccount(SORT_CODE, number, name, false, status, List.of(), List.of());
  }
}
