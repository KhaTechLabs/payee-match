package com.khatechlabs.payeematch.protocol.eu.eds;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Reads an EDS file in CSV: comma separated, UTF-8, a header row with the field names of EPC057-25
 * section 6.1, and quoting as in RFC 4180. A participant has one row for each address and each
 * account-holding BIC; the rows of one participant are merged. Several values in one cell are
 * separated by {@code ||}, and an option reads {@code CODE|READINESS|LEAVING}.
 *
 * <p>The columns are found by name, so their order does not matter. A file written in the order of
 * the specification reads the same.
 *
 * @author Navjyot Joshi
 */
final class EdsCsvReader {

  private static final Pattern MULTI = Pattern.compile("\\|\\|");
  private static final Pattern PART = Pattern.compile("\\|");
  private static final List<String> REQUIRED =
      List.of("participantBic", "participantName", "countryCode", "scheme", "readinessDate");

  private EdsCsvReader() {}

  static EdsRaw.File read(InputStream in) {
    List<List<String>> rows = rows(in);
    if (rows.isEmpty()) {
      throw new EdsFormatException("The CSV file is empty");
    }
    Map<String, Integer> col = new HashMap<>();
    List<String> header = rows.get(0);
    for (int i = 0; i < header.size(); i++) {
      col.put(header.get(i).strip(), i);
    }
    for (String name : REQUIRED) {
      if (!col.containsKey(name)) {
        throw new EdsFormatException("The CSV header has no column " + name);
      }
    }
    Map<String, EdsRaw.Participant> byBic = new LinkedHashMap<>();
    Map<String, EdsRaw.Participant> firstRow = new HashMap<>();
    Map<String, Map<String, List<String>>> uriBics = new HashMap<>();
    Map<String, Map<String, EdsRaw.Uri>> uriFirst = new HashMap<>();
    for (int r = 1; r < rows.size(); r++) {
      List<String> row = rows.get(r);
      String bic = cell(row, col, "participantBic");
      if (bic == null) {
        throw new EdsFormatException("CSV row " + (r + 1) + ": participantBic is missing");
      }
      EdsRaw.Participant p = participant(row, col);
      EdsRaw.Participant known = firstRow.get(bic);
      if (known == null) {
        firstRow.put(bic, p);
        byBic.put(bic, p);
        uriBics.put(bic, new LinkedHashMap<>());
        uriFirst.put(bic, new LinkedHashMap<>());
      } else if (!merge(known, p)) {
        throw new EdsFormatException(
            "CSV row " + (r + 1) + ": the rows of participant " + bic + " do not agree");
      }
      String apiUri = cell(row, col, "apiUri");
      if (apiUri != null) {
        String key = uriKey(row, col);
        EdsRaw.Uri first = uriFirst.get(bic).get(key);
        if (first == null) {
          uriFirst.get(bic).put(key, uri(row, col));
          uriBics.get(bic).put(key, new ArrayList<>());
        }
        String holder = cell(row, col, "accountHoldingBic");
        if (holder != null) {
          uriBics.get(bic).get(key).add(holder);
        }
      }
    }
    List<EdsRaw.Participant> out = new ArrayList<>();
    for (Map.Entry<String, EdsRaw.Participant> e : byBic.entrySet()) {
      EdsRaw.Participant p = e.getValue();
      Map<String, EdsRaw.Uri> uris = uriFirst.get(e.getKey());
      for (Map.Entry<String, EdsRaw.Uri> u : uris.entrySet()) {
        EdsRaw.Uri v = u.getValue();
        p.uris.add(
            new EdsRaw.Uri(
                v.environment(),
                v.operation(),
                v.apiUri(),
                v.apiVersion(),
                v.priorityNumber(),
                uriBics.get(e.getKey()).get(u.getKey()),
                v.startDateTime(),
                v.endDateTime(),
                v.note()));
      }
      out.add(p);
    }
    return new EdsRaw.File(null, out);
  }

  private static EdsRaw.Participant participant(List<String> row, Map<String, Integer> col) {
    EdsRaw.Participant p = new EdsRaw.Participant();
    p.bic = cell(row, col, "participantBic");
    p.name = cell(row, col, "participantName");
    p.countryCode = cell(row, col, "countryCode");
    p.nans.addAll(multi(cell(row, col, "nans")));
    p.operationalContacts.addAll(multi(cell(row, col, "operationalContacts")));
    String scheme = cell(row, col, "scheme");
    if (scheme != null) {
      p.schemeCodes.add(scheme);
    }
    p.roles.addAll(multi(cell(row, col, "roles")));
    for (String o : multi(cell(row, col, "options"))) {
      String[] parts = PART.split(o, -1);
      if (parts.length < 2 || parts.length > 3) {
        throw new EdsFormatException("An option is not in the form CODE|READINESS|LEAVING");
      }
      p.options.add(new EdsRaw.Option(parts[0], parts[1], parts.length == 3 ? parts[2] : null));
    }
    p.readinessDate = cell(row, col, "readinessDate");
    p.leavingDate = cell(row, col, "leavingDate");
    return p;
  }

