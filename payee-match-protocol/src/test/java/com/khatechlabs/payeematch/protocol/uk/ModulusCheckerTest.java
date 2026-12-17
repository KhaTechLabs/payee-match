package com.khatechlabs.payeematch.protocol.uk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.StringReader;
import org.junit.jupiter.api.Test;

/**
 * Exercises every check method and exception with a small weight table written for these tests. The
 * rows use made-up sort codes (99xxxx) and simple weights, so each expected result can be worked
 * out by hand; none of Vocalink's data is used. {@link ModulusSpecTest} runs Vocalink's own test
 * cases against the real files when they are supplied.
 *
 * @author Navjyot Joshi
 */
class ModulusCheckerTest {

  private static final String WEIGHTS =
      String.join(
          "\n",
          // Sum of the account digits must be a multiple of 10.
          "990001 990001 MOD10    0   0   0   0   0   0   1   1   1   1   1   1   1   1",
          // Two checks, both needed: digit sum multiple of 10, and h = 0.
          "990002 990002 MOD10    0   0   0   0   0   0   1   1   1   1   1   1   1   1",
          "990002 990002 MOD11    0   0   0   0   0   0   0   0   0   0   0   0   0   1",
          // Exceptions 12 and 13: either check is enough.
          "990003 990003 MOD11    0   0   0   0   0   0   0   0   0   0   0   0   0   1  12",
          "990003 990003 MOD10    0   0   0   0   0   0   1   1   1   1   1   1   1   1  13",
          // Exception 6: foreign currency accounts cannot be checked.
          "990004 990004 MOD10    0   0   0   0   0   0   1   1   1   1   1   1   1   1   6",
          // Exception 1: 27 is added to the double alternate total, so h must be 3.
          "990005 990005 DBLAL    0   0   0   0   0   0   0   0   0   0   0   0   0   1   1",
          // Exception 4: the remainder (here a) must equal gh.
          "990006 990006 MOD11    0   0   0   0   0   0   1   0   0   0   0   0   0   0   4",
          // Exception 5: substituted sort code; check digit g.
          "990007 990007 MOD11    0   0   0   0   0   1   0   0   0   0   0   0   0   0   5",
          // Exceptions 2 and 9: second check with sort code 309634, total u + g.
          "990010 990010 MOD11    0   0   0   0   0   0   0   0   0   0   0   0   0   1   2",
          "990010 990010 MOD11    1   0   0   0   0   0   0   0   0   0   0   0   1   0   9",
          // Exception 7: g = 9 clears the weights from u to b.
          "990011 990011 MOD10    1   0   0   0   0   0   0   0   0   0   0   0   0   0   7",
          // Exceptions 10 and 11: ab = 09 or 99 with g = 9 clears u to b; either check is enough.
          "990012 990012 MOD11    1   0   0   0   0   0   0   0   0   0   0   0   0   0  10",
          "990012 990012 MOD11    0   0   0   0   0   0   0   0   0   0   0   0   0   1  11",
          // Exception 3: no double alternate check when c is 6 or 9.
          "990013 990013 MOD10    0   0   0   0   0   0   1   1   1   1   1   1   1   1",
          "990013 990013 DBLAL    0   0   0   0   0   0   0   0   0   0   0   0   0   1   3",
          // Exception 8: sort code 090126 is used, so u = 0.
          "990014 990014 MOD10    1   0   0   0   0   0   0   0   0   0   0   0   0   0   8",
          // Negative weight: g - h must be a multiple of 11.
          "990015 990015 MOD11    0   0   0   0   0   0   0   0   0   0   0   0   1  -1",
          // Worked examples from the public specification's text.
          "499273 499273 DBLAL    2   1   2   1   2   1   2   1   2   1   2   1   2   1",
          "000000 000000 MOD11    0   0   0   0   0   0   7   5   8   3   4   6   2   1",
          "180002 180002 MOD11    0   0   0   0   0   0   8   7   6   5   4   3   2   1  14");

  private static final String SUBSTITUTIONS = "990007 990009\n";

  private static ModulusChecker checker() throws IOException {
    return ModulusChecker.read(new StringReader(WEIGHTS), new StringReader(SUBSTITUTIONS));
  }

  private static void expect(ModulusResult expected, String sortCode, String account)
      throws IOException {
    assertEquals(
        expected, checker().check(SortCode.parse(sortCode), account), sortCode + " " + account);
  }

