package com.khatechlabs.payeematch.testkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Draws a reproducible sample of company names from the Companies House "Free Company Data Product"
 * snapshot, for {@link CompanyNameDataset}.
 *
 * <pre>
 * java -cp "$CP" com.khatechlabs.payeematch.testkit.CompanyNamesSampler \
 *     BasicCompanyDataAsOneFile-2026-12-16.zip company-names.txt 10000
 * </pre>
 *
 * <p>The input is the snapshot ZIP (or the CSV inside it) from {@code
 * https://download.companieshouse.gov.uk/en_output.html}. The sample keeps the companies whose
 * company number has the smallest SHA-256 hash, so the same snapshot always gives the same sample,
 * and a later snapshot gives nearly the same one: a company stays in it for as long as it is on the
 * register. Only names in basic Latin letters, digits, spaces and common punctuation are kept, up
 * to 140 characters.
 *
 * <p>The output has one name per line, after {@code #} comment lines that record the snapshot, the
 * date it was drawn and the source. Companies House places no rules on how register information is
 * used and asks to be credited as the source. The project does not commit the sample: draw it
 * yourself and keep it outside the repository, or decide for your own repository whether to keep
 * it.
 *
 * @author Navjyot Joshi
 */
public final class CompanyNamesSampler {

  private record Entry(String name, String number, long rank) {}

  private CompanyNamesSampler() {}

  /** Entry point: {@code INPUT OUTPUT [COUNT]}; COUNT defaults to 10000. */
  public static void main(String[] args) throws IOException {
    if (args.length < 2) {
      System.err.println("Usage: CompanyNamesSampler INPUT.zip|INPUT.csv OUTPUT.txt [COUNT]");
      System.exit(2);
    }
    Path input = Path.of(args[0]);
    Path output = Path.of(args[1]);
    int count = args.length > 2 ? Integer.parseInt(args[2]) : 10_000;
    List<String> names;
    try (InputStream in = open(input)) {
      names = sample(in, count);
    }
    try (Writer w = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
      w.write("# Company names sampled from the Companies House Free Company Data Product\n");
      w.write("# Source: Companies House, " + input.getFileName() + "\n");
      w.write("# Sample: " + names.size() + " names, lowest SHA-256 of company number\n");
      w.write("# Companies House is the source of this information. Not for committing.\n");
      for (String n : names) {
        w.write(n);
        w.write('\n');
      }
    }
    System.out.println("Wrote " + names.size() + " names to " + output);
  }

  /**
   * Reads the snapshot CSV from {@code in} and returns {@code count} names in ascending rank order.
   */
  static List<String> sample(InputStream in, int count) throws IOException {
    PriorityQueue<Entry> keep =
        new PriorityQueue<>(Comparator.comparingLong(Entry::rank).reversed());
    MessageDigest sha;
    try {
      sha = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    String line = reader.readLine(); // header
    while ((line = reader.readLine()) != null) {
      String[] first = firstTwoFields(line);
      if (first == null) {
        continue;
      }
      String name = first[0].strip();
      String number = first[1].strip();
      if (number.isEmpty() || !usable(name)) {
        continue;
      }
      byte[] h = sha.digest(number.getBytes(StandardCharsets.US_ASCII));
      long rank = 0;
      for (int i = 0; i < 8; i++) {
        rank = (rank << 8) | (h[i] & 0xff);
      }
      rank >>>= 1; // non-negative
      if (keep.size() < count) {
        keep.add(new Entry(name, number, rank));
      } else if (rank < keep.peek().rank()) {
        keep.poll();
        keep.add(new Entry(name, number, rank));
      }
    }
    List<Entry> sorted = new ArrayList<>(keep);
    sorted.sort(Comparator.comparingLong(Entry::rank));
    List<String> out = new ArrayList<>(sorted.size());
    for (Entry e : sorted) {
      out.add(e.name());
    }
    return out;
  }

  /** Whether a name suits the UK (Latin-script) engine. */
  static boolean usable(String name) {
    if (name.isEmpty() || name.length() > 140) {
      return false;
    }
    boolean letter = false;
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
        letter = true;
      } else if (!((c >= '0' && c <= '9') || " &'.,-()/!+@".indexOf(c) >= 0)) {
        return false;
      }
    }
    return letter;
  }

  /** The first two fields of a CSV line, honouring double quotes; null if malformed. */
  static String[] firstTwoFields(String line) {
    String[] out = new String[2];
    int pos = 0;
    for (int f = 0; f < 2; f++) {
      if (pos > line.length()) {
        return null;
      }
      StringBuilder sb = new StringBuilder();
      if (pos < line.length() && line.charAt(pos) == '"') {
        pos++;
        while (true) {
          if (pos >= line.length()) {
            return null;
          }
          char c = line.charAt(pos++);
          if (c == '"') {
            if (pos < line.length() && line.charAt(pos) == '"') {
              sb.append('"');
              pos++;
            } else {
              break;
            }
          } else {
            sb.append(c);
          }
        }
        if (pos < line.length() && line.charAt(pos) != ',') {
          return null;
        }
        pos++;
      } else {
        int comma = line.indexOf(',', pos);
        int end = comma < 0 ? line.length() : comma;
        sb.append(line, pos, end);
        pos = end + 1;
      }
      out[f] = sb.toString();
    }
    return out;
  }

  private static InputStream open(Path input) throws IOException {
    InputStream raw = Files.newInputStream(input);
    if (!input.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
      return raw;
    }
    ZipInputStream zip = new ZipInputStream(raw);
    ZipEntry entry;
    while ((entry = zip.getNextEntry()) != null) {
      if (entry.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
        return zip;
      }
    }
    zip.close();
    throw new IOException("No CSV file in " + input.getFileName());
  }
}
