package com.khatechlabs.payeematch.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The EPC217-08 SEPA Conversion Table: what each character becomes when a name is written in the
 * basic Latin set. Only characters that change are listed. The name matcher uses it to accept a
 * name converted with the table (Weiß written as Weis) as the same as the original.
 *
 * @author Navjyot Joshi
 */
public final class SepaConversionTable {

  private static final Map<Integer, String> TABLE = load();

  private SepaConversionTable() {}

  /** What the table makes of this character, or null if it does not list it or keeps it. */
  public static String replacement(int codePoint) {
    return TABLE.get(codePoint);
  }

  /** Whether the table lists the character. */
  public static boolean contains(int codePoint) {
    return TABLE.containsKey(codePoint);
  }

  private static Map<Integer, String> load() {
    Map<Integer, String> table = new HashMap<>();
    try (InputStream in =
        SepaConversionTable.class.getResourceAsStream("sepa-conversion-table.tsv")) {
      if (in == null) {
        throw new IllegalStateException("sepa-conversion-table.tsv is missing");
      }
      BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.isEmpty() || line.charAt(0) == '#') {
          continue;
        }
        int tab = line.indexOf('\t');
        StringBuilder replacement = new StringBuilder();
        for (String code : line.substring(tab + 1).split(" ", -1)) {
          replacement.appendCodePoint(Integer.parseInt(code, 16));
        }
        table.put(Integer.parseInt(line.substring(0, tab), 16), replacement.toString());
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return Map.copyOf(table);
  }
}