  @Test
  void singleCheck() throws IOException {
    expect(ModulusResult.VALID, "990001", "12345609");
    expect(ModulusResult.INVALID, "990001", "12345608");
  }

  @Test
  void twoChecksMustBothPassByDefault() throws IOException {
    expect(ModulusResult.VALID, "990002", "19000000");
    expect(ModulusResult.INVALID, "990002", "10000009");
  }

  @Test
  void eitherCheckIsEnoughForExceptions12And13() throws IOException {
    expect(ModulusResult.VALID, "990003", "00000000");
    expect(ModulusResult.VALID, "990003", "10000009");
    expect(ModulusResult.INVALID, "990003", "10000008");
  }

  @Test
  void foreignCurrencyAccountsAreNotCheckable() throws IOException {
    expect(ModulusResult.NOT_CHECKABLE, "990004", "40000011");
    expect(ModulusResult.INVALID, "990004", "30000011");
  }

  @Test
  void exception1Adds27() throws IOException {
    expect(ModulusResult.VALID, "990005", "00000003");
    expect(ModulusResult.INVALID, "990005", "00000000");
  }

  @Test
  void exception4ComparesRemainderWithLastTwoDigits() throws IOException {
    expect(ModulusResult.VALID, "990006", "50000005");
    expect(ModulusResult.INVALID, "990006", "50000006");
  }

  @Test
  void exception5SubstitutesSortCodeAndUsesCheckDigit() throws IOException {
    // Substituted sort code ends in 9: remainder 9, so g must be 11 - 9 = 2.
    expect(ModulusResult.VALID, "990007", "00000020");
    // Without the substitution g would have to be 4.
    expect(ModulusResult.INVALID, "990007", "00000040");
  }

  @Test
  void exceptions2And9RetryWithTheEuroSortCode() throws IOException {
    expect(ModulusResult.VALID, "990010", "00000080");
    // First check fails; second passes only with sort code 309634 (3 + 8 = 11).
    expect(ModulusResult.VALID, "990010", "00000081");
    expect(ModulusResult.INVALID, "990010", "00000071");
  }

  @Test
  void exception7ClearsWeightsWhenGIs9() throws IOException {
    expect(ModulusResult.VALID, "990011", "00000090");
    expect(ModulusResult.INVALID, "990011", "00000080");
  }

  @Test
  void exceptions10And11() throws IOException {
    expect(ModulusResult.VALID, "990012", "09000090");
    expect(ModulusResult.VALID, "990012", "99000090");
    expect(ModulusResult.VALID, "990012", "12000090");
    expect(ModulusResult.INVALID, "990012", "12000091");
  }

  @Test
  void exception3SkipsDoubleAlternateWhenCIs6Or9() throws IOException {
    expect(ModulusResult.VALID, "990013", "00600004");
    expect(ModulusResult.VALID, "990013", "00900001");
    expect(ModulusResult.INVALID, "990013", "00500005");
  }

  @Test
  void exception8UsesSortCode090126() throws IOException {
    expect(ModulusResult.VALID, "990014", "12345678");
  }

  @Test
  void negativeWeights() throws IOException {
    expect(ModulusResult.VALID, "990015", "00000055");
    expect(ModulusResult.INVALID, "990015", "00000056");
  }

  @Test
  void workedExamplesFromTheSpecification() throws IOException {
    expect(ModulusResult.VALID, "499273", "12345678");
    expect(ModulusResult.VALID, "000000", "58177632");
    expect(ModulusResult.VALID, "180002", "98093517");
    // Exception 14: fails the first check, passes after dropping the last digit.
    expect(ModulusResult.VALID, "180002", "00000190");
    expect(ModulusResult.INVALID, "180002", "00000193");
  }

  @Test
  void sortCodeWithoutRuleIsNotCheckable() throws IOException {
    expect(ModulusResult.NOT_CHECKABLE, "990099", "12345678");
  }

  @Test
  void malformedInputIsRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () -> ModulusChecker.read(new StringReader("990001 MOD10 1 2"), new StringReader("")));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ModulusChecker.read(
                new StringReader("990001 990001 MOD12 0 0 0 0 0 0 1 1 1 1 1 1 1 1"),
                new StringReader("")));
    assertThrows(
        IllegalArgumentException.class,
        () -> ModulusChecker.read(new StringReader(""), new StringReader("99000 990001")));
    assertThrows(
        IllegalArgumentException.class, () -> checker().check(SortCode.parse("990001"), "1234567"));
  }
}