  /**
   * Joins the participant columns of another row of the same participant into the first one. An
   * empty cell does not disagree with a filled one (the EPC example file leaves the leaving date
   * empty on some rows and fills it on others), and the filled value is kept. Two different filled
   * values do disagree.
   */
  private static boolean merge(EdsRaw.Participant k, EdsRaw.Participant p) {
    if (differ(k.name, p.name)
        || differ(k.countryCode, p.countryCode)
        || differ(k.readinessDate, p.readinessDate)
        || differ(k.leavingDate, p.leavingDate)
        || differ(k.nans, p.nans)
        || differ(k.operationalContacts, p.operationalContacts)
        || differ(k.schemeCodes, p.schemeCodes)
        || differ(k.roles, p.roles)
        || differ(k.options, p.options)) {
      return false;
    }
    k.name = k.name != null ? k.name : p.name;
    k.countryCode = k.countryCode != null ? k.countryCode : p.countryCode;
    k.readinessDate = k.readinessDate != null ? k.readinessDate : p.readinessDate;
    k.leavingDate = k.leavingDate != null ? k.leavingDate : p.leavingDate;
    fill(k.nans, p.nans);
    fill(k.operationalContacts, p.operationalContacts);
    fill(k.schemeCodes, p.schemeCodes);
    fill(k.roles, p.roles);
    fill(k.options, p.options);
    return true;
  }

  private static boolean differ(String a, String b) {
    return a != null && b != null && !a.equals(b);
  }

  private static boolean differ(List<?> a, List<?> b) {
    return !a.isEmpty() && !b.isEmpty() && !a.equals(b);
  }

  private static <T> void fill(List<T> into, List<T> from) {
    if (into.isEmpty()) {
      into.addAll(from);
    }
  }

  private static EdsRaw.Uri uri(List<String> row, Map<String, Integer> col) {
    return new EdsRaw.Uri(
        cell(row, col, "environment"),
        cell(row, col, "operation"),
        cell(row, col, "apiUri"),
        cell(row, col, "apiVersion"),
        cell(row, col, "priorityNumber"),
        List.of(),
        cell(row, col, "startDateTime"),
        cell(row, col, "endDateTime"),
        cell(row, col, "note"));
  }

  /**
   * What makes two rows the same address record: everything but the account-holding BIC and the
   * note. The note is free text (the EPC example file writes a different one on two rows of one
   * address), so it does not tell addresses apart.
   */
  private static String uriKey(List<String> row, Map<String, Integer> col) {
    StringBuilder k = new StringBuilder();
    for (String c :
        List.of(
            "environment",
            "operation",
            "apiUri",
            "apiVersion",
            "priorityNumber",
            "startDateTime",
            "endDateTime")) {
      String v = cell(row, col, c);
      k.append(v == null ? "" : v).append('\u0001');
    }
    return k.toString();
  }

  private static List<String> multi(String value) {
    if (value == null) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (String s : MULTI.split(value, -1)) {
      if (!s.isBlank()) {
        out.add(s.strip());
      }
    }
    return out;
  }

  /** The stripped cell, or {@code null} when the column is absent or the cell empty. */
  private static String cell(List<String> row, Map<String, Integer> col, String name) {
    Integer i = col.get(name);
    if (i == null || i >= row.size()) {
      return null;
    }
    String v = row.get(i).strip();
    return v.isEmpty() ? null : v;
  }

  /** RFC 4180: commas, quotes doubled inside quotes, line breaks allowed inside quotes. */
  private static List<List<String>> rows(InputStream in) {
    List<List<String>> rows = new ArrayList<>();
    try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
      List<String> row = new ArrayList<>();
      StringBuilder field = new StringBuilder();
      boolean quoted = false;
      boolean wasQuoted = false;
      boolean first = true;
      int c;
      int next = -2;
      while ((c = next != -2 ? next : reader.read()) != -1) {
        next = -2;
        if (first) {
          first = false;
          if (c == '﻿') {
            continue;
          }
        }
        if (quoted) {
          if (c == '"') {
            next = reader.read();
            if (next == '"') {
              field.append('"');
              next = -2;
            } else {
              quoted = false;
            }
          } else {
            field.append((char) c);
          }
        } else if (c == '"' && field.length() == 0 && !wasQuoted) {
          quoted = true;
          wasQuoted = true;
        } else if (c == ',') {
          row.add(field.toString());
          field.setLength(0);
          wasQuoted = false;
        } else if (c == '\n' || c == '\r') {
          if (c == '\r') {
            next = reader.read();
            if (next == '\n') {
              next = -2;
            }
          }
          row.add(field.toString());
          field.setLength(0);
          wasQuoted = false;
          if (!(row.size() == 1 && row.get(0).isEmpty())) {
            rows.add(row);
          }
          row = new ArrayList<>();
        } else {
          field.append((char) c);
        }
      }
      if (quoted) {
        throw new EdsFormatException("The CSV file ends inside a quoted value");
      }
      if (field.length() > 0 || !row.isEmpty()) {
        row.add(field.toString());
        rows.add(row);
      }
    } catch (IOException e) {
      throw new EdsFormatException("The file could not be read", e);
    }
    return rows;
  }
}
