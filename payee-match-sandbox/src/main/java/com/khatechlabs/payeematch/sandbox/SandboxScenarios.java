package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.protocol.uk.SortCode;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import java.util.Optional;

/**
 * The sandbox's fixed test accounts, one for each situation a requester must handle. The numbers
 * stay the same between releases, so tests can rely on them. All names are made up, and the sort
 * codes are not assigned to any real institution by this project.
 *
 * @author Navjyot Joshi
 */
public final class SandboxScenarios {

  private SandboxScenarios() {}

  /** Sort code of the sandbox bank: personal, joint and business accounts. */
  public static final SortCode BANK = SortCode.parse("112233");

  /** Sort code of the sandbox building society: accounts need a roll number. */
  public static final SortCode BUILDING_SOCIETY = SortCode.parse("112244");

  /**
   * A sort code the sandbox's directory routes to the sandbox but that it does not serve, so the
   * answer is SCNS.
   */
  public static final SortCode NOT_SERVED = SortCode.parse("112299");

  /** Personal account of "Jonathan Smith". */
  public static final UkAccount PERSONAL = bank("10000001");

  /** Joint personal account of "Sarah Jones" and "David Jones". */
  public static final UkAccount JOINT = bank("10000002");

  /** Business account of "Acme Trading Ltd". */
  public static final UkAccount BUSINESS = bank("10000003");

  /** Sole trader "Priya Patel", trading as "Patel Plumbing"; business account. */
  public static final UkAccount TRADING_AS = bank("10000004");

  /** Personal account of "Jane Doe", who opted out of name checks (OPTO). */
  public static final UkAccount OPTED_OUT = bank("10000005");

  /** Closed account of "Robert Brown" (AC01). */
  public static final UkAccount CLOSED = bank("10000006");

  /** Account of "Emily Clark", switched to another provider (CASS). */
  public static final UkAccount SWITCHED = bank("10000007");

  /** Pooled account "Northern Savings Pool", not supported for name checks (ACNS). */
  public static final UkAccount NOT_SUPPORTED = bank("10000008");

  /** Business account of the charity "Harbour Community Trust". */
  public static final UkAccount CHARITY = bank("10000009");

  /** An account number the sandbox bank does not hold (AC01). */
  public static final UkAccount UNKNOWN = bank("19999999");

  /** Roll number of {@link #ROLL_NUMBER}. */
  public static final String ROLL_NUMBER_REFERENCE = "ABC/123456";

  /**
   * Building society account of "Michael Green" with roll number {@link #ROLL_NUMBER_REFERENCE}.
   * Without the roll number, or with another one, the answer is IVCR.
   */
  public static final UkAccount ROLL_NUMBER =
      new UkAccount(BUILDING_SOCIETY, "20000001", Optional.of(ROLL_NUMBER_REFERENCE));

  /** Answers after 10 seconds, longer than a requester should wait. */
  public static final UkAccount FAULT_TIMEOUT = bank("90000001");

  /** Answers HTTP 500. */
  public static final UkAccount FAULT_SERVER_ERROR = bank("90000002");

  /** Answers HTTP 503 with {@code Retry-After: 1}. */
  public static final UkAccount FAULT_UNAVAILABLE = bank("90000003");

  /** Answers HTTP 429 with {@code Retry-After: 1}. */
  public static final UkAccount FAULT_RATE_LIMITED = bank("90000004");

  /** Answers 200 with a signed body that is not valid JSON. */
  public static final UkAccount FAULT_MALFORMED = bank("90000005");

  /** Answers normally, but with a signature over a different body. */
  public static final UkAccount FAULT_BAD_SIGNATURE = bank("90000006");

  /** Closes the connection without answering. */
  public static final UkAccount FAULT_CONNECTION_CLOSED = bank("90000007");

  /** Personal account of "Oliver Taylor" that answers normally after one second. */
  public static final UkAccount FAULT_SLOW = bank("90000008");

  private static UkAccount bank(String accountNumber) {
    return new UkAccount(BANK, accountNumber, Optional.empty());
  }
}
