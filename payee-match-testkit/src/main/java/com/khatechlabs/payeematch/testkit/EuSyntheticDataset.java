package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Deterministic generator of labelled EU pairs from the bundled self-authored EU name lists, with
 * rule-based variations, labelled as the EPC matching recommendations describe them. The same seed
 * and count always give the same pairs. Labels follow from the variation applied, not from human
 * review, so results measure handling of these variations only, not real-world accuracy.
 *
 * <p>Personal names follow the naming tradition of 12 countries, with their accents, umlauts,
 * particles ({@code van den}), compound and, in Spain, double surnames. Variations:
 *
 * <ul>
 *   <li>must match: case, spacing, accents left out, umlauts written as two letters ({@code
 *       Mueller}), an honorific, hyphen as space, the full name of one joint holder;
 *   <li>match or close (the recommendations' close match): one typo in a name, middle name left
 *       out, first name as an initial, a nickname, word order, the surname alone, and a Spanish
 *       second surname left out;
 *   <li>must not match: another first name, another surname, another person;
 *   <li>must be no match: a look-alike letter (spoof).
 * </ul>
 *
 * <p>Business names are a distinctive word, a descriptor in the country's language and its legal
 * form, varied by case, spacing, accents, the legal form written another way or left out, and a
 * typo; a different name, another descriptor or a legal form of another kind ({@code GmbH} against
 * {@code AG}) must not match.
 *
 * @author Navjyot Joshi
 */
public final class EuSyntheticDataset implements PairDataset {

  private static final String SOURCE = "synthetic-eu";
  private static final String BUSINESS_ORIGIN = "BUSINESS";
  private static final String BASE = "payeematch/testkit/corpora/";

  /** Per country: a legal form, the same form written another way, and a form of another kind. */
  private static final Map<String, String[][]> LEGAL_FORMS =
      Map.ofEntries(
          Map.entry(
              "DE",
              new String[][] {
                {"GmbH", "Gesellschaft mit beschränkter Haftung", "AG"},
                {"AG", "Aktiengesellschaft", "GmbH"}
              }),
          Map.entry("FR", new String[][] {{"SARL", "S.A.R.L.", "SA"}, {"SAS", "S.A.S.", "SARL"}}),
          Map.entry(
              "IT", new String[][] {{"S.r.l.", "SRL", "S.p.A."}, {"S.p.A.", "SPA", "S.r.l."}}),
          Map.entry("ES", new String[][] {{"S.L.", "Sociedad Limitada", "S.A."}}),
          Map.entry("PT", new String[][] {{"Lda", "Limitada", "S.A."}}),
          Map.entry("NL", new String[][] {{"B.V.", "BV", "N.V."}}),
          Map.entry(
              "PL",
              new String[][] {{"Sp. z o.o.", "spółka z ograniczoną odpowiedzialnością", "S.A."}}),
          Map.entry("CZ", new String[][] {{"s.r.o.", "spol. s r.o.", "a.s."}}),
          Map.entry("SE", new String[][] {{"AB", "Aktiebolag", "HB"}}),
          Map.entry("DK", new String[][] {{"ApS", "Anpartsselskab", "A/S"}}),
          Map.entry("FI", new String[][] {{"Oy", "Osakeyhtiö", "Oyj"}}),
          Map.entry("HU", new String[][] {{"Kft.", "Korlátolt Felelősségű Társaság", "Zrt."}}));

  private static final Map<String, List<String>> HONORIFICS =
      Map.ofEntries(
          Map.entry("DE", List.of("Herr", "Frau")),
          Map.entry("FR", List.of("Monsieur", "Madame", "Mme")),
          Map.entry("IT", List.of("Sig.", "Signora", "Dott.")),
          Map.entry("ES", List.of("Sr.", "Sra.", "Señor")),
          Map.entry("NL", List.of("Dhr.", "Mevr.")),
          Map.entry("PL", List.of("Pani")),
          Map.entry("CZ", List.of("Ing.")),
          Map.entry("SE", List.of("Fru")));

  private static final Map<String, String> JOINT_WORDS =
      Map.of("DE", "und", "FR", "et", "NL", "en", "SE", "och", "DK", "og", "FI", "ja", "HU", "és");

  private final long seed;
  private final int count;
  private final Map<String, List<String>> given;
  private final Map<String, List<String>> surnames;
  private final List<String[]> nicknames;
  private final List<String> distinctive;
  private final Map<String, List<String>> descriptors;
  private final List<String> origins;
  private final List<LabeledPair> pairs;

  private EuSyntheticDataset(long seed, int count) {
    this.seed = seed;
    this.count = count;
    this.given = byOrigin(lines("eu-given-names.txt"));
    this.surnames = byOrigin(lines("eu-surnames.txt"));
    List<String[]> nicks = new ArrayList<>();
    for (String line : lines("eu-nickname-pairs.txt")) {
      int bar = line.indexOf('|');
      nicks.add(new String[] {line.substring(0, bar), line.substring(bar + 1)});
    }
    this.nicknames = List.copyOf(nicks);
    List<String> distinct = new ArrayList<>();
    List<String> descriptorLines = new ArrayList<>();
    List<String> current = distinct;
    for (String line : lines("eu-business-words.txt")) {
      if (line.equals("[distinctive]")) {
        current = distinct;
      } else if (line.equals("[descriptor]")) {
        current = descriptorLines;
      } else {
        current.add(line);
      }
    }
    this.distinctive = List.copyOf(distinct);
    this.descriptors = byOrigin(descriptorLines);
    this.origins = List.copyOf(given.keySet());
    this.pairs = List.copyOf(generate());
  }

  /** Generates {@code count} pairs from {@code seed}. */
  public static EuSyntheticDataset of(long seed, int count) {
    return new EuSyntheticDataset(seed, count);
  }

  @Override
  public String name() {
    return "synthetic-eu-seed" + seed + "-n" + count;
  }

  @Override
  public String provenance() {
    return "Synthetic EU: self-authored name lists for 12 countries and rule-based variations (seed "
        + seed
        + "), labelled after the EPC matching recommendations. Labels come from the variation"
        + " rules, not human review.";
  }

  @Override
  public List<LabeledPair> pairs() {
    return pairs;
  }

  /** The name with accents left out, or null if it has none. */
  static String stripAccents(String s) {
    String decomposed = Normalizer.normalize(s, Normalizer.Form.NFD);
    String stripped =
        decomposed
            .replaceAll("\\p{M}", "")
            .replace("ł", "l")
            .replace("Ł", "L")
            .replace("ø", "o")
            .replace("Ø", "O")
            .replace("ß", "ss")
            .replace("æ", "ae");
    return stripped.equals(s) ? null : stripped;
  }

  /** A person; in Spain {@code surname} holds both surnames. */
  private record Person(String given, String middle, String surname, String country) {
    String full() {
      return middle.isEmpty() ? given + " " + surname : given + " " + middle + " " + surname;
    }
  }

  /** The name with umlauts and similar letters written as two letters, or null if it has none. */
  static String twoLetters(String s) {
    String out =
        s.replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("Ä", "Ae")
            .replace("Ö", "Oe")
            .replace("Ü", "Ue")
            .replace("ß", "ss")
            .replace("å", "aa")
            .replace("Å", "Aa")
            .replace("ø", "oe")
            .replace("æ", "ae");
    return out.equals(s) ? null : out;
  }

  // ---------------------------------------------------------------------------------------------

  private List<LabeledPair> generate() {
    SplittableRandom r = new SplittableRandom(seed);
    List<LabeledPair> out = new ArrayList<>(count);
    while (out.size() < count) {
      boolean business = r.nextDouble() < 0.30;
      double roll = r.nextDouble();
      String id = "EU" + (out.size() + 1);
      LabeledPair pair = business ? business(id, r, roll) : person(id, r, roll);
      if (pair != null) {
        out.add(pair);
      }
    }
    return out;
  }

  private Person randomPerson(SplittableRandom r, String country) {
    String g = pick(given.get(country), r);
    String s = pick(surnames.get(country), r);
    if (country.equals("ES")) {
      String second = pick(surnames.get(country), r);
      if (!second.equals(s)) {
        s = s + " " + second;
      }
    }
    String middle = "";
    if (r.nextDouble() < 0.20 && !country.equals("ES")) {
      middle = pick(given.get(country), r);
      if (middle.equals(g)) {
        middle = "";
      }
    }
    return new Person(g, middle, s, country);
  }

  private LabeledPair person(String id, SplittableRandom r, double roll) {
    String country = pick(origins, r);
    Person p = randomPerson(r, country);
    String registered = p.full();
    String submitted;
    String category;
    Expectation expectation;
    if (roll < 0.40) {
      expectation = Expectation.MATCH_REQUIRED;
      switch (r.nextInt(7)) {
        case 0 -> {
          submitted = registered.toUpperCase(Locale.ROOT);
          category = "case";
        }
        case 1 -> {
          submitted = "  " + registered.replace(" ", "   ") + " ";
          category = "whitespace";
        }
        case 2 -> {
          submitted = stripAccents(registered);
          category = "diacritics";
        }
        case 3 -> {
          submitted = twoLetters(registered);
          category = "umlaut-two-letters";
        }
        case 4 -> {
          List<String> titles = HONORIFICS.get(country);
          if (titles == null) {
            return null;
          }
          submitted = pick(titles, r) + " " + registered;
          category = "honorific";
        }
        case 5 -> {
          if (!p.surname().contains("-")) {
            return null;
          }
          submitted = registered.replace('-', ' ');
          category = "hyphen-as-space";
        }
        default -> {
          String partner = pick(given.get(country), r);
          if (partner.equals(p.given())) {
            return null;
          }
          String joint = JOINT_WORDS.getOrDefault(country, "&");
          registered =
              p.given() + " " + p.surname() + " " + joint + " " + partner + " " + p.surname();
          submitted = r.nextBoolean() ? p.given() + " " + p.surname() : partner + " " + p.surname();
          category = "joint-holder";
        }
      }
      if (submitted == null) {
        return null;
      }
    } else if (roll < 0.65) {
      expectation = Expectation.MATCH_OR_CLOSE;
      switch (r.nextInt(8)) {
        case 0 -> {
          String lastWord = lastWord(p.surname());
          String typo = SyntheticDataset.typo(lastWord, r);
          if (typo == null) {
            return null;
          }
          submitted = registered.substring(0, registered.length() - lastWord.length()) + typo;
          category = "typo-surname";
        }
        case 1 -> {
          String typo = SyntheticDataset.typo(p.given(), r);
          if (typo == null) {
            return null;
          }
          submitted = new Person(typo, p.middle(), p.surname(), country).full();
          category = "typo-given";
        }
        case 2 -> {
          if (p.middle().isEmpty()) {
            return null;
          }
          submitted = p.given() + " " + p.surname();
          category = "middle-omitted";
        }
        case 3 -> {
          submitted = p.given().charAt(0) + ". " + p.surname();
          category = "initial";
        }
        case 4 -> {
          String nick = nicknameFor(p.given(), r);
          if (nick == null) {
            return null;
          }
          submitted = nick + " " + p.surname();
          category = "nickname";
        }
        case 5 -> {
          submitted = p.surname() + " " + p.given();
          category = "word-order";
        }
        case 6 -> {
          submitted = p.surname();
          category = "surname-only";
        }
        default -> {
          if (!country.equals("ES") || p.surname().indexOf(' ') < 0) {
            return null;
          }
          submitted = p.given() + " " + p.surname().substring(0, p.surname().indexOf(' '));
          category = "second-surname-dropped";
        }
      }
    } else if (roll < 0.90) {
      expectation = Expectation.NEVER_MATCH;
      switch (r.nextInt(3)) {
        case 0 -> {
          String other = pick(given.get(country), r);
          if (other.charAt(0) == p.given().charAt(0) || isNickname(other, p.given())) {
            return null;
          }
          registered = p.given() + " " + p.surname();
          submitted = other + " " + p.surname();
          category = "different-first-name";
        }
        case 1 -> {
          String other = pick(surnames.get(pick(origins, r)), r);
          if (Character.toLowerCase(other.charAt(0)) == Character.toLowerCase(p.surname().charAt(0))
              || List.of(p.surname().split(" ")).contains(other)) {
            return null;
          }
          registered = p.given() + " " + p.surname();
          submitted = p.given() + " " + other;
          category = "different-surname";
        }
        default -> {
          Person other = randomPerson(r, pick(origins, r));
          if (other.given().charAt(0) == p.given().charAt(0)
              || Character.toLowerCase(other.surname().charAt(0))
                  == Character.toLowerCase(p.surname().charAt(0))) {
            return null;
          }
          submitted = other.full();
          category = "unrelated-person";
        }
      }
    } else {
      expectation = Expectation.NO_MATCH_REQUIRED;
      submitted = SyntheticDataset.spoof(registered, r);
      if (submitted == null) {
        return null;
      }
      category = "spoof";
    }
    return new LabeledPair(
        id,
        submitted,
        registered,
        AccountType.PERSONAL,
        country,
        expectation,
        category,
        country,
        SOURCE);
  }

  private LabeledPair business(String id, SplittableRandom r, double roll) {
    String country = pick(List.copyOf(LEGAL_FORMS.keySet()).stream().sorted().toList(), r);
    String[] forms = pick(List.of(LEGAL_FORMS.get(country)), r);
    String word = pick(distinctive, r);
    String type = pick(descriptors.get(country), r);
    String core = word + " " + type;
    String registered = core + " " + forms[0];
    String submitted;
    String category;
    Expectation expectation;
    if (roll < 0.40) {
      expectation = Expectation.MATCH_REQUIRED;
      switch (r.nextInt(5)) {
        case 0 -> {
          submitted = registered.toUpperCase(Locale.ROOT);
          category = "case";
        }
        case 1 -> {
          submitted = "  " + registered.replace(" ", "   ") + "  ";
          category = "whitespace";
        }
        case 2 -> {
          submitted = core + " " + forms[1];
          category = "legal-form-variant";
        }
        case 3 -> {
          submitted = core;
          category = "legal-form-dropped";
        }
        default -> {
          submitted = stripAccents(registered);
          if (submitted == null) {
            return null;
          }
          category = "diacritics";
        }
      }
    } else if (roll < 0.65) {
      expectation = Expectation.MATCH_OR_CLOSE;
      String typo = SyntheticDataset.typo(word, r);
      if (typo == null) {
        return null;
      }
      submitted = typo + " " + type + " " + forms[0];
      category = "typo";
    } else if (roll < 0.90) {
      expectation = Expectation.NEVER_MATCH;
      switch (r.nextInt(3)) {
        case 0 -> {
          String other = pick(distinctive, r);
          if (other.charAt(0) == word.charAt(0)) {
            return null;
          }
          submitted = other + " " + type + " " + forms[0];
          category = "different-name";
        }
        case 1 -> {
          String other = pick(descriptors.get(country), r);
          if (other.charAt(0) == type.charAt(0)) {
            return null;
          }
          submitted = word + " " + other + " " + forms[0];
          category = "different-descriptor";
        }
        default -> {
          submitted = core + " " + forms[2];
          category = "different-legal-form";
        }
      }
    } else {
      expectation = Expectation.NO_MATCH_REQUIRED;
      submitted = SyntheticDataset.spoof(registered, r);
      if (submitted == null) {
        return null;
      }
      category = "spoof";
    }
    return new LabeledPair(
        id,
        submitted,
        registered,
        AccountType.BUSINESS,
        country,
        expectation,
        category,
        BUSINESS_ORIGIN,
        SOURCE);
  }

  // --- helpers ---------------------------------------------------------------------------------

  private static <T> T pick(List<T> list, SplittableRandom r) {
    return list.get(r.nextInt(list.size()));
  }

  private static String lastWord(String s) {
    int space = s.lastIndexOf(' ');
    return space < 0 ? s : s.substring(space + 1);
  }

  private String nicknameFor(String name, SplittableRandom r) {
    List<String> candidates = new ArrayList<>();
    for (String[] pair : nicknames) {
      if (pair[0].equals(name)) {
        candidates.add(pair[1]);
      }
    }
    return candidates.isEmpty() ? null : pick(candidates, r);
  }

  private boolean isNickname(String a, String b) {
    for (String[] pair : nicknames) {
      if ((pair[0].equals(a) && pair[1].equals(b)) || (pair[0].equals(b) && pair[1].equals(a))) {
        return true;
      }
    }
    return false;
  }

  private static Map<String, List<String>> byOrigin(List<String> lines) {
    Map<String, List<String>> map = new LinkedHashMap<>();
    for (String line : lines) {
      int bar = line.indexOf('|');
      map.computeIfAbsent(line.substring(bar + 1), k -> new ArrayList<>())
          .add(line.substring(0, bar));
    }
    return map;
  }

  private static List<String> lines(String file) {
    List<String> out = new ArrayList<>();
    try (InputStream in =
        EuSyntheticDataset.class.getClassLoader().getResourceAsStream(BASE + file)) {
      if (in == null) {
        throw new IllegalStateException("Missing corpus file: " + file);
      }
      BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
      for (String line = reader.readLine(); line != null; line = reader.readLine()) {
        String t = line.strip();
        if (!t.isEmpty() && !t.startsWith("#")) {
          out.add(t);
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }
}
