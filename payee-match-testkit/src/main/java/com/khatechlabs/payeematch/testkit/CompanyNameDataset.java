package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Labelled business pairs built from real company names, such as a {@link CompanyNamesSampler}
 * sample of the Companies House register.
 *
 * <p>Different-entity pairs are two different registered companies, so their label is true by
 * construction: the register does not allow two companies with the "same" name (ignoring case,
 * punctuation, legal form and a list of common words), except within a group with consent. Pairs
 * whose names are equal under that comparison are therefore left out, because they may be related
 * companies and the right answer is unclear; {@link #uncertainSkipped()} counts them.
 *
 * <ul>
 *   <li>{@code unrelated-company}: two companies with no distinctive word in common
 *   <li>{@code shared-first-word}: two companies whose names start with the same distinctive word,
 *       for example {@code ACME TRADING LIMITED} and {@code ACME LOGISTICS LIMITED}
 * </ul>
 *
 * <p>Same-entity pairs are rule-based variations of one real name, so, as in {@link
 * SyntheticDataset}, their labels follow from the variation applied: case, spacing, legal form
 * written differently or left out, a leading "The" left out, {@code &} written as "and",
 * punctuation left out, abbreviations and one typo. Spoof pairs replace one letter with a
 * look-alike.
 *
 * <p>The value over the synthetic data is the names themselves: real lengths, words, numbers,
 * initials and punctuation, in their real proportions.
 *
 * @author Navjyot Joshi
 */
public final class CompanyNameDataset implements PairDataset {

  private static final String SOURCE = "companies-house";
  private static final String ORIGIN = "BUSINESS";

  /** Words the register's "same as" comparison ignores, roughly; used to drop uncertain pairs. */
  private static final Set<String> SAME_AS_IGNORED =
      Set.of(
          "THE",
          "AND",
          "LIMITED",
          "LTD",
          "PLC",
          "LLP",
          "CIC",
          "COMPANY",
          "CO",
          "PUBLIC",
          "LIABILITY",
          "PARTNERSHIP",
          "COMMUNITY",
          "INTEREST",
          "CYFYNGEDIG",
          "CYF",
          "UK",
          "GB",
          "GREAT",
          "BRITAIN",
          "UNITED",
          "KINGDOM",
          "ENGLAND",
          "WALES",
          "SCOTLAND",
          "GROUP",
          "HOLDINGS",
          "HOLDING",
          "INTERNATIONAL",
          "SERVICES",
          "SERVICE",
          "SOLUTIONS",
          "LTD.",
          "ONLINE",
          "EUROPE",
          "WORLDWIDE",
          "GLOBAL");

  private static final String[][] LEGAL_FORMS = {
    {"PUBLIC LIMITED COMPANY", "PLC"},
    {"LIMITED LIABILITY PARTNERSHIP", "LLP"},
    {"COMMUNITY INTEREST COMPANY", "CIC"},
    {"LIMITED", "LTD"},
  };

  private static final String[][] ABBREVIATIONS = {
    {"TECHNOLOGIES", "TECH"},
    {"TECHNOLOGY", "TECH"},
    {"INTERNATIONAL", "INTL"},
    {"MANAGEMENT", "MGMT"},
    {"ASSOCIATES", "ASSOC"},
    {"BROTHERS", "BROS"},
    {"COMPANY", "CO"},
    {"DEVELOPMENTS", "DEVS"},
    {"PROPERTIES", "PROPS"},
    {"ENGINEERING", "ENG"},
  };

  private final String name;
  private final String provenance;
  private final List<LabeledPair> pairs;
  private int uncertainSkipped;

  private CompanyNameDataset(String name, String provenance, List<String> names, long seed) {
    this.name = name;
    this.provenance = provenance;
    this.pairs = List.copyOf(generate(names, seed));
  }

  /**
   * Pairs from {@code names}, two per name, chosen with {@code seed}.
   *
   * @param provenance where the names come from, for the report
   */
  public static CompanyNameDataset of(
      String name, String provenance, List<String> names, long seed) {
    return new CompanyNameDataset(name, provenance, names, seed);
  }

  /** Pairs from a names file with one name per line; lines starting with {@code #} are skipped. */
  public static CompanyNameDataset fromFile(Path file, long seed) throws IOException {
    List<String> names = new ArrayList<>();
    StringBuilder header = new StringBuilder();
    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
      if (line.startsWith("#")) {
        header.append(line.substring(1).strip()).append(' ');
      } else if (!line.isBlank()) {
        names.add(line.strip());
      }
    }
    String provenance =
        (header.length() == 0 ? "Company names from " + file.getFileName() : header.toString())
            .strip();
    return new CompanyNameDataset(
        "companies-house-n" + names.size() + "-seed" + seed, provenance, names, seed);
  }

  @Override
  public String name() {
    return name;
  }

  @Override
  public String provenance() {
    return provenance
        + " Different-entity labels are true by construction; same-entity labels follow from"
        + " rule-based variations.";
  }

  @Override
  public List<LabeledPair> pairs() {
    return pairs;
  }

  /** Different-entity candidates left out because the names may belong to related companies. */
  public int uncertainSkipped() {
    return uncertainSkipped;
  }

  // ---------------------------------------------------------------------------------------------

  private List<LabeledPair> generate(List<String> names, long seed) {
    List<String> clean = new ArrayList<>(new LinkedHashSet<>(names));
    Map<String, List<String>> byFirstWord = new HashMap<>();
    for (String n : clean) {
      String w = firstDistinctiveWord(n);
      if (w != null) {
        byFirstWord.computeIfAbsent(w, k -> new ArrayList<>()).add(n);
      }
    }
    SplittableRandom r = new SplittableRandom(seed);
    List<LabeledPair> out = new ArrayList<>(clean.size() * 2);
    for (int round = 0; round < 2; round++) {
      for (String registered : clean) {
        double roll = r.nextDouble();
        LabeledPair p = null;
        for (int attempt = 0; attempt < 4 && p == null; attempt++) {
          p = pair("C" + (out.size() + 1), registered, roll, clean, byFirstWord, r);
          roll = r.nextDouble();
        }
        if (p != null) {
          out.add(p);
        }
      }
    }
    return out;
  }

  private LabeledPair pair(
      String id,
      String registered,
      double roll,
      List<String> all,
      Map<String, List<String>> byFirstWord,
      SplittableRandom r) {
    String upper = registered.toUpperCase(Locale.ROOT);
    String submitted;
    String category;
    Expectation expectation;
    if (roll < 0.35) {
      expectation = Expectation.MATCH_REQUIRED;
      switch (r.nextInt(5)) {
        case 0 -> {
          submitted = titleCase(registered);
          category = "case";
        }
        case 1 -> {
          submitted = "  " + titleCase(registered).replace(" ", "  ") + " ";
          category = "whitespace";
        }
        case 2 -> {
          submitted = swapLegalForm(upper);
          category = "legal-form-variant";
        }
        case 3 -> {
          String core = withoutLegalForm(upper);
          submitted = core == null || core.isBlank() ? null : titleCase(core);
          category = "legal-form-dropped";
        }
        default -> {
          submitted = upper.startsWith("THE ") ? titleCase(registered.substring(4)) : null;
          category = "the-dropped";
        }
      }
    } else if (roll < 0.60) {
      expectation = Expectation.MATCH_OR_CLOSE;
      switch (r.nextInt(4)) {
        case 0 -> {
          submitted = typoInLongestWord(titleCase(registered), r);
          category = "typo";
        }
        case 1 -> {
          submitted = abbreviate(upper);
          category = "abbreviation";
        }
        case 2 -> {
          submitted = ampersand(upper);
          category = "ampersand";
        }
        default -> {
          String stripped = upper.replaceAll("[.,'()]", "").replaceAll(" {2,}", " ").strip();
          submitted = stripped.equals(upper) || stripped.isEmpty() ? null : titleCase(stripped);
          category = "punctuation-dropped";
        }
      }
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
        category = "unrelated-company";
      }
      if (other == null || other.equals(registered)) {
        return null;
      }
      if (sameAs(registered).equals(sameAs(other))) {
        uncertainSkipped++;
        return null;
      }
      submitted = titleCase(other);
    } else {
      expectation = Expectation.NO_MATCH_REQUIRED;
      submitted = SyntheticDataset.spoof(titleCase(registered), r);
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
        "GB",
        expectation,
        category,
        ORIGIN,
        SOURCE);
  }

  // ---- Variations ----

  static String titleCase(String s) {
    StringBuilder sb = new StringBuilder(s.length());
    boolean start = true;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (Character.isLetter(c)) {
        sb.append(start ? Character.toUpperCase(c) : Character.toLowerCase(c));
        start = false;
      } else {
        sb.append(c);
        start = c == ' ' || c == '-' || c == '(' || c == '/' || c == '&';
      }
    }
    return sb.toString();
  }

  private static String swapLegalForm(String upper) {
    for (String[] f : LEGAL_FORMS) {
      if (upper.endsWith(" " + f[0])) {
        return titleCase(upper.substring(0, upper.length() - f[0].length()) + f[1]);
      }
      if (upper.endsWith(" " + f[1])) {
        return titleCase(upper.substring(0, upper.length() - f[1].length()) + f[0]);
      }
    }
    return null;
  }

  private static String withoutLegalForm(String upper) {
    for (String[] f : LEGAL_FORMS) {
      for (String form : f) {
        if (upper.endsWith(" " + form)) {
          return upper.substring(0, upper.length() - form.length() - 1).strip();
        }
      }
    }
    return null;
  }

  private static String abbreviate(String upper) {
    String padded = " " + upper + " ";
    for (String[] a : ABBREVIATIONS) {
      if (padded.contains(" " + a[0] + " ")) {
        return titleCase(padded.replace(" " + a[0] + " ", " " + a[1] + " ").strip());
      }
    }
    return null;
  }

  private static String ampersand(String upper) {
    String padded = " " + upper + " ";
    if (padded.contains(" & ")) {
      return titleCase(padded.replace(" & ", " AND ").strip());
    }
    if (padded.contains(" AND ")) {
      return titleCase(padded.replace(" AND ", " & ").strip());
    }
    return null;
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

  // ---- Comparing names ----

  /** The name as the register's "same as" rule roughly compares it. */
  static String sameAs(String name) {
    String t = name.toUpperCase(Locale.ROOT).replace("&", " AND ").replaceAll("[^A-Z0-9 ]", " ");
    StringBuilder sb = new StringBuilder();
    for (String w : t.split(" ", -1)) {
      if (!w.isEmpty() && !SAME_AS_IGNORED.contains(w)) {
        sb.append(w);
      }
    }
    return sb.toString();
  }

  private static List<String> distinctiveWords(String name) {
    String t = name.toUpperCase(Locale.ROOT).replace("&", " ").replaceAll("[^A-Z0-9 ]", " ");
    List<String> out = new ArrayList<>();
    for (String w : t.split(" ", -1)) {
      if (w.length() >= 3 && !SAME_AS_IGNORED.contains(w)) {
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
