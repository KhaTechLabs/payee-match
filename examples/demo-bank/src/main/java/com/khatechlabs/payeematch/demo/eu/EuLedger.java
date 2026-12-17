package com.khatechlabs.payeematch.demo.eu;

import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Stands in for the core banking system of Demo Bank's euro branch: a fixed set of made-up accounts
 * on the German bank code {@value #BANK_CODE}. German bank codes never start with 0, so none of
 * these IBANs can belong to a real account.
 *
 * @author Navjyot Joshi
 */
@Component
public class EuLedger {

  /** The branch's bank code. Made up. */
  public static final String BANK_CODE = "00000002";

  /** LEI of Lindner Werkzeuge GmbH. Made up, with valid check digits. */
  public static final String LINDNER_LEI = "DEMO00LINDNER0000098";

  private static final List<EuLedgerAccount> ACCOUNTS =
      List.of(
          personal("DE79000000020000000001", "Katharina Weber", AccountStatus.ACTIVE),
          new EuLedgerAccount(
              Iban.parse("DE52000000020000000002"),
              "Lena Fischer",
              false,
              AccountStatus.ACTIVE,
              List.of(),
              List.of("Jonas Fischer"),
              List.of()),
          new EuLedgerAccount(
              Iban.parse("DE25000000020000000003"),
              "Lindner Werkzeuge GmbH",
              true,
              AccountStatus.ACTIVE,
              List.of("Lindner Tools"),
              List.of(),
              List.of(PartyIdentifier.lei(LINDNER_LEI))),
          personal("DE95000000020000000004", "Jana Nováková", AccountStatus.ACTIVE),
          personal("DE68000000020000000005", "Felix Braun", AccountStatus.CLOSED));

  private final Map<Iban, EuLedgerAccount> byIban =
      ACCOUNTS.stream()
          .collect(Collectors.toUnmodifiableMap(EuLedgerAccount::iban, Function.identity()));

  /** The account with this IBAN, if Demo Bank holds it. */
  public Optional<EuLedgerAccount> find(Iban iban) {
    return Optional.ofNullable(byIban.get(iban));
  }

  /** Every account, for the README and tests. */
  public List<EuLedgerAccount> all() {
    return ACCOUNTS;
  }

  private static EuLedgerAccount personal(String iban, String name, AccountStatus status) {
    return new EuLedgerAccount(
        Iban.parse(iban), name, false, status, List.of(), List.of(), List.of());
  }
}
