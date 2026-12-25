package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import java.math.BigInteger;
import java.util.Locale;

/**
 * The sandbox's fixed EU Verification Of Payee test accounts, one for each situation a requesting
 * PSP must handle. The IBANs stay the same between releases, so tests can rely on them. All names
 * are made up.
 *
 * <p>The IBANs are German in form, with bank codes starting {@code 0000000}, which the German bank
 * code system never assigns. The BICs have {@code 0} as the second character of the location code,
 * which ISO 9362 reserves for test BICs.
 *
 * @author Navjyot Joshi
 */
public final class SandboxEuScenarios {

  /** BIC of the sandbox PSP, which answers the requests. */
  public static final Bic BIC = Bic.parse("SBOXDEF0XXX");

  /** BIC of the sandbox requester, listed in the sandbox's directory with its certificate. */
  public static final Bic REQUESTER_BIC = Bic.parse("SBRQDEF0XXX");

  /** Bank code of the sandbox PSP in its IBANs. */
  public static final String BANK_CODE = "00000001";

  /**
   * BIC of a PSP that is not in the sandbox's directory: the requester has no endpoint to call. The
   * sandbox's IBAN resolver maps {@link #NOT_IN_SCHEME} to it.
   */
  public static final Bic NOT_IN_SCHEME_BIC = Bic.parse("SBNSDEF0XXX");

  /** Bank code of {@link #NOT_IN_SCHEME_BIC}. */
  public static final String NOT_IN_SCHEME_BANK_CODE = "00000009";

  /** Personal account of "Jürgen Müller": {@code Juergen Mueller} matches, a typo is close. */
  public static final Iban PERSONAL = account("0000000001");

  /** Joint account of "Marie Dupont" and "Pierre Dupont"; either full name matches. */
  public static final Iban JOINT = account("0000000002");

  /**
   * Business account of "Acme Handels GmbH", with LEI {@link #LEI} and tax number {@link #TAX_ID}.
   */
  public static final Iban BUSINESS = account("0000000003");

  /** LEI of {@link #BUSINESS}. */
  public static final PartyIdentifier LEI = PartyIdentifier.lei("5299009N8OZ9BFHT6V31");

  /** Tax number of {@link #BUSINESS}, scheme {@code TXID}. */
  public static final PartyIdentifier TAX_ID = PartyIdentifier.code("TXID", "DE123456789");

  /** Sole trader "Sofia Rossi", trading as "Pasticceria Rossi"; business account. */
  public static final Iban TRADING_AS = account("0000000004");

  /** Personal account held in Greek script, "Γεώργιος Παπαδόπουλος". */
  public static final Iban GREEK = account("0000000005");

  /** Closed account of "Lukas Schmidt": the answer is {@code NOAP}. */
  public static final Iban CLOSED = account("0000000006");

  /** An IBAN of the sandbox PSP that it does not hold: the answer is {@code NOAP}. */
  public static final Iban UNKNOWN = account("0000000099");

  /** An IBAN at {@link #NOT_IN_SCHEME_BIC}, a PSP that does not take part. */
  public static final Iban NOT_IN_SCHEME = iban(NOT_IN_SCHEME_BANK_CODE + "0000000001");

  /** Answers after 10 seconds, longer than the scheme allows. */
  public static final Iban FAULT_TIMEOUT = account("0000009001");

  /** Answers HTTP 500. */
  public static final Iban FAULT_SERVER_ERROR = account("0000009002");

  /** Answers HTTP 503 with {@code Retry-After: 1}. */
  public static final Iban FAULT_UNAVAILABLE = account("0000009003");

  /** Answers HTTP 429 with {@code Retry-After: 1}. */
  public static final Iban FAULT_RATE_LIMITED = account("0000009004");

  /** Answers 200 with a body that is not valid JSON. */
  public static final Iban FAULT_MALFORMED = account("0000009005");

  /** Closes the connection without answering. */
  public static final Iban FAULT_CONNECTION_CLOSED = account("0000009007");

  /** Personal account of "Anna Becker" that answers normally after one second. */
  public static final Iban FAULT_SLOW = account("0000009008");

  private SandboxEuScenarios() {}

  /** An IBAN of the sandbox PSP with this 10-digit account number. */
  static Iban account(String accountNumber) {
    return iban(BANK_CODE + accountNumber);
  }

  /** A German IBAN for {@code bban}, with its check digits. */
  static Iban iban(String bban) {
    String digits = bban + "131400"; // "DE00" moved to the end
    int check = 98 - new BigInteger(digits).mod(BigInteger.valueOf(97)).intValue();
    return Iban.parse(String.format(Locale.ROOT, "DE%02d%s", check, bban));
  }
}
