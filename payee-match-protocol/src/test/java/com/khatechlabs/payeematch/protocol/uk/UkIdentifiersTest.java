package com.khatechlabs.payeematch.protocol.uk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khatechlabs.payeematch.protocol.uk.UkAccountNumbers.LongNumberRule;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Sort codes, account numbers and secondary references.
 *
 * @author Navjyot Joshi
 */
class UkIdentifiersTest {

  @Test
  void sortCodeAcceptsCommonForms() {
    for (String s : new String[] {"123456", "12-34-56", "12 34 56", " 12-34-56 "}) {
      assertEquals("123456", SortCode.parse(s).digits(), s);
    }
    assertEquals("12-34-56", SortCode.parse("123456").toString());
  }

  @Test
  void sortCodeRejectsAnythingElse() {
    for (String s : new String[] {"12345", "1234567", "12-3456", "12-34 56", "12a456", ""}) {
      assertThrows(IllegalArgumentException.class, () -> SortCode.parse(s), s);
    }
    assertThrows(IllegalArgumentException.class, () -> SortCode.parse(null));
  }

  @Test
  void accountNumberMustBeEightDigits() {
    assertEquals("12345678", UkAccount.of("123456", "12345678").accountNumber());
    for (String a : new String[] {"1234567", "123456789", "1234567a", "1234 5678"}) {
      assertThrows(IllegalArgumentException.class, () -> UkAccount.of("123456", a), a);
    }
  }

  @Test
  void secondaryReferenceIsTrimmedAndBounded() {
    SortCode sc = SortCode.parse("123456");
    assertEquals(
        Optional.of("ROLL 123/45"),
        new UkAccount(sc, "12345678", Optional.of("  ROLL 123/45 ")).secondaryReference());
    assertEquals(
        Optional.empty(), new UkAccount(sc, "12345678", Optional.of("   ")).secondaryReference());
    assertThrows(
        IllegalArgumentException.class,
        () -> new UkAccount(sc, "12345678", Optional.of("x".repeat(19))));
    assertThrows(
        IllegalArgumentException.class,
        () -> new UkAccount(sc, "12345678", Optional.of("ROLL\n1")));
  }

  @Test
  void shortAccountNumbersArePadded() {
    assertEquals("00123456", UkAccountNumbers.standardise("123456", null));
    assertEquals("01234567", UkAccountNumbers.standardise("123-4567", null));
    assertEquals("12345678", UkAccountNumbers.standardise("1234 5678", null));
  }

  @Test
  void longAccountNumbersNeedTheInstitutionsRule() {
    assertThrows(
        IllegalArgumentException.class, () -> UkAccountNumbers.standardise("1234567890", null));
    assertEquals(
        "12345678", UkAccountNumbers.standardise("1234567890", LongNumberRule.FIRST_EIGHT));
    assertEquals(
        "23456789", UkAccountNumbers.standardise("01-23456789", LongNumberRule.LAST_EIGHT));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            UkAccountNumbers.standardise(
                "123456789", LongNumberRule.MOVE_FIRST_DIGIT_TO_SORT_CODE));
  }

  @Test
  void nineDigitNumberCanMoveItsFirstDigitIntoTheSortCode() {
    UkAccountNumbers.Standardised s =
        UkAccountNumbers.standardiseWithSortCode(
            SortCode.parse("12-34-50"), "123456789", LongNumberRule.MOVE_FIRST_DIGIT_TO_SORT_CODE);
    assertEquals("123451", s.sortCode().digits());
    assertEquals("23456789", s.accountNumber());
  }

  @Test
  void otherLengthsAndCharactersAreRejected() {
    for (String a : new String[] {"12345", "12345678901", "1234567x", ""}) {
      assertThrows(
          IllegalArgumentException.class,
          () -> UkAccountNumbers.standardise(a, LongNumberRule.FIRST_EIGHT),
          a);
    }
  }
}
