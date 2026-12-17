package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Labelled business pairs built from real EU and EEA legal-entity names, as drawn by {@link
 * GleifNamesSampler} from the GLEIF LEI golden copy.
 *
 * <p>Different-entity pairs are two different legal entities of one country, so their label is true
 * by construction; pairs whose names are equal once case, accents, punctuation, legal forms and
 * common words are ignored are left out, since they may be related entities ({@link
 * #uncertainSkipped()}).
 *
 * <p>Names longer than the 140 characters a Verification Of Payee request can carry are left out
 * ({@link #tooLong()}).
 *
 * <ul>
 *   <li>{@code unrelated-entity}: no distinctive word in common
 *   <li>{@code shared-first-word}: the same first distinctive word
 * </ul>
 *
 * <p>Same-entity pairs are rule-based variations of one real name: case, spacing, accents left out,
 * umlauts written as two letters, the legal form left out, and one typo. Spoof pairs replace one
 * letter with a look-alike. Names held in Greek or Cyrillic are paired with the ASCII
 * transliteration in their own LEI record, labelled {@code transliteration-preferred} when the
 * entity supplied it and {@code transliteration-auto} when GLEIF made it; these are real
 * same-entity pairs, not made by the project, and are kept apart in {@link #transliterations()}.
 *
 * @author Navjyot Joshi
 */
public final class GleifNameDataset implements PairDataset {

  private static final String SOURCE = "gleif";
  private static final String ORIGIN = "BUSINESS";

  /** Countries where writing an umlaut as two letters (Mueller, Joergensen) is a convention. */
  private static final Set<String> UMLAUT_COUNTRIES =
      Set.of("DE", "AT", "LI", "LU", "BE", "DK", "NO", "IS", "SE", "FI");

  /** Longest name a Verification Of Payee request can carry. */
  private static final int NAME_MAX = 140;

  /** Words ignored when deciding whether two names may belong to related entities. */
  private static final Set<String> IGNORED =
      Set.of(
          "THE",
          "AND",
          "UND",
          "ET",
          "EN",
          "E",
          "Y",
          "OG",
          "OCH",
          "DE",
          "DER",
          "DIE",
          "DAS",
          "DES",
          "DU",
          "LA",
          "LE",
          "LES",
          "DI",
          "DEL",
          "VAN",
          "VON",
          "GROUP",
          "GRUPPE",
          "GROUPE",
          "GRUPPO",
          "GRUPO",
          "HOLDING",
          "HOLDINGS",
          "INTERNATIONAL",
          "EUROPE",
          "SERVICES",
          "INVEST",
          "INVESTMENTS",
          "CAPITAL",
          "MANAGEMENT",
          "CO",
          "COMPANY");

  /**
   * Legal forms recognised at the end of a name, written as the name has them once upper-cased and
   * stripped of dots: longest first.
   */
  private static final List<String> LEGAL_FORMS =
      List.of(
          "GESELLSCHAFT MIT BESCHRANKTER HAFTUNG",
          "GMBH & CO KG",
          "GMBH & CO. KG",
          "GMBH CO KG",
          "AG & CO KG",
          "GESELLSCHAFT MBH & CO KG",
          "MBH & CO KG",
          "GESELLSCHAFT MBH",
          "UG (HAFTUNGSBESCHRANKT)",
          "SP Z O O",
          "SP ZOO",
          "SPOLKA Z OGRANICZONA ODPOWIEDZIALNOSCIA",
          "SPOL S R O",
          "SOCIEDAD LIMITADA",
          "UNIPESSOAL LDA",
          "SINGLE MEMBER PRIVATE COMPANY",
          "SINGLE MEMBER SA",
          "SINGLE MEMBER PC",
          "OY AB",
          "SOCIETE ANONYME",
          "SOCIETA A RESPONSABILITA LIMITATA",
          "AKTIENGESELLSCHAFT",
          "AKTIEBOLAG",
          "OSAKEYHTIO",
          "GMBH",
          "MBH",
          "SA RL",
          "SARL",
          "SASU",
          "SAS",
          "SRL",
          "SPA",
          "SLU",
          "SL",
          "SA",
          "BV",
          "NV",
          "AG",
          "SE",
          "KG",
          "EV",
          "EG",
          "AB",
          "OYJ",
          "OY",
          "ASA",
          "AS",
          "A/S",
          "APS",
          "KFT",
          "ZRT",
          "NYRT",
          "SRO",
          "LDA",
          "LTD",
          "LIMITED",
          "DAC",
          "PLC",
          "PC",
          "UAB",
          "SIA",
          "OU",
          "DOO",
          "DD",
          "AD",
          "EAD",
          "OOD",
          "EOOD");

  private final String name;
  private final String provenance;
  private final List<LabeledPair> pairs;
  private final List<LabeledPair> transliterations = new ArrayList<>();
  private int uncertainSkipped;
  private int tooLong;

  /** One sampled entity: its country, legal name, and an ASCII transliteration if any. */
  public record Entity(String country, String name, String transliteration, String type) {}

  private GleifNameDataset(String name, String provenance, List<Entity> entities, long seed) {
    this.name = name;
    this.provenance = provenance;
    this.pairs = List.copyOf(generate(entities, seed));
  }

  /** Pairs from {@code entities}, chosen with {@code seed}. */
  public static GleifNameDataset of(
      String name, String provenance, List<Entity> entities, long seed) {
    return new GleifNameDataset(name, provenance, entities, seed);
  }

  /** Pairs from a file written by {@link GleifNamesSampler}. */
  public static GleifNameDataset fromFile(Path file, long seed) throws IOException {
    List<Entity> entities = new ArrayList<>();
    StringBuilder header = new StringBuilder();
    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
      if (line.startsWith("#")) {
        if (header.length() == 0) {
          header.append(line.substring(1).strip());
        }
        continue;
      }
      String[] f = line.split("\t", -1);
      if (f.length >= 4) {
        entities.add(new Entity(f[0], f[1], f[2], f[3]));
      }
    }
    return new GleifNameDataset(
        "gleif-n" + entities.size() + "-seed" + seed, header.toString(), entities, seed);
  }

  @Override
  public String name() {
    return name;
  }

  @Override
  public String provenance() {
    return provenance
        + " Different-entity and transliteration labels are true by construction; other"
        + " same-entity labels follow from rule-based variations.";
  }

  @Override
  public List<LabeledPair> pairs() {
    return pairs;
  }

  /**
   * The names held in Greek or Cyrillic, each paired with the ASCII transliteration in its own LEI
   * record, as a separate dataset: these are reported, not gated, because many entity-supplied
   * "transliterations" are translations or brand names rather than letter-by-letter spellings.
   */
  public PairDataset transliterations() {
    List<LabeledPair> list = List.copyOf(transliterations);
    String n = name + "-transliterations";
    String p = provenance + " Native-script legal names with the ASCII name in the same record.";
    return new PairDataset() {
      @Override
      public String name() {
        return n;
      }

      @Override
      public String provenance() {
        return p;
      }

      @Override
      public List<LabeledPair> pairs() {
        return list;
      }
    };
  }

  /** Different-entity candidates left out because the names may belong to related entities. */
  public int uncertainSkipped() {
    return uncertainSkipped;
  }

  // ---------------------------------------------------------------------------------------------

  private List<LabeledPair> generate(List<Entity> entities, long seed) {
    SplittableRandom r = new SplittableRandom(seed);
    List<LabeledPair> out = new ArrayList<>();
    Map<String, List<String>> latinByCountry = new LinkedHashMap<>();
    Map<String, Map<String, List<String>>> byFirstWord = new HashMap<>();
    for (Entity e : entities) {
      if (length(e.name()) > NAME_MAX || length(e.transliteration()) > NAME_MAX) {
        tooLong++;
        continue;
      }
      if (e.transliteration().isEmpty()) {
        latinByCountry.computeIfAbsent(e.country(), k -> new ArrayList<>()).add(e.name());
        String w = firstDistinctiveWord(e.name());
        if (w != null) {
          byFirstWord
              .computeIfAbsent(e.country(), k -> new HashMap<>())
              .computeIfAbsent(w, k -> new ArrayList<>())
              .add(e.name());
        }
      } else {
        String category =
            e.type().startsWith("PREFERRED") ? "transliteration-preferred" : "transliteration-auto";
        transliterations.add(
            new LabeledPair(
                "T" + (transliterations.size() + 1),
                e.transliteration(),
                e.name(),
                AccountType.BUSINESS,
                e.country(),
                Expectation.MATCH_OR_CLOSE,
                category,
                ORIGIN,
                SOURCE));
      }
    }
    for (Map.Entry<String, List<String>> c : latinByCountry.entrySet()) {
      List<String> names = new ArrayList<>(new LinkedHashSet<>(c.getValue()));
      Map<String, List<String>> first = byFirstWord.getOrDefault(c.getKey(), Map.of());
      for (int round = 0; round < 2; round++) {
        for (String registered : names) {
          LabeledPair p = null;
          for (int attempt = 0; attempt < 4 && p == null; attempt++) {
            p = pair("G" + (out.size() + 1), c.getKey(), registered, names, first, r);
          }
          if (p != null) {
            out.add(p);
          }
        }
      }
    }
    return out;
  }

  private LabeledPair pair(
      String id,
      String country,
      String registered,
      List<String> all,
      Map<String, List<String>> byFirstWord,
      SplittableRandom r) {
    double roll = r.nextDouble();
    String submitted;
    String category;
    Expectation expectation;
    if (roll < 0.35) {
      expectation = Expectation.MATCH_REQUIRED;
      switch (r.nextInt(5)) {
        case 0 -> {
          String t = CompanyNameDataset.titleCase(registered);
          submitted = t.equals(registered) ? registered.toUpperCase(Locale.ROOT) : t;
          category = "case";
        }
        case 1 -> {
          submitted = "  " + registered.replace(" ", "  ") + " ";
          category = "whitespace";
        }
        case 2 -> {
          submitted = EuSyntheticDataset.stripAccents(registered);
          category = "diacritics";
        }
        case 3 -> {
          submitted = UMLAUT_COUNTRIES.contains(country) ? umlautsWrittenOut(registered) : null;
          category = "umlaut-two-letters";
        }
        default -> {
          submitted = withoutLegalForm(registered);
          category = "legal-form-dropped";
        }
      }
    } else if (roll < 0.55) {
      expectation = Expectation.MATCH_OR_CLOSE;
      submitted = typoInLongestWord(registered, r);
      category = "typo";
    } else if (roll < 0.95) {
      expectation = Expectation.NEVER_MATCH;
      String other;
      if (r.nextBoolean()) {
        String w = firstDistinctiveWord(registered);
        List<String> same = w == null ? List.of() : byFirstWord.getOrDefault(w, List.of());
        other = same.size() < 2 ? null : same.get(r.nextInt(same.size()));
        category = "shared-first-word";
      } else {
        other = all.get(r.nextInt(all.size()));
        if (sharesDistinctiveWord(registered, other)) {
          other = null;
        }
        category = "unrelated-entity";
      }
      if (other == null || other.equals(registered)) {
        return null;
      }
      if (sameAs(registered).equals(sameAs(other))) {
        uncertainSkipped++;
        return null;
      }
      submitted = other;
    } else {
      expectation = Expectation.NO_MATCH_REQUIRED;
      submitted = spoofName(registered, r);
      category = "spoof";
    }
    if (submitted == null || submitted.equals(registered)) {
      return null;
    }
    return new LabeledPair(
        id,
        submitted,
        registered,
        AccountType.BUSINESS,
        country,
        expectation,
        category,
        ORIGIN,
        SOURCE);
  }

  /** Entities left out because a name is longer than the 140 characters a request can carry. */
  public int tooLong() {
    return tooLong;
  }

  private static int length(String s) {
    return s.codePointCount(0, s.length());
  }

  // ---- Variations and comparison ----

  /** The name without a legal form at its end, or null if none is recognised. */
  static String withoutLegalForm(String name) {
    String folded = fold(name).replace(".", "").replace(",", " ").replaceAll(" {2,}", " ").strip();
    for (String form : LEGAL_FORMS) {
      if (folded.endsWith(" " + form)) {
        int words = form.split(" ").length;
        String[] original = name.strip().split("[\\s,]+");
        if (original.length <= words) {
          return null;
        }
        String core = String.join(" ", List.of(original).subList(0, original.length - words));
        core = core.replaceAll("[,\\s]+$", "").strip();
        return core.length() < 2 ? null : core;
      }
    }
    return null;
  }

  /**
   * A name with one letter swapped for a lookalike. A lookalike of the Latin kind (a capital I for
   * the l of {@code S.à r.l.}, or a zero for an o) inside the legal form leaves the identifying
   * part of the name as it was, so it is no impersonation of another entity and the pair is
   * dropped. A Greek or Cyrillic letter is kept wherever it lands: mixing scripts is a spoof in any
   * word.
   */
  static String spoofName(String registered, SplittableRandom r) {
    String spoofed = SyntheticDataset.spoof(registered, r);
    if (spoofed == null) {
      return null;
    }
    String core = withoutLegalForm(registered);
    if (core == null || !registered.startsWith(core)) {
      return spoofed;
    }
    int at = 0;
    while (at < registered.length() && registered.charAt(at) == spoofed.charAt(at)) {
      at++;
    }
    boolean latinLookalike = spoofed.charAt(at) == 'I' || spoofed.charAt(at) == '0';
    return at >= core.length() && latinLookalike ? null : spoofed;
  }

  /**
   * The name with umlauts written as two letters in words of two or more letters, leaving the legal
   * form as it is: a payer writes Mueller for Müller, but not OUe for the Estonian OÜ.
   */
  static String umlautsWrittenOut(String name) {
    String found = withoutLegalForm(name);
    String core = found != null && name.startsWith(found) ? found : null;
    String head = core == null ? name : name.substring(0, core.length());
    String tail = core == null ? "" : name.substring(core.length());
    StringBuilder sb = new StringBuilder();
    for (String word : head.split(" ", -1)) {
      if (sb.length() > 0) {
        sb.append(' ');
      }
      long letters = word.codePoints().filter(Character::isLetter).count();
      String two = letters < 2 ? null : EuSyntheticDataset.twoLetters(word);
      sb.append(two == null ? word : two);
    }
    String out = sb + tail;
    return out.equals(name) ? null : out;
  }

  private static String typoInLongestWord(String s, SplittableRandom r) {
    String[] words = s.split(" ", -1);
    int best = -1;
    for (int i = 0; i < words.length; i++) {
      String w = words[i];
      if (w.length() >= 6
          && w.chars().allMatch(Character::isLetter)
          && (best < 0 || w.length() > words[best].length())) {
        best = i;
      }
    }
    if (best < 0) {
      return null;
    }
    String typo = SyntheticDataset.typo(words[best], r);
    if (typo == null) {
      return null;
    }
    words[best] = typo;
    return String.join(" ", words);
  }

  private static String fold(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .replace("\u0142", "l")
        .replace("\u0141", "L")
        .replace("\u00f8", "o")
        .replace("\u00d8", "O")
        .replace("\u0111", "d")
        .replace("\u0110", "D")
        .replace("\u00df", "SS")
        .replace("\u00e6", "ae")
        .replace("\u00c6", "AE")
        .toUpperCase(Locale.ROOT);
  }

  /** The name with case, accents, punctuation, legal form and common words ignored. */
  static String sameAs(String name) {
    String core = withoutLegalForm(name);
    String t = fold(core == null ? name : core).replace("&", " ").replaceAll("[^A-Z0-9 ]", " ");
    StringBuilder sb = new StringBuilder();
    for (String w : t.split(" ", -1)) {
      if (!w.isEmpty() && !IGNORED.contains(w)) {
        sb.append(w);
      }
    }
    return sb.toString();
  }

  private static List<String> distinctiveWords(String name) {
    String core = withoutLegalForm(name);
    String t = fold(core == null ? name : core).replace("&", " ").replaceAll("[^A-Z0-9 ]", " ");
    List<String> out = new ArrayList<>();
    for (String w : t.split(" ", -1)) {
      if (w.length() >= 3 && !IGNORED.contains(w)) {
        out.add(w);
      }
    }
    return out;
  }

  private static String firstDistinctiveWord(String name) {
    List<String> words = distinctiveWords(name);
    return words.isEmpty() ? null : words.get(0);
  }

  private static boolean sharesDistinctiveWord(String a, String b) {
    List<String> wa = distinctiveWords(a);
    for (String w : distinctiveWords(b)) {
      if (wa.contains(w)) {
        return true;
      }
    }
    return false;
  }
}
