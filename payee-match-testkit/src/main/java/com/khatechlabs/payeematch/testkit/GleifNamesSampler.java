package com.khatechlabs.payeematch.testkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Draws a sample of EU and EEA legal-entity names from the GLEIF LEI golden copy, for {@link
 * GleifNameDataset}. GLEIF publishes the data under CC0 1.0.
 *
 * <pre>
 * java -cp ... com.khatechlabs.payeematch.testkit.GleifNamesSampler GOLDEN_COPY.csv.zip OUT.tsv [PER_COUNTRY]
 * </pre>
 *
 * <p>Only active entities of category {@code GENERAL} are kept: funds, branches and sole
 * proprietors (whose legal name is a person's name) are left out. Two samples are drawn per
 * country, each the {@code PER_COUNTRY} entities with the lowest hash of their LEI, so the same
 * file gives the same sample on every run:
 *
 * <ul>
 *   <li>names written in Latin letters;
 *   <li>names written in another script (Greek, Cyrillic) that carry an ASCII transliteration in
 *       the record, with its type ({@code PREFERRED_ASCII_TRANSLITERATED_LEGAL_NAME} from the
 *       entity, {@code AUTO_ASCII_TRANSLITERATED_LEGAL_NAME} made by GLEIF).
 * </ul>
 *
 * <p>The output is UTF-8, tab-separated: {@code country, name, transliteration, type}. The LEIs are
 * not written.
 *
 * @author Navjyot Joshi
 */
public final class GleifNamesSampler {

  /** EU and EEA countries. */
  static final Set<String> COUNTRIES =
      Set.of(
          "AT", "BE", "BG", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GR", "HR", "HU", "IE",
          "IT", "LT", "LU", "LV", "MT", "NL", "PL", "PT", "RO", "SE", "SI", "SK", "IS", "LI", "NO");

  private GleifNamesSampler() {}

  /** One sampled entity. */
  record Entry(String country, String name, String transliteration, String type) {}

  /** Runs the sampler; see the class description. */
  public static void main(String[] args) throws IOException {
    if (args.length < 2) {
      System.err.println("Usage: GleifNamesSampler GOLDEN_COPY.csv.zip OUT.tsv [PER_COUNTRY]");
      System.exit(2);
      return;
    }
    int perCountry = args.length > 2 ? Integer.parseInt(args[2]) : 2_000;
    List<Entry> sample;
    try (InputStream in = Files.newInputStream(Path.of(args[0]));
        ZipInputStream zip = new ZipInputStream(in)) {
      ZipEntry entry = zip.getNextEntry();
      if (entry == null) {
        throw new IOException("empty zip");
      }
      sample =
          sample(new InputStreamReader(zip, StandardCharsets.UTF_8), perCountry, perCountry / 2);
    }
    try (Writer w = Files.newBufferedWriter(Path.of(args[1]), StandardCharsets.UTF_8)) {
      w.write(
          "# GLEIF LEI golden copy "
              + Path.of(args[0]).getFileName()
              + " (CC0 1.0). Active GENERAL entities with a legal address in the EU or EEA.\n");
      w.write("# country\tname\ttransliteration\ttype\n");
      for (Entry e : sample) {
        w.write(
            e.country() + "\t" + e.name() + "\t" + e.transliteration() + "\t" + e.type() + "\n");
      }
    }
    System.out.println("Wrote " + sample.size() + " names to " + args[1]);
  }

  /**
   * Reads golden-copy CSV and keeps up to {@code latin} Latin-script names and {@code other}
   * transliterated other-script names per country, sorted by country.
   */
  static List<Entry> sample(Reader csv, int latin, int other) throws IOException {
    CsvRecords records = new CsvRecords(csv);
    List<String> header = records.next();
    if (header == null) {
      throw new IOException("no header");
    }
    int lei = header.indexOf("LEI");
    int name = header.indexOf("Entity.LegalName");
    int country = header.indexOf("Entity.LegalAddress.Country");
    int category = header.indexOf("Entity.EntityCategory");
    int status = header.indexOf("Entity.EntityStatus");
    List<int[]> translit = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      String base = "Entity.TransliteratedOtherEntityNames.TransliteratedOtherEntityName." + i;
      translit.add(new int[] {header.indexOf(base), header.indexOf(base + ".type")});
    }
    if (lei < 0 || name < 0 || country < 0 || category < 0 || status < 0) {
      throw new IOException("not a GLEIF golden copy: columns missing");
    }
    Map<String, PriorityQueue<Ranked>> latinByCountry = new TreeMap<>();
    Map<String, PriorityQueue<Ranked>> otherByCountry = new TreeMap<>();
    for (List<String> f = records.next(); f != null; f = records.next()) {
      if (f.size() < header.size()) {
        continue;
      }
      String c = f.get(country);
      if (!COUNTRIES.contains(c)
          || !"ACTIVE".equals(f.get(status))
          || !"GENERAL".equals(f.get(category))) {
        continue;
      }
      String n = clean(f.get(name));
      if (n == null) {
        continue;
      }
      long rank = rank(f.get(lei));
      if (isLatin(n)) {
        keep(latinByCountry, c, new Ranked(rank, new Entry(c, n, "", "")), latin);
        continue;
      }
      for (int[] t : translit) {
        String type = t[1] < 0 ? "" : f.get(t[1]);
        String value = t[0] < 0 ? null : clean(f.get(t[0]));
        if (value != null && type.contains("TRANSLITERATED_LEGAL_NAME") && isLatin(value)) {
          keep(otherByCountry, c, new Ranked(rank, new Entry(c, n, value, type)), other);
          break;
        }
      }
    }
    List<Entry> out = new ArrayList<>();
    for (Map<String, PriorityQueue<Ranked>> m : List.of(latinByCountry, otherByCountry)) {
      for (PriorityQueue<Ranked> q : m.values()) {
        List<Ranked> sorted = new ArrayList<>(q);
        sorted.sort(Comparator.comparingLong(Ranked::rank));
        sorted.forEach(r -> out.add(r.entry()));
      }
    }
    out.sort(Comparator.comparing(Entry::country));
    return out;
  }

  private record Ranked(long rank, Entry entry) {}

  private static void keep(
      Map<String, PriorityQueue<Ranked>> m, String country, Ranked r, int limit) {
    PriorityQueue<Ranked> q =
        m.computeIfAbsent(
            country, k -> new PriorityQueue<>(Comparator.comparingLong(Ranked::rank).reversed()));
    if (q.size() < limit) {
      q.add(r);
    } else if (q.peek().rank() > r.rank()) {
      q.poll();
      q.add(r);
    }
  }

  /** A stable pseudo-random rank (FNV-1a, then a mix) so the sample does not follow LEI order. */
  static long rank(String lei) {
    long h = 0xcbf29ce484222325L;
    for (int i = 0; i < lei.length(); i++) {
      h ^= lei.charAt(i);
      h *= 0x100000001b3L;
    }
    h ^= h >>> 33;
    h *= 0xff51afd7ed558ccdL;
    h ^= h >>> 33;
    return h;
  }

  /** The name on one line without tabs, or null if it is too short or has no letter. */
  static String clean(String value) {
    if (value == null) {
      return null;
    }
    String v = value.replaceAll("[\\t\\r\\n]+", " ").strip();
    if (v.length() < 3 || v.codePoints().noneMatch(Character::isLetter)) {
      return null;
    }
    return v;
  }

  /** Whether every letter is Latin. */
  static boolean isLatin(String s) {
    return s.codePoints()
        .filter(Character::isLetter)
        .allMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN);
  }

  /** Reads RFC 4180 records, with quoted fields that may hold commas, quotes and line breaks. */
  static final class CsvRecords {
    private final BufferedReader in;

    CsvRecords(Reader in) {
      this.in = in instanceof BufferedReader b ? b : new BufferedReader(in, 1 << 16);
    }

    List<String> next() throws IOException {
      int c = in.read();
      if (c < 0) {
        return null;
      }
      List<String> fields = new ArrayList<>();
      StringBuilder field = new StringBuilder();
      boolean quoted = false;
      while (true) {
        if (c < 0) {
          fields.add(field.toString());
          return fields;
        }
        char ch = (char) c;
        if (quoted) {
          if (ch == '"') {
            in.mark(1);
            int n = in.read();
            if (n == '"') {
              field.append('"');
            } else {
              quoted = false;
              if (n >= 0) {
                in.reset();
              }
            }
          } else {
            field.append(ch);
          }
        } else if (ch == '"') {
          quoted = true;
        } else if (ch == ',') {
          fields.add(field.toString());
          field.setLength(0);
        } else if (ch == '\n') {
          fields.add(field.toString());
          return fields;
        } else if (ch != '\r') {
          field.append(ch);
        }
        c = in.read();
      }
    }
  }
}
