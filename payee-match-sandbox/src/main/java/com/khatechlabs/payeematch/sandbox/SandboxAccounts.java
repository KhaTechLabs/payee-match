package com.khatechlabs.payeematch.sandbox;

import static com.khatechlabs.payeematch.sandbox.SandboxScenarios.BANK;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.SortCode;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * The accounts a sandbox holds. Immutable and thread-safe.
 *
 * <p>{@link #standard()} holds the {@link SandboxScenarios fixed scenario accounts} and about 280
 * generated ones: single and joint personal accounts, companies, sole traders with trading names,
 * and some opted-out, closed and switched accounts. The generated accounts are the same on every
 * run and every JVM. All names are made up.
 *
 * <p>Accounts can also be read from and written to CSV, with the columns {@code sortCode,
 * accountNumber, secondaryReference, name, type, status, tradingNames, jointHolders, note}. Several
 * trading names or joint holders are separated by {@code |}. Fields with commas or quotes are
 * quoted as usual for CSV.
 *
 * @author Navjyot Joshi
 */
public final class SandboxAccounts {

  /** The CSV header line. */
  public static final String CSV_HEADER =
      "sortCode,accountNumber,secondaryReference,name,type,status,tradingNames,jointHolders,note";

  private static final int GENERATED = 280;
  private static final long SEED = 20_261_201L;

  private static final String[] GIVEN = {
    "Oliver",
    "Amelia",
    "George",
    "Isla",
    "Harry",
    "Ava",
    "Jack",
    "Mia",
    "Noah",
    "Grace",
    "Leo",
    "Freya",
    "Arthur",
    "Lily",
    "Thomas",
    "Ella",
    "James",
    "Sophie",
    "William",
    "Chloe",
    "Daniel",
    "Hannah",
    "Samuel",
    "Lucy",
    "Joseph",
    "Ruby",
    "Mohammed",
    "Aisha",
    "Arjun",
    "Ananya",
    "Wei",
    "Mei",
    "Kwame",
    "Ama",
    "Tomasz",
    "Zofia",
    "Liam",
    "Niamh",
    "Rhys",
    "Cerys",
    "Callum",
    "Eilidh",
    "Andrei",
    "Elena",
    "Yusuf",
    "Fatima",
    "Rohan",
    "Deepa",
    "Kofi",
    "Adaeze"
  };

  private static final String[] SURNAMES = {
    "Smith",
    "Jones",
    "Williams",
    "Taylor",
    "Brown",
    "Davies",
    "Evans",
    "Wilson",
    "Thomas",
    "Johnson",
    "Roberts",
    "Robinson",
    "Thompson",
    "Wright",
    "Walker",
    "White",
    "Edwards",
    "Hughes",
    "Green",
    "Hall",
    "Lewis",
    "Harris",
    "Clarke",
    "Patel",
    "Jackson",
    "Wood",
    "Turner",
    "Martin",
    "Cooper",
    "Hill",
    "Ward",
    "Morris",
    "Moore",
    "Clark",
    "Lee",
    "King",
    "Baker",
    "Harrison",
    "Morgan",
    "Allen",
    "Khan",
    "Ali",
    "Singh",
    "Begum",
    "Chen",
    "Nowak",
    "Kowalski",
    "Murphy",
    "O'Brien",
    "MacDonald",
    "Okafor",
    "Mensah",
    "Popescu",
    "Shah"
  };

  private static final String[] BUSINESS_FIRST = {
    "Northern", "Atlas", "Summit", "Pioneer", "Harbour", "Crescent", "Meadow", "Riverside",
    "Oakfield", "Bluebell", "Granite", "Beacon", "Kestrel", "Willow", "Thistle", "Lighthouse"
  };

  private static final String[] BUSINESS_SECOND = {
    "Builders",
    "Logistics",
    "Consulting",
    "Bakery",
    "Engineering",
    "Software",
    "Catering",
    "Joinery",
    "Design",
    "Motors",
    "Electrical",
    "Gardens",
    "Print",
    "Travel",
    "Dental",
    "Media"
  };

  private static final String[] LEGAL_FORMS = {"Ltd", "Limited", "LLP", "PLC", "Ltd"};

  private static final String[] TRADES = {
    "Plumbing",
    "Decorating",
    "Cleaning",
    "Hair Studio",
    "Cafe",
    "Tutoring",
    "Photography",
    "Roofing"
  };

  private final Map<String, SandboxAccount> byKey;
  private final Set<SortCode> sortCodes;

  private SandboxAccounts(Map<String, SandboxAccount> byKey) {
    this.byKey = Collections.unmodifiableMap(new LinkedHashMap<>(byKey));
    Set<SortCode> codes = new LinkedHashSet<>();
    for (SandboxAccount a : byKey.values()) {
      codes.add(a.account().sortCode());
    }
    this.sortCodes = Collections.unmodifiableSet(codes);
  }

  /** The scenario accounts and the generated ones. */
  public static SandboxAccounts standard() {
    Builder b = builder();
    scenarios(b);
    generate(b);
    return b.build();
  }

  /**
   * Reads accounts written by {@link #writeCsv} or by hand. Blank lines and lines starting with
   * {@code #} are skipped; the header line is optional.
   *
   * @throws IllegalArgumentException if a line is invalid; the message names the line number
   */
  public static SandboxAccounts fromCsv(Reader in) throws IOException {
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
        b.add(parse(split(line)));
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("line " + number + ": " + e.getMessage(), e);
      }
    }
    return b.build();
  }

  /** Starts an empty builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** A builder holding these accounts, to add more. */
  public Builder toBuilder() {
    Builder b = new Builder();
    byKey.values().forEach(b::add);
    return b;
  }

  /** Every account, in the order they were added. */
  public List<SandboxAccount> all() {
    return List.copyOf(byKey.values());
  }

  /** Number of accounts. */
  public int size() {
    return byKey.size();
  }

  /** The sort codes these accounts use. */
  public Set<SortCode> sortCodes() {
    return sortCodes;
  }

  /** The account with this sort code and account number, ignoring the secondary reference. */
  public Optional<SandboxAccount> find(UkAccount account) {
    return Optional.ofNullable(byKey.get(key(account)));
  }

  /** What a responder holding these accounts finds for {@code account}. */
  public AccountLookup lookup(UkAccount account) {
    if (!sortCodes.contains(account.sortCode())) {
      return AccountLookup.sortCodeNotServed();
    }
    SandboxAccount held = byKey.get(key(account));
    if (held == null) {
      return AccountLookup.notFound();
    }
    Optional<String> required = held.account().secondaryReference();
    if (required.isPresent()
        && !account
            .secondaryReference()
            .map(SandboxAccounts::reference)
            .equals(Optional.of(reference(required.get())))) {
      return AccountLookup.secondaryReferenceNotFound();
    }
    return AccountLookup.found(held.holder());
  }

  /** Writes the accounts as CSV, header first. */
  public void writeCsv(Writer out) throws IOException {
    out.write(CSV_HEADER);
    out.write('\n');
    for (SandboxAccount a : byKey.values()) {
      RegisteredAccount h = a.holder();
      List<String> fields =
          List.of(
              a.account().sortCode().digits(),
              a.account().accountNumber(),
              a.account().secondaryReference().orElse(""),
              h.name(),
              h.type().name(),
              h.status().name(),
              String.join("|", h.tradingNames()),
              String.join("|", h.jointHolders()),
              a.note());
      for (int i = 0; i < fields.size(); i++) {
        if (i > 0) {
          out.write(',');
        }
        out.write(quote(fields.get(i)));
      }
      out.write('\n');
    }
  }

  static <E extends Enum<E>> E enumValue(Class<E> type, String text, String what) {
    try {
      return Enum.valueOf(type, text.strip().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("unknown " + what + " '" + text.strip() + "'", e);
    }
  }

  static List<String> list(String text) {
    List<String> out = new ArrayList<>();
    int start = 0;
    while (start <= text.length()) {
      int bar = text.indexOf('|', start);
      int end = bar < 0 ? text.length() : bar;
      String s = text.substring(start, end).strip();
      if (!s.isEmpty()) {
        out.add(s);
      }
      start = end + 1;
    }
    return out;
  }

  static List<String> split(String line) {
    List<String> out = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (quoted) {
        if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
          field.append('"');
          i++;
        } else if (c == '"') {
          quoted = false;
        } else {
          field.append(c);
        }
      } else if (c == '"') {
        quoted = true;
      } else if (c == ',') {
        out.add(field.toString());
        field.setLength(0);
      } else {
        field.append(c);
      }
    }
    if (quoted) {
      throw new IllegalArgumentException("unclosed quote");
    }
    out.add(field.toString());
    return out;
  }

  static String quote(String s) {
    if (s.indexOf(',') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0) {
      return s;
    }
    return '"' + s.replace("\"", "\"\"") + '"';
  }

  private static SandboxAccount parse(List<String> f) {
    if (f.size() < 6 || f.size() > 9) {
      throw new IllegalArgumentException("expected 6 to 9 fields, found " + f.size());
    }
    UkAccount account =
        new UkAccount(
            SortCode.parse(f.get(0)),
            f.get(1).strip(),
            f.get(2).isBlank() ? Optional.empty() : Optional.of(f.get(2)));
    RegisteredAccount holder =
        new RegisteredAccount(
            f.get(3),
            enumValue(AccountType.class, f.get(4), "type"),
            enumValue(AccountStatus.class, f.get(5), "status"),
            list(f.size() > 6 ? f.get(6) : ""),
            list(f.size() > 7 ? f.get(7) : ""));
    return new SandboxAccount(account, holder, f.size() > 8 ? f.get(8) : "");
  }

  private static String key(UkAccount a) {
    return a.sortCode().digits() + a.accountNumber();
  }

  private static String reference(String r) {
    return r.replace(" ", "").toUpperCase(Locale.ROOT);
  }

  // --- Standard accounts -----------------------------------------------------------------------

  private static void scenarios(Builder b) {
    b.add(SandboxScenarios.PERSONAL, active("Jonathan Smith", AccountType.PERSONAL), "personal");
    b.add(
        SandboxScenarios.JOINT,
        new RegisteredAccount(
            "Sarah Jones",
            AccountType.PERSONAL,
            AccountStatus.ACTIVE,
            List.of(),
            List.of("David Jones")),
        "joint");
    b.add(SandboxScenarios.BUSINESS, active("Acme Trading Ltd", AccountType.BUSINESS), "business");
    b.add(
        SandboxScenarios.TRADING_AS,
        new RegisteredAccount(
            "Priya Patel",
            AccountType.BUSINESS,
            AccountStatus.ACTIVE,
            List.of("Patel Plumbing"),
            List.of()),
        "sole trader with trading name");
    b.add(
        SandboxScenarios.OPTED_OUT,
        active("Jane Doe", AccountType.PERSONAL).withStatus(AccountStatus.OPTED_OUT),
        "opted out");
    b.add(
        SandboxScenarios.CLOSED,
        active("Robert Brown", AccountType.PERSONAL).withStatus(AccountStatus.CLOSED),
        "closed");
    b.add(
        SandboxScenarios.SWITCHED,
        active("Emily Clark", AccountType.PERSONAL).withStatus(AccountStatus.SWITCHED),
        "switched");
    b.add(
        SandboxScenarios.NOT_SUPPORTED,
        active("Northern Savings Pool", AccountType.BUSINESS)
            .withStatus(AccountStatus.NOT_SUPPORTED),
        "not supported");
    b.add(
        SandboxScenarios.CHARITY,
        active("Harbour Community Trust", AccountType.BUSINESS),
        "charity");
    b.add(
        SandboxScenarios.ROLL_NUMBER,
        active("Michael Green", AccountType.PERSONAL),
        "roll number required");
    b.add(SandboxScenarios.FAULT_SLOW, active("Oliver Taylor", AccountType.PERSONAL), "slow");
    for (UkAccount fault :
        List.of(
            SandboxScenarios.FAULT_TIMEOUT,
            SandboxScenarios.FAULT_SERVER_ERROR,
            SandboxScenarios.FAULT_UNAVAILABLE,
            SandboxScenarios.FAULT_RATE_LIMITED,
            SandboxScenarios.FAULT_MALFORMED,
            SandboxScenarios.FAULT_BAD_SIGNATURE,
            SandboxScenarios.FAULT_CONNECTION_CLOSED)) {
      b.add(fault, active("Fault Account", AccountType.PERSONAL), "fault");
    }
  }

  /** Deterministic: {@link Random} with a fixed seed gives the same sequence on every JVM. */
  private static void generate(Builder b) {
    Random random = new Random(SEED);
    for (int i = 0; i < GENERATED; i++) {
      UkAccount account = new UkAccount(BANK, String.format("3%07d", i + 1), Optional.empty());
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
      } else if (kind < 87) {
        holder =
            active(
                pick(random, BUSINESS_FIRST)
                    + " "
                    + pick(random, BUSINESS_SECOND)
                    + " "
                    + pick(random, LEGAL_FORMS),
                AccountType.BUSINESS);
        note = "business";
      } else if (kind < 93) {
        String surname = pick(random, SURNAMES);
        holder =
            new RegisteredAccount(
                pick(random, GIVEN) + " " + surname,
                AccountType.BUSINESS,
                AccountStatus.ACTIVE,
                List.of(surname + " " + pick(random, TRADES)),
                List.of());
        note = "sole trader with trading name";
      } else if (kind < 96) {
        holder = active(person(random), AccountType.PERSONAL).withStatus(AccountStatus.OPTED_OUT);
        note = "opted out";
      } else if (kind < 98) {
        holder = active(person(random), AccountType.PERSONAL).withStatus(AccountStatus.CLOSED);
        note = "closed";
      } else {
        holder = active(person(random), AccountType.PERSONAL).withStatus(AccountStatus.SWITCHED);
        note = "switched";
      }
      b.add(account, holder, note);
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

  /** Builder for {@link SandboxAccounts}. */
  public static final class Builder {

    private final Map<String, SandboxAccount> byKey = new LinkedHashMap<>();

    private Builder() {}

    /** Adds an account; replaces one with the same sort code and account number. */
    public Builder add(SandboxAccount account) {
      if (account == null) {
        throw new IllegalArgumentException("account must not be null");
      }
      byKey.put(key(account.account()), account);
      return this;
    }

    /** Adds an account. */
    public Builder add(UkAccount account, RegisteredAccount holder, String note) {
      return add(new SandboxAccount(account, holder, note));
    }

    /** Builds the set. */
    public SandboxAccounts build() {
      return new SandboxAccounts(byKey);
    }
  }
}
