package com.khatechlabs.payeematch.testkit;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal RFC 4180 reader and writer: quoted fields, doubled quotes, one record per line.
 *
 * @author Navjyot Joshi
 */
final class Csv {

  private Csv() {}

  static List<List<String>> read(Reader reader) throws IOException {
    List<List<String>> rows = new ArrayList<>();
    List<String> row = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false;
    boolean fieldStarted = false;
    int c = reader.read();
    while (c >= 0) {
      char ch = (char) c;
      if (quoted) {
        if (ch == '"') {
          int next = reader.read();
          if (next == '"') {
            field.append('"');
          } else {
            quoted = false;
            c = next;
            continue;
          }
        } else if (ch == '\n' || ch == '\r') {
          throw new IOException("Line breaks inside quoted fields are not supported");
        } else {
          field.append(ch);
        }
      } else if (ch == '"') {
        quoted = true;
        fieldStarted = true;
      } else if (ch == ',') {
        row.add(field.toString());
        field.setLength(0);
        fieldStarted = true;
      } else if (ch == '\n' || ch == '\r') {
        if (fieldStarted || field.length() > 0 || !row.isEmpty()) {
          row.add(field.toString());
          rows.add(row);
        }
        row = new ArrayList<>();
        field.setLength(0);
        fieldStarted = false;
      } else {
        field.append(ch);
        fieldStarted = true;
      }
      c = reader.read();
    }
    if (fieldStarted || field.length() > 0 || !row.isEmpty()) {
      row.add(field.toString());
      rows.add(row);
    }
    return rows;
  }

  static void write(Writer out, List<String> row) throws IOException {
    for (int i = 0; i < row.size(); i++) {
      if (i > 0) {
        out.write(',');
      }
      out.write('"');
      out.write(row.get(i).replace("\"", "\"\""));
      out.write('"');
    }
    out.write('\n');
  }
}
