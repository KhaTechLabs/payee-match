package com.khatechlabs.payeematch.protocol.eu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * IBAN, BIC and LEI checks, the timestamp format and the basic character set.
 *
 * @author Navjyot Joshi
 */
class IdentifiersTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "DE89370400440532013000",
        "GB82WEST12345698765432",
        "FR1420041010050500013M02606",
        "NL91ABNA0417164300",
        "BE68539007547034",
        "NO9386011117947",
        "MT84MALT011000012345MTLCAST001S"
      })
  void acceptsValidIbans(String value) {
    Iban iban = new Iban(value);
    assertEquals(value.substring(0, 2), iban.country());
    assertEquals(value.substring(4), iban.bban());
  }

  @Test
  void readsPrintedIbansAndNeverShowsThemWhole() {
    Iban iban = Iban.parse("de89 3704 0044 0532 0130 00");
    assertEquals("DE89370400440532013000", iban.value());
    assertEquals("DE89 3704 0044 0532 0130 00", iban.printed());
    assertEquals("DE89**************3000", iban.masked());
    assertEquals(iban.masked(), iban.toString());
  }

  @ParameterizedTest
  @CsvSource({
    "DE88370400440532013000, wrong check digits",
    "DE8937040044053201300, wrong length for its country",
    "ZZ89370400440532013000, unknown country",
    "D189370400440532013000, wrong characters",
    "DE89-370400440532013000, wrong characters",
    "DE8, too short"
  })
  void rejectsInvalidIbansWithoutRepeatingThem(String value, String problem) {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> new Iban(value));
    assertEquals("Invalid IBAN: " + problem, e.getMessage());
    assertTrue(Iban.tryParse(value).isEmpty());
  }

  @Test
  void bicsOfEightAndElevenCharactersNameTheSameBranch() {
    Bic eight = Bic.parse("deutdeff");
    Bic eleven = new Bic("DEUTDEFFXXX");
    assertTrue(eight.sameAs(eleven));
    assertEquals("DE", eight.country());
    assertFalse(eight.sameAs(new Bic("DEUTDEFF500")));
    for (String bad : new String[] {"DEUT1EFF", "DEUTDEF", "DEUTDEFFXX", "DEUTDEFF-XX", ""}) {
      assertTrue(Bic.tryParse(bad).isEmpty(), bad);
    }
  }

  @Test
  void leiCheckDigitsAreVerified() {
    String base = "529900ABCDEFGHIJKL";
    int check = 98 - Iban.mod97(base + "00");
    String lei = base + String.format(java.util.Locale.ROOT, "%02d", check);
    assertTrue(Lei.isValid(lei));
    assertTrue(Lei.isValid(lei.toLowerCase(java.util.Locale.ROOT)));
    String wrong = base + String.format(java.util.Locale.ROOT, "%02d", (check + 1) % 100);
    assertFalse(Lei.isValid(wrong));
    assertFalse(Lei.isValid(base));
    assertFalse(Lei.isValid(base + "AB"));
  }

  @ParameterizedTest
  @CsvSource({
    "2025-07-10T14:36:25.465Z, 2025-07-10T14:36:25.465Z",
    "2025-07-10T14:36:25.460Z, 2025-07-10T14:36:25.46Z",
    "2025-07-10T14:36:25.400Z, 2025-07-10T14:36:25.4Z",
    "2025-07-10T14:36:25.000Z, 2025-07-10T14:36:25Z",
    "2025-07-10T14:36:25.000999Z, 2025-07-10T14:36:25Z"
  })
  void timestampsHaveNoTrailingZeros(String instant, String expected) {
    assertEquals(expected, VopTimestamp.format(Instant.parse(instant)));
    assertEquals(
        Instant.parse(instant).truncatedTo(java.time.temporal.ChronoUnit.MILLIS),
        VopTimestamp.parse(expected).toInstant());
  }

  @Test
  void readsOffsetsAndRejectsTheExamplesTheSpecificationCallsInvalid() {
    assertEquals(
        OffsetDateTime.parse("2025-07-10T16:36:25.123+02:00"),
        VopTimestamp.parse("2025-07-10T16:36:25.123+02:00"));
    assertEquals(
        OffsetDateTime.parse("2025-07-10T16:36:25.123+02:00"),
        VopTimestamp.parse("2025-07-10T16:36:25.123+02"));
    for (String bad :
        new String[] {
          "2025-07-10T14:36:25.460Z",
          "2025-07-10T14:36:25.400Z",
          "2025-07-10T14:36:25.000Z",
          "2025-07-10T14:36:25.465",
          "2025-07-10 14:36:25Z",
          "2025-13-10T14:36:25Z"
        }) {
      VopException e = assertThrows(VopException.class, () -> VopTimestamp.parse(bad), bad);
      assertEquals(VopErrorCode.TIMESTAMP_INVALID, e.code());
    }
    assertThrows(VopException.class, () -> VopTimestamp.parse(null));
  }

  @Test
  void requestTimestampMustLieInTheWindow() {
    Instant now = Instant.parse("2026-12-16T10:00:00Z");
    Duration age = Duration.ofMinutes(5);
    Duration ahead = Duration.ofSeconds(30);
    VopTimestamp.check("2026-12-16T09:58:00Z", now, age, ahead);
    VopTimestamp.check("2026-12-16T10:00:20Z", now, age, ahead);
    VopException old =
        assertThrows(
            VopException.class, () -> VopTimestamp.check("2026-12-15T10:00:00Z", now, age, ahead));
    assertEquals("Timestamp is too old", old.detail());
    VopException future =
        assertThrows(
            VopException.class, () -> VopTimestamp.check("2026-12-16T10:01:00Z", now, age, ahead));
    assertEquals("Timestamp is in the future", future.detail());
  }

  @Test
  void namesAreConvertedToTheBasicCharacterSet() {
    assertEquals("Muller + Sohne GmbH", SepaCharacters.toBasic("Müller & Söhne GmbH", 140));
    assertEquals("Orsted A/S", SepaCharacters.toBasic("Ørsted A/S", 140));
    assertEquals("Strase", SepaCharacters.toBasic("Straße", 140)); // EPC217-08 gives ß as s
    assertEquals("Lodz", SepaCharacters.toBasic("Łódź", 140));
    assertEquals("O'Brien-Smith", SepaCharacters.toBasic("O’Brien–Smith", 140));
    assertEquals("Smith .Bob.", SepaCharacters.toBasic("Smith \"Bob\"", 140));
    assertEquals("Eleni Papa", SepaCharacters.toBasic("Ελένη Παπά", 140));
    assertEquals("IVAN PETROV", SepaCharacters.toBasic("ИВАН ПЕТРОВ", 140));
    assertEquals("Ab", SepaCharacters.toBasic("Ab cd", 3));
    assertEquals("...", SepaCharacters.toBasic("\"*\"", 140));
    assertTrue(SepaCharacters.isBasic("Dupont (Jean) / 2, O'Neil + Co. - ok?:"));
    assertFalse(SepaCharacters.isBasic("Müller"));
    assertFalse(SepaCharacters.isBasic("A & B"));
  }

  @Test
  void identificationCodesAreComparedAfterCleanUp() {
    PartyIdentifier vat = PartyIdentifier.code("TXID", "DE 123.456.789");
    assertTrue(vat.sameCodeAs(PartyIdentifier.code("txid", "de123456789")));
    assertFalse(vat.sameCodeAs(PartyIdentifier.code("TXID", "DE123456788")));
    assertFalse(vat.sameCodeAs(PartyIdentifier.proprietary("VAT", "DE123456789")));
    assertFalse(vat.toString().contains("123"));
  }
}
