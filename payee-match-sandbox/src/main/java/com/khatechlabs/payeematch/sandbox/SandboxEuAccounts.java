package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import com.khatechlabs.payeematch.protocol.eu.VopAccountLookup;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * The EU accounts a sandbox holds, answered under the EPC Verification Of Payee scheme. {@link
 * #standard()} gives the accounts in {@link SandboxEuScenarios} and about 120 generated ones with
 * names from several EU countries, the same on every run. All names are made up.
 *
 * <p>Accounts can also be read from CSV with {@link #fromCsv}: {@value #CSV_HEADER}. Lists are
 * separated by {@code |}; an identifier is written {@code SCHEME:code}, for example {@code
 * LEI:5299009N8OZ9BFHT6V31} or {@code TXID:DE123456789}.
 *
 * @author Navjyot Joshi
 */
public final class SandboxEuAccounts {

  /** The CSV header line. */
  public static final String CSV_HEADER =
      "iban,name,type,status,tradingNames,jointHolders,identifiers,note";

  private static final int GENERATED = 120;
  private static final long SEED = 20_261_217L;

  private final Map<String, SandboxEuAccount> byIban;

  private SandboxEuAccounts(Map<String, SandboxEuAccount> byIban) {
    this.byIban = Collections.unmodifiableMap(new LinkedHashMap<>(byIban));
  }

  /** The scenario accounts and the generated ones. */
  public static SandboxEuAccounts standard() {
    Builder b = builder();
    scenarios(b);
    generate(b);
    return b.build();
  }

  /** Starts an empty builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** A builder holding these accounts, to add more. */
  public Builder toBuilder() {
    Builder b = new Builder();
    byIban.values().forEach(b::add);
    return b;
  }

  /** Every account, in the order they were added. */
  public List<SandboxEuAccount> all() {
    return List.copyOf(byIban.values());
  }

  /** Number of accounts. */
  public int size() {
    return byIban.size();
  }

  /** The account with this IBAN. */
  public Optional<SandboxEuAccount> find(Iban iban) {
    return Optional.ofNullable(byIban.get(iban.value()));
  }

  /** What a responding PSP holding these accounts finds for {@code iban}. */
  public VopAccountLookup lookup(Iban iban) {
    SandboxEuAccount held = byIban.get(iban.value());
    return held == null
        ? VopAccountLookup.notFound()
        : VopAccountLookup.found(held.holder(), held.identifiers());
  }

  /** Writes the accounts as CSV, header first. */
  public void writeCsv(Writer out) throws IOException {
    out.write(CSV_HEADER);
    out.write('\n');
    for (SandboxEuAccount a : byIban.values()) {
      RegisteredAccount h = a.holder();
      List<String> ids = new ArrayList<>();
      for (PartyIdentifier id : a.identifiers()) {
        ids.add(id.scheme() + ":" + id.value());
      }
      List<String> fields =
          List.of(
              a.iban().value(),
              h.name(),
              h.type().name(),
              h.status().name(),
              String.join("|", h.tradingNames()),
              String.join("|", h.jointHolders()),
              String.join("|", ids),
              a.note());
      for (int i = 0; i < fields.size(); i++) {
        if (i > 0) {
          out.write(',');
        }
        out.write(SandboxAccounts.quote(fields.get(i)));
      }
      out.write('\n');
    }
  }

  /**
   * Reads accounts written by {@link #writeCsv} or by hand. Blank lines and lines starting with
   * {@code #} are skipped; the header line is optional.
   *
   * @throws IllegalArgumentException if a line is invalid; the message names the line number
   */
  public static SandboxEuAccounts fromCsv(Reader in) throws IOException {
    Builder b = builder();
    BufferedReader r = in instanceof BufferedReader br ? br : new BufferedReader(in);
    String line;
    int number = 0;
    while ((line = r.readLine()) != null) {
      number++;
      String trimmed = line.strip();
      if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.equals(CSV_HEADER)) {
        continue;
      }
      try {
        b.add(parse(SandboxAccounts.split(line)));
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("line " + number + ": " + e.getMessage(), e);
      }
    }
    return b.build();
  }

  private static SandboxEuAccount parse(List<String> f) {
    if (f.size() < 4 || f.size() > 8) {
      throw new IllegalArgumentException("expected 4 to 8 fields, found " + f.size());
    }
    Iban iban = Iban.parse(f.get(0));
    RegisteredAccount holder =
        new RegisteredAccount(
            f.get(1),
            SandboxAccounts.enumValue(AccountType.class, f.get(2), "type"),
            SandboxAccounts.enumValue(AccountStatus.class, f.get(3), "status"),
            SandboxAccounts.list(f.size() > 4 ? f.get(4) : ""),
            SandboxAccounts.list(f.size() > 5 ? f.get(5) : ""));
    List<PartyIdentifier> ids = new ArrayList<>();
    for (String id : SandboxAccounts.list(f.size() > 6 ? f.get(6) : "")) {
      ids.add(identifier(id));
    }
    return new SandboxEuAccount(iban, holder, ids, f.size() > 7 ? f.get(7) : "");
  }

  private static PartyIdentifier identifier(String text) {
    int colon = text.indexOf(':');
    if (colon <= 0 || colon == text.length() - 1) {
      throw new IllegalArgumentException("identifier must be SCHEME:code");
    }
    String scheme = text.substring(0, colon).strip();
    String value = text.substring(colon + 1).strip();
    return switch (scheme.toUpperCase(Locale.ROOT)) {
      case "LEI" -> PartyIdentifier.lei(value);
      case "BIC" -> PartyIdentifier.bic(value);
      default ->
          scheme.matches("[A-Z0-9]{1,4}")
              ? PartyIdentifier.code(scheme, value)
              : PartyIdentifier.proprietary(scheme, value);
    };
  }

  // --- Standard accounts -----------------------------------------------------------------------

  private static void scenarios(Builder b) {
    b.add(SandboxEuScenarios.PERSONAL, active("Jürgen Müller", AccountType.PERSONAL), "personal");
    b.add(
        SandboxEuScenarios.JOINT,
        new RegisteredAccount(
            "Marie Dupont",
            AccountType.PERSONAL,
            AccountStatus.ACTIVE,
            List.of(),
            List.of("Pierre Dupont")),
        "joint");
    b.add(
        new SandboxEuAccount(
            SandboxEuScenarios.BUSINESS,
            active("Acme Handels GmbH", AccountType.BUSINESS),
            List.of(SandboxEuScenarios.LEI, SandboxEuScenarios.TAX_ID),
            "business with LEI and tax number"));
    b.add(
        SandboxEuScenarios.TRADING_AS,
        new RegisteredAccount(
            "Sofia Rossi",
            AccountType.BUSINESS,
            AccountStatus.ACTIVE,
            List.of("Pasticceria Rossi"),
            List.of()),
        "sole trader with trading name");
    b.add(
        SandboxEuScenarios.GREEK,
        active("Γεώργιος Παπαδόπουλος", AccountType.PERSONAL),
        "name held in Greek script");
    b.add(
        SandboxEuScenarios.CLOSED,
        active("Lukas Schmidt", AccountType.PERSONAL).withStatus(AccountStatus.CLOSED),
        "closed");
    b.add(SandboxEuScenarios.FAULT_SLOW, active("Anna Becker", AccountType.PERSONAL), "slow");
    for (Iban fault :
        List.of(
            SandboxEuScenarios.FAULT_TIMEOUT,
            SandboxEuScenarios.FAULT_SERVER_ERROR,
            SandboxEuScenarios.FAULT_UNAVAILABLE,
            SandboxEuScenarios.FAULT_RATE_LIMITED,
            SandboxEuScenarios.FAULT_MALFORMED,
            SandboxEuScenarios.FAULT_CONNECTION_CLOSED)) {
      b.add(fault, active("Fault Account", AccountType.PERSONAL), "fault");
    }
  }

  private static final String[] GIVEN = {
    "Anna",
    "Lena",
    "Felix",
    "Jonas",
    "Klara",
    "Matthias",
    "Sophie",
    "Julien",
    "Camille",
    "Élodie",
    "François",
    "Hélène",
    "Luca",
    "Giulia",
    "Matteo",
    "Chiara",
    "Lorenzo",
    "Francesca",
    "Lucía",
    "José",
    "Álvaro",
    "Carmen",
    "Inés",
    "Sergio",
    "Daan",
    "Sanne",
    "Bram",
    "Femke",
    "Joost",
    "Agnieszka",
    "Piotr",
    "Katarzyna",
    "Tomasz",
    "Zofia",
    "Søren",
    "Mette",
    "Björn",
    "Åsa",
    "Mikko",
    "Aino",
    "João",
    "Inês",
    "Tiago",
    "Mariana",
    "Seán",
    "Aoife",
    "Ondřej",
    "Eliška"
  };

  private static final String[] SURNAMES = {
    "Schneider",
    "Fischer",
    "Weber",
    "Wagner",
    "Hoffmann",
    "Schäfer",
    "Koch",
    "Bauer",
    "Martin",
    "Bernard",
    "Dubois",
    "Lefèvre",
    "Moreau",
    "Girard",
    "Rossi",
    "Russo",
    "Ferrari",
    "Esposito",
    "Bianchi",
    "Romano",
    "García",
    "Fernández",
    "López",
    "Martínez",
    "Sánchez",
    "Pérez",
    "de Vries",
    "van den Berg",
    "Jansen",
    "Visser",
    "Bakker",
    "Kowalski",
    "Nowak",
    "Wiśniewski",
    "Wójcik",
    "Jensen",
    "Nielsen",
    "Andersson",
    "Lindqvist",
    "Virtanen",
    "Korhonen",
    "Silva",
    "Santos",
    "Ferreira",
    "Murphy",
    "O'Brien",
    "Novák",
    "Dvořák"
  };

  private static final String[] BUSINESS_FIRST = {
    "Alpen",
    "Rhein",
    "Atlantique",
    "Mediterranea",
    "Iberia",
    "Nordic",
    "Baltic",
    "Danubio",
    "Lumière",
    "Sole",
    "Molen",
    "Vistula"
  };

  private static final String[] BUSINESS_SECOND = {
    "Logistik",
    "Bau",
    "Conseil",
    "Trasporti",
    "Distribución",
    "Techniek",
    "Handel",
    "Services",
    "Software",
    "Immobilier",
    "Alimentari",
    "Energía"
  };

  private static final String[] LEGAL_FORMS = {
    "GmbH",
    "AG",
    "SARL",
    "SAS",
    "S.r.l.",
    "S.p.A.",
    "S.L.",
    "S.A.",
    "B.V.",
    "N.V.",
    "Sp. z o.o.",
    "ApS",
    "AB",
    "Oy",
    "Lda",
    "Ltd"
  };

  private static final String[] TRADES = {
    "Bäckerei",
    "Boulangerie",
    "Pasticceria",
    "Panadería",
    "Bakkerij",
    "Malerbetrieb",
    "Plomberie",
    "Idraulica",
    "Fontanería",
    "Loodgieter"
  };

  /** Deterministic: {@link Random} with a fixed seed gives the same sequence on every JVM. */
  private static void generate(Builder b) {
    Random random = new Random(SEED);
    for (int i = 0; i < GENERATED; i++) {
      Iban iban = SandboxEuScenarios.account(String.format(Locale.ROOT, "1%09d", i + 1));
      int kind = random.nextInt(100);
      RegisteredAccount holder;
      String note;
      if (kind < 55) {
        holder = active(person(random), AccountType.PERSONAL);
        note = "personal";
      } else if (kind < 67) {
        String surname = pick(random, SURNAMES);
        holder =
            new RegisteredAccount(
                pick(random, GIVEN) + " " + surname,
                AccountType.PERSONAL,
                AccountStatus.ACTIVE,
                List.of(),
                List.of(pick(random, GIVEN) + " " + surname));
        note = "joint";
      } else if (kind < 90) {
        holder =
            active(
                pick(random, BUSINESS_FIRST)
                    + " "
                    + pick(random, BUSINESS_SECOND)
                    + " "
                    + pick(random, LEGAL_FORMS),
                AccountType.BUSINESS);
        note = "business";
      } else if (kind < 97) {
        String surname = pick(random, SURNAMES);
        holder =
            new RegisteredAccount(
                pick(random, GIVEN) + " " + surname,
                AccountType.BUSINESS,
                AccountStatus.ACTIVE,
                List.of(pick(random, TRADES) + " " + surname),
                List.of());
        note = "sole trader with trading name";
      } else {
        holder = active(person(random), AccountType.PERSONAL).withStatus(AccountStatus.CLOSED);
        note = "closed";
      }
      b.add(iban, holder, note);
    }
  }

  private static String person(Random random) {
    return pick(random, GIVEN) + " " + pick(random, SURNAMES);
  }

  private static String pick(Random random, String[] values) {
    return values[random.nextInt(values.length)];
  }

  private static RegisteredAccount active(String name, AccountType type) {
    return RegisteredAccount.of(name, type);
  }

  /** Builder for {@link SandboxEuAccounts}. */
  public static final class Builder {

    private final Map<String, SandboxEuAccount> byIban = new LinkedHashMap<>();

    private Builder() {}

    /** Adds an account; replaces one with the same IBAN. */
    public Builder add(SandboxEuAccount account) {
      if (account == null) {
        throw new IllegalArgumentException("account must not be null");
      }
      byIban.put(account.iban().value(), account);
      return this;
    }

    /** Adds an account without identification codes. */
    public Builder add(Iban iban, RegisteredAccount holder, String note) {
      return add(new SandboxEuAccount(iban, holder, List.of(), note));
    }

    /** Builds the set. */
    public SandboxEuAccounts build() {
      return new SandboxEuAccounts(byIban);
    }
  }
}
