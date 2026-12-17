package com.khatechlabs.payeematch.protocol.eu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Checks the converter against every row of the EPC217-08 SEPA Conversion Table, which the resource
 * {@code sepa-conversion-table.tsv} carries, and the JSON conversions of API specification 3.1.
 *
 * @author Navjyot Joshi
 */
class SepaConversionTableTest {

  @Test
  void everyRowOfTheTableIsConvertedAsTheTableSays() throws Exception {
    List<String> wrong = new ArrayList<>();
    int rows = 0;
    try (var in =
            com.khatechlabs.payeematch.core.SepaConversionTable.class.getResourceAsStream(
                "sepa-conversion-table.tsv");
        var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.isEmpty() || line.startsWith("#")) {
          continue;
        }
        String[] parts = line.split("\t", -1);
        int cp = Integer.parseInt(parts[0], 16);
        StringBuilder expected = new StringBuilder();
        for (String code : parts[1].split(" ", -1)) {
          expected.appendCodePoint(Integer.parseInt(code, 16));
        }
        String got = SepaCharacters.toBasic(new String(Character.toChars(cp)), 140);
        rows++;
        if (!got.equals(expected.toString().strip())) {
          wrong.add(String.format("U+%04X expected '%s' got '%s'", cp, expected, got));
        }
      }
    }
    assertTrue(rows > 1000);
    assertEquals(List.of(), wrong);
  }

  @Test
  void everyReplacementIsInTheBasicSet() {
    for (int cp = 0x20; cp < 0x3000; cp++) {
      String out = SepaCharacters.toBasic(new String(Character.toChars(cp)), 140);
      assertTrue(SepaCharacters.isBasic(out), String.format("U+%04X", cp));
    }
  }

  @Test
  void theCharactersJsonAddsAreConverted() {
    assertEquals("A.B.C.D.E", SepaCharacters.toBasic("A\"B<C>D@E", 140));
    assertEquals("Smith + Sons", SepaCharacters.toBasic("Smith & Sons", 140));
    assertEquals("a-b", SepaCharacters.toBasic("a_b", 140));
  }

  @Test
  void aNameIsConvertedWholeAndCutToTheLength() {
    assertEquals("Hans Weis", SepaCharacters.toBasic("Hans Weiß", 140));
    assertEquals("Zoe Al", SepaCharacters.toBasic("  Zoë   Ål  ", 140));
    assertEquals("Abc", SepaCharacters.toBasic("Abcdef", 3));
  }
}
