package com.khatechlabs.payeematch.protocol.uk;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Checks that a UK account number is possible at its sort code, following Vocalink's public
 * specification "Validating account numbers: UK modulus checking" (version 9.00 at the time of
 * writing).
 *
 * <p>The weight table ({@code valacdos.txt}) and sort code substitution table ({@code
 * scsubtab.txt}) are published by Vocalink and change several times a year. They are not part of
 * this library: download them from Vocalink and load them with {@link #load}. Reload whenever
 * Vocalink publishes a new version.
 *
 * <p>A modulus check catches mistyped account numbers before a payment or name check is sent. It
 * does not show that an account exists. Instances are immutable and thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class ModulusChecker {

  private enum Method {
    MOD10,
    MOD11,
    DBLAL
  }

  /** One line of the weight table. Weights are never modified after loading. */
  private static final class Rule {
    final int start;
    final int end;
    final Method method;
    final int[] weights;
    final int exception;

    Rule(int start, int end, Method method, int[] weights, int exception) {
      this.start = start;
      this.end = end;
      this.method = method;
      this.weights = weights;
      this.exception = exception;
    }
  }

  // Positions in the 14-digit number: sort code u v w x y z, account number a b c d e f g h.
  private static final int A = 6;
  private static final int B = 7;
  private static final int C = 8;
  private static final int G = 12;
  private static final int H = 13;

  private static final int[] EXCEPTION_2_WEIGHTS = {0, 0, 1, 2, 5, 3, 6, 4, 8, 7, 10, 9, 3, 1};
  private static final int[] EXCEPTION_2_WEIGHTS_G9 = {0, 0, 0, 0, 0, 0, 0, 0, 8, 7, 10, 9, 3, 1};
  private static final String EXCEPTION_8_SORT_CODE = "090126";
  private static final String EXCEPTION_9_SORT_CODE = "309634";
  private static final int EXCEPTION_1_ADDITION = 27;

  private final List<Rule> rules;
  private final Map<String, String> substitutions;

  private ModulusChecker(List<Rule> rules, Map<String, String> substitutions) {
    this.rules = rules;
    this.substitutions = substitutions;
  }

  /**
   * Loads the two Vocalink files.
   *
   * @param weightTable {@code valacdos.txt}
   * @param substitutionTable {@code scsubtab.txt}
   * @throws IllegalArgumentException if a line is malformed
   */
  public static ModulusChecker load(Path weightTable, Path substitutionTable) throws IOException {
    try (Reader weights = Files.newBufferedReader(weightTable, StandardCharsets.US_ASCII);
        Reader subs = Files.newBufferedReader(substitutionTable, StandardCharsets.US_ASCII)) {
      return read(weights, subs);
    }
  }

  /**
   * Reads the two tables from readers, in the same formats as the Vocalink files.
   *
   * @throws IllegalArgumentException if a line is malformed
   */
  public static ModulusChecker read(Reader weightTable, Reader substitutionTable)
      throws IOException {
    List<Rule> rules = new ArrayList<>();
    int lineNo = 0;
    BufferedReader in = new BufferedReader(weightTable);
    for (String line = in.readLine(); line != null; line = in.readLine()) {
      lineNo++;
      if (!line.isBlank()) {
        rules.add(parseRule(line, lineNo));
      }
    }
    Map<String, String> subs = new HashMap<>();
    lineNo = 0;
    BufferedReader sin = new BufferedReader(substitutionTable);
    for (String line = sin.readLine(); line != null; line = sin.readLine()) {
      lineNo++;
      if (line.isBlank()) {
        continue;
      }
      String[] f = fields(line);
      if (f.length != 2 || !isSortCode(f[0]) || !isSortCode(f[1])) {
        throw new IllegalArgumentException("Malformed substitution table line " + lineNo);
      }
      subs.put(f[0], f[1]);
    }
    return new ModulusChecker(List.copyOf(rules), Map.copyOf(subs));
  }

  private static Rule parseRule(String line, int lineNo) {
    String[] f = fields(line);
    if ((f.length != 17 && f.length != 18) || !isSortCode(f[0]) || !isSortCode(f[1])) {
      throw new IllegalArgumentException("Malformed weight table line " + lineNo);
    }
    try {
      Method method = Method.valueOf(f[2].toUpperCase(Locale.ROOT));
      int[] weights = new int[14];
      for (int i = 0; i < 14; i++) {
        weights[i] = Integer.parseInt(f[3 + i]);
      }
      int exception = f.length == 18 ? Integer.parseInt(f[17]) : 0;
      return new Rule(Integer.parseInt(f[0]), Integer.parseInt(f[1]), method, weights, exception);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Malformed weight table line " + lineNo, e);
    }
  }

  /** Splits a line on runs of spaces or tabs. */
  private static String[] fields(String line) {
    List<String> out = new ArrayList<>();
    int i = 0;
    int n = line.length();
    while (i < n) {
      while (i < n && Character.isWhitespace(line.charAt(i))) {
        i++;
      }
      int start = i;
      while (i < n && !Character.isWhitespace(line.charAt(i))) {
        i++;
      }
      if (i > start) {
        out.add(line.substring(start, i));
      }
    }
    return out.toArray(new String[0]);
  }

  private static boolean isSortCode(String s) {
    return s.length() == 6 && SortCode.allDigits(s);
  }

  /** Checks an account; see {@link UkAccountNumbers} for numbers that are not eight digits. */
  public ModulusResult check(UkAccount account) {
    return check(account.sortCode(), account.accountNumber());
  }

  /**
   * Checks an eight-digit account number at a sort code.
   *
   * @throws IllegalArgumentException if the account number is not eight digits
   */
  public ModulusResult check(SortCode sortCode, String accountNumber) {
    if (accountNumber == null
        || accountNumber.length() != 8
        || !SortCode.allDigits(accountNumber)) {
      throw new IllegalArgumentException("account number must be eight digits");
    }
    int code = Integer.parseInt(sortCode.digits());
    Rule first = null;
    Rule second = null;
    for (Rule r : rules) {
      if (code >= r.start && code <= r.end) {
        if (first == null) {
          first = r;
        } else {
          second = r;
          break;
        }
      }
    }
    if (first == null) {
      return ModulusResult.NOT_CHECKABLE;
    }
    int[] digits = digits(sortCode.digits(), accountNumber);
    if (isForeignCurrency(first, digits) || (second != null && isForeignCurrency(second, digits))) {
      return ModulusResult.NOT_CHECKABLE;
    }

    boolean passedFirst = passes(first, digits);
    if (second == null) {
      if (!passedFirst && first.exception == 14) {
        return result(passesException14Retry(first, digits));
      }
      return result(passedFirst);
    }
    // For these exceptions passing either check is enough; otherwise both must pass.
    boolean eitherSuffices = eitherSuffices(first.exception);
    if (passedFirst) {
      return eitherSuffices ? ModulusResult.VALID : result(passes(second, digits));
    }
    return eitherSuffices ? result(passes(second, digits)) : ModulusResult.INVALID;
  }

  private static boolean eitherSuffices(int exception) {
    return switch (exception) {
      case 2, 9, 10, 11, 12, 13, 14 -> true;
      default -> false;
    };
  }

  private static ModulusResult result(boolean valid) {
    return valid ? ModulusResult.VALID : ModulusResult.INVALID;
  }

  /** Exception 6: a = 4 to 8 and g = h marks a foreign currency account the rules cannot check. */
  private static boolean isForeignCurrency(Rule rule, int[] d) {
    return rule.exception == 6 && d[A] >= 4 && d[A] <= 8 && d[G] == d[H];
  }

  private boolean passes(Rule rule, int[] original) {
    int[] d = original.clone();
    int[] w = rule.weights.clone();
    switch (rule.exception) {
      case 2 -> {
        if (d[A] != 0) {
          w = d[G] == 9 ? EXCEPTION_2_WEIGHTS_G9.clone() : EXCEPTION_2_WEIGHTS.clone();
        }
      }
      case 3 -> {
        // The double alternate check is not needed when c is 6 or 9.
        if (rule.method == Method.DBLAL && (d[C] == 6 || d[C] == 9)) {
          return true;
        }
      }
      case 5 -> {
        String substitute = substitutions.get(sortCodeOf(d));
        if (substitute != null) {
          setSortCode(d, substitute);
        }
      }
      case 7 -> {
        if (d[G] == 9) {
          zeroiseUtoB(w);
        }
      }
      case 8 -> setSortCode(d, EXCEPTION_8_SORT_CODE);
      case 9 -> setSortCode(d, EXCEPTION_9_SORT_CODE);
      case 10 -> {
        int ab = d[A] * 10 + d[B];
        if ((ab == 9 || ab == 99) && d[G] == 9) {
          zeroiseUtoB(w);
        }
      }
      default -> {
        // No change to the method.
      }
    }
    return evaluate(rule.method, rule.exception, d, w);
  }

  private static boolean evaluate(Method method, int exception, int[] d, int[] w) {
    int total = 0;
    for (int i = 0; i < 14; i++) {
      int product = d[i] * w[i];
      total += method == Method.DBLAL ? digitSum(product) : product;
    }
    if (method == Method.DBLAL) {
      if (exception == 1) {
        total += EXCEPTION_1_ADDITION;
      }
      int remainder = Math.floorMod(total, 10);
      if (exception == 5) {
        // The check digit is h.
        return remainder == 0 ? d[H] == 0 : 10 - remainder == d[H];
      }
      return remainder == 0;
    }
    int modulus = method == Method.MOD10 ? 10 : 11;
    int remainder = Math.floorMod(total, modulus);
    if (exception == 4) {
      // The remainder must equal the two-digit check digit gh.
      return remainder == d[G] * 10 + d[H];
    }
    if (exception == 5 && method == Method.MOD11) {
      // The check digit is g.
      if (remainder == 0) {
        return d[G] == 0;
      }
      return remainder != 1 && 11 - remainder == d[G];
    }
    return remainder == 0;
  }

  /**
   * Exception 14 second check: if the last account digit is 0, 1 or 9, drop it, prefix a zero and
   * repeat the check with the same weights.
   */
  private boolean passesException14Retry(Rule rule, int[] original) {
    int h = original[H];
    if (h != 0 && h != 1 && h != 9) {
      return false;
    }
    int[] d = original.clone();
    System.arraycopy(original, A, d, A + 1, 7);
    d[A] = 0;
    return evaluate(rule.method, 0, d, rule.weights);
  }

  private static int digitSum(int n) {
    int v = Math.abs(n);
    int sum = 0;
    while (v > 0) {
      sum += v % 10;
      v /= 10;
    }
    return sum;
  }

  private static void zeroiseUtoB(int[] w) {
    for (int i = 0; i <= B; i++) {
      w[i] = 0;
    }
  }

  private static int[] digits(String sortCode, String accountNumber) {
    int[] d = new int[14];
    String all = sortCode + accountNumber;
    for (int i = 0; i < 14; i++) {
      d[i] = all.charAt(i) - '0';
    }
    return d;
  }

  private static String sortCodeOf(int[] d) {
    StringBuilder sb = new StringBuilder(6);
    for (int i = 0; i < 6; i++) {
      sb.append((char) ('0' + d[i]));
    }
    return sb.toString();
  }

  private static void setSortCode(int[] d, String sortCode) {
    for (int i = 0; i < 6; i++) {
      d[i] = sortCode.charAt(i) - '0';
    }
  }
}
