package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dataset stored as CSV with the header {@code
 * id,submitted,registered,type,country,expectation,category,origin,source}. {@code type} is
 * PERSONAL, BUSINESS or UNKNOWN; {@code expectation} is an {@link Expectation} name. Columns {@code
 * id}, {@code category}, {@code origin} and {@code source} may be empty; {@code type} defaults to
 * UNKNOWN and {@code country} to GB.
 *
 * @author Navjyot Joshi
 */
public final class CsvPairDataset implements PairDataset {

  static final List<String> HEADER =
      List.of(
          "id",
          "submitted",
          "registered",
          "type",
          "country",
          "expectation",
          "category",
          "origin",
          "source");

  private final String name;
  private final String provenance;
  private final List<LabeledPair> pairs;

  private CsvPairDataset(String name, String provenance, List<LabeledPair> pairs) {
    this.name = name;
    this.provenance = provenance;
    this.pairs = List.copyOf(pairs);
  }

  /** Reads a dataset from a file. */
  public static CsvPairDataset fromFile(Path file, String provenance) {
    try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
      String fileName = file.getFileName().toString();
      return fromReader(fileName, provenance, reader);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Reads a dataset from any reader. */
  public static CsvPairDataset fromReader(String name, String provenance, Reader reader)
      throws IOException {
    List<List<String>> rows = Csv.read(reader);
    if (rows.isEmpty()) {
      throw new IllegalArgumentException("Empty dataset");
    }
    List<String> header = new ArrayList<>();
    for (String h : rows.get(0)) {
      header.add(h.strip().toLowerCase(Locale.ROOT));
    }
    int submittedCol = require(header, "submitted");
    int registeredCol = require(header, "registered");
    int expectationCol = require(header, "expectation");
    List<LabeledPair> pairs = new ArrayList<>();
    for (int i = 1; i < rows.size(); i++) {
      List<String> row = rows.get(i);
      String type = cell(row, header.indexOf("type"));
      String country = cell(row, header.indexOf("country"));
      String id = cell(row, header.indexOf("id"));
      pairs.add(
          new LabeledPair(
              id.isEmpty() ? String.valueOf(i) : id,
              cell(row, submittedCol),
              cell(row, registeredCol),
              type.isBlank() ? AccountType.UNKNOWN : AccountType.valueOf(type.strip()),
              country.isBlank() ? "GB" : country.strip(),
              Expectation.valueOf(cell(row, expectationCol).strip()),
              cell(row, header.indexOf("category")),
              cell(row, header.indexOf("origin")),
              cell(row, header.indexOf("source"))));
    }
    return new CsvPairDataset(name, provenance, pairs);
  }

  /** Writes any dataset in this format. */
  public static void write(PairDataset dataset, Path file) {
    try {
      Path parent = file.toAbsolutePath().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
        Csv.write(out, HEADER);
        for (LabeledPair p : dataset.pairs()) {
          Csv.write(
              out,
              List.of(
                  p.id(),
                  p.submitted(),
                  p.registered(),
                  p.type().name(),
                  p.country(),
                  p.expectation().name(),
                  p.category(),
                  p.origin(),
                  p.source()));
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public String name() {
    return name;
  }

  @Override
  public String provenance() {
    return provenance;
  }

  @Override
  public List<LabeledPair> pairs() {
    return pairs;
  }

  private static int require(List<String> header, String column) {
    int idx = header.indexOf(column);
    if (idx < 0) {
      throw new IllegalArgumentException("Missing required column: " + column);
    }
    return idx;
  }

  private static String cell(List<String> row, int idx) {
    return idx < 0 || idx >= row.size() ? "" : row.get(idx);
  }
}
