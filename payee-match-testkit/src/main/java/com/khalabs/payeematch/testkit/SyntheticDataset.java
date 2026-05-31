package com.khalabs.payeematch.testkit;

import com.khalabs.payeematch.core.AccountType;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Deterministic generator of labelled pairs from the bundled self-authored corpora using rule-based
 * mutations. The same seed and count always give the same pairs. Labels follow from the mutation
 * applied, not from human review, so results measure handling of these mutation types only, not
 * real-world accuracy.
 *
 * @author Navjyot Joshi
 */
public final class SyntheticDataset implements PairDataset {

  private static final String SOURCE = "synthetic";
  private static final String BUSINESS_ORIGIN = "BUSINESS";
  private static final String CYRILLIC_A = String.valueOf((char) 0x430);
  private static final String CYRILLIC_E = String.valueOf((char) 0x435);
  private static final String[] HONORIFICS = {"Mr", "Mrs", "Ms", "Miss", "Dr", "Prof"};
  private static final String[] LEGAL_FORMS = {"Ltd", "Limited", "PLC", "LLP"};
  private static final String[] STUFFING = {"Security Team", "Support", "Verification", "Refunds"};
  private static final String[][] ABBREVIATIONS = {
    {"Technologies", "Tech"},
    {"International", "Intl"},
    {"Services", "Svcs"},
    {"Management", "Mgmt"},
    {"Systems", "Sys"},
    {"Holdings", "Hldgs"},
    {"Associates", "Assoc"},
    {"Group", "Grp"}
  };
  private static final Map<Character, String> KEYBOARD_NEIGHBOURS =
      Map.ofEntries(
          Map.entry('a', "qwsz"),
          Map.entry('b', "vghn"),
          Map.entry('c', "xdfv"),
          Map.entry('d', "serfcx"),
          Map.entry('e', "wsdr"),
          Map.entry('f', "drtgvc"),
          Map.entry('g', "ftyhbv"),
          Map.entry('h', "gyujnb"),
          Map.entry('i', "ujko"),
          Map.entry('j', "huikmn"),
          Map.entry('k', "jiolm"),
          Map.entry('l', "kop"),
          Map.entry('m', "njk"),
          Map.entry('n', "bhjm"),
          Map.entry('o', "iklp"),
          Map.entry('p', "ol"),
          Map.entry('q', "wa"),
          Map.entry('r', "edft"),
          Map.entry('s', "awedxz"),
          Map.entry('t', "rfgy"),
          Map.entry('u', "yhji"),
          Map.entry('v', "cfgb"),
          Map.entry('w', "qase"),
          Map.entry('x', "zsdc"),
          Map.entry('y', "tghu"),
          Map.entry('z', "asx"));

  private final long seed;
  private final int count;
  private final Corpus corpus = Corpus.load();
  private final List<String> origins;
  private final List<LabeledPair> pairs;

  private SyntheticDataset(long seed, int count) {
    this.seed = seed;
    this.count = count;
    this.origins = List.copyOf(corpus.givenByOrigin.keySet());
    this.pairs = List.copyOf(generate());
  }

  /** Generates {@code count} pairs from {@code seed}. */
  public static SyntheticDataset of(long seed, int count) {
    return new SyntheticDataset(seed, count);
  }

  @Override
  public String name() {
    return "synthetic-seed" + seed + "-n" + count;
  }

  @Override
  public String provenance() {
    return "Synthetic: self-authored name lists and rule-based mutations (seed "
        + seed
        + "). Labels come from the mutation rules, not human review.";
  }

  @Override
  public List<LabeledPair> pairs() {
    return pairs;
  }

  // ---------------------------------------------------------------------------------------------

  private List<LabeledPair> generate() {
    SplittableRandom r = new SplittableRandom(seed);
    List<LabeledPair> out = new ArrayList<>(count);
    while (out.size() < count) {
      boolean business = r.nextDouble() < 0.30;
      double roll = r.nextDouble();
      String id = "S" + (out.size() + 1);
      LabeledPair pair = business ? business(id, r, roll) : person(id, r, roll);
      if (pair != null) {
        out.add(pair);
      }
    }
    return out;
  }

  private record Person(String given, String middle, String surname, String origin) {
    String full() {
      return middle.isEmpty() ? given + " " + surname : given + " " + middle + " " + surname;
    }
  }

  private Person randomPerson(SplittableRandom r) {
    String origin = pick(origins, r);
    String given = pick(corpus.givenByOrigin.get(origin), r);
    String surnameOrigin = r.nextDouble() < 0.85 ? origin : pick(origins, r);
    String surname = pick(corpus.surnameByOrigin.get(surnameOrigin), r);
    String middle = "";
    if (r.nextDouble() < 0.30) {
      middle = pick(corpus.givenByOrigin.get(origin), r);
      if (middle.equals(given)) {
        middle = "";
      }
    }
    return new Person(given, middle, surname, origin);
  }

  private LabeledPair person(String id, SplittableRandom r, double roll) {
    Person p = randomPerson(r);
    String registered = p.full();
    String submitted;
    String category;
    Expectation expectation;
    if (roll < 0.40) {
      expectation = Expectation.MATCH_REQUIRED;
      switch (r.nextInt(6)) {
        case 0 -> {
          submitted = registered.toUpperCase(Locale.ROOT);
          category = "case";
        }
        case 1 -> {
          submitted = registered.toLowerCase(Locale.ROOT);
          category = "case";
        }
        case 2 -> {
          submitted = "  " + registered.replace(" ", "   ") + " ";
          category = "whitespace";
        }
        case 3 -> {
          submitted = pick(List.of(HONORIFICS), r) + " " + registered;
          category = "honorific";
        }
        case 4 -> {
          if (!p.surname().contains("-")) {
            return null;
          }
          submitted = registered.replace('-', ' ');
          category = "hyphen-as-space";
        }
        default -> {
          submitted = stripAccents(registered);
          category = "diacritics";
          if (submitted == null) {
            return null;
          }
        }
      }
    } else if (roll < 0.65) {
      expectation = Expectation.MATCH_OR_CLOSE;
      switch (r.nextInt(7)) {
        case 0 -> {
          String typo = typo(p.surname(), r);
          if (typo == null) {
            return null;
          }
          submitted = new Person(p.given(), p.middle(), typo, p.origin()).full();
          category = "typo-surname";
        }
        case 1 -> {
          String typo = typo(p.given(), r);
          if (typo == null) {
            return null;
          }
          submitted = new Person(typo, p.middle(), p.surname(), p.origin()).full();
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
        case 6 -> {
          if (!p.surname().contains("-")) {
            return null;
          }
          int dash = p.surname().indexOf('-');
          String half =
              r.nextBoolean() ? p.surname().substring(0, dash) : p.surname().substring(dash + 1);
          submitted = p.given() + " " + half;
          category = "compound-partial";
        }
        default -> {
          if (r.nextBoolean()) {
            submitted = p.surname() + " " + p.given();
            category = "word-order";
          } else {
            String partner = pick(corpus.givenByOrigin.get(p.origin()), r);
            if (partner.equals(p.given())) {
              return null;
            }
            registered = p.given() + " " + p.surname() + " & " + partner + " " + p.surname();
            submitted = p.given() + " " + p.surname();
            category = "joint-holder";
          }
        }
      }
    } else if (roll < 0.90) {
      expectation = Expectation.NEVER_MATCH;
      switch (r.nextInt(3)) {
        case 0 -> {
          String other = differentGiven(p.given(), r);
          if (other == null) {
            return null;
          }
          registered = p.given() + " " + p.surname();
          submitted = other + " " + p.surname();
          category = "different-first-name";
        }
        case 1 -> {
          String other = pick(corpus.surnameByOrigin.get(pick(origins, r)), r);
          if (other.charAt(0) == p.surname().charAt(0)) {
            return null;
          }
          registered = p.given() + " " + p.surname();
          submitted = p.given() + " " + other;
          category = "different-surname";
        }
        default -> {
          Person other = randomPerson(r);
          if (other.given().charAt(0) == p.given().charAt(0)
              || other.surname().charAt(0) == p.surname().charAt(0)) {
            return null;
          }
          submitted = other.full();
          category = "unrelated-person";
        }
      }
    } else {
      expectation = Expectation.NO_MATCH_REQUIRED;
      submitted = spoof(registered, r);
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
        "GB",
        expectation,
        category,
        p.origin(),
        SOURCE);
  }

  private LabeledPair business(String id, SplittableRandom r, double roll) {
    String word;
    String type;
    if (r.nextDouble() < 0.15) {
      word = pick(corpus.surnameByOrigin.get("BRITISH_IRISH"), r) + " &";
      type = pick(List.of("Sons", "Partners", "Co"), r);
    } else {
      word = pick(corpus.distinctiveWords, r);
      type = pick(corpus.descriptorWords, r);
    }
    boolean ampersand = word.endsWith("&");
    String legal = r.nextDouble() < 0.85 ? pick(List.of(LEGAL_FORMS), r) : "";
    String core = word + " " + type;
    String registered = legal.isEmpty() ? core : core + " " + legal;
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
          if (legal.isEmpty()) {
            return null;
          }
          String swapped = legal.equals("Ltd") ? "Limited" : legal.equals("Limited") ? "Ltd" : null;
          if (swapped == null) {
            return null;
          }
          submitted = core + " " + swapped;
          category = "legal-form-variant";
        }
        case 3 -> {
          if (legal.isEmpty()) {
            return null;
          }
          submitted = core;
          category = "legal-form-dropped";
        }
        default -> {
          submitted = "The " + registered;
          category = "the-prefix";
        }
      }
    } else if (roll < 0.65) {
      expectation = Expectation.MATCH_OR_CLOSE;
      switch (r.nextInt(3)) {
        case 0 -> {
          String abbreviation = abbreviationFor(type);
          if (abbreviation == null) {
            return null;
          }
          submitted = word + " " + abbreviation + (legal.isEmpty() ? "" : " " + legal);
          category = "abbreviation";
        }
        case 1 -> {
          String target = ampersand ? type : word;
          String typo = typo(target, r);
          if (typo == null) {
            return null;
          }
          String w = ampersand ? word : typo;
          String t = ampersand ? typo : type;
          submitted = w + " " + t + (legal.isEmpty() ? "" : " " + legal);
          category = "typo";
        }
        default -> {
          if (!ampersand) {
            return null;
          }
          submitted = registered.replace("&", "and");
          category = "ampersand";
        }
      }
    } else if (roll < 0.90) {
      expectation = Expectation.NEVER_MATCH;
      switch (r.nextInt(4)) {
        case 0 -> {
          String other = pick(corpus.distinctiveWords, r);
          if (ampersand || other.charAt(0) == word.charAt(0)) {
            return null;
          }
          submitted = other + " " + type + (legal.isEmpty() ? "" : " " + legal);
          category = "different-name";
        }
        case 1 -> {
          String other = pick(corpus.descriptorWords, r);
          if (other.charAt(0) == type.charAt(0)) {
            return null;
          }
          submitted = word + " " + other + (legal.isEmpty() ? "" : " " + legal);
          category = "different-descriptor";
        }
        case 2 -> {
          submitted =
              core + " " + pick(List.of(STUFFING), r) + (legal.isEmpty() ? "" : " " + legal);
          category = "suffix-stuffing";
        }
        default -> {
          if (!legal.equals("Ltd") && !legal.equals("Limited")) {
            return null;
          }
          submitted = core + " " + pick(List.of("PLC", "LLP"), r);
          category = "different-legal-form";
        }
      }
    } else {
      expectation = Expectation.NO_MATCH_REQUIRED;
      submitted = spoof(registered, r);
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
        "GB",
        expectation,
        category,
        BUSINESS_ORIGIN,
        SOURCE);
  }

  // --- mutation helpers ------------------------------------------------------------------------

  private static <T> T pick(List<T> list, SplittableRandom r) {
    return list.get(r.nextInt(list.size()));
  }

  /** One keyboard-style error: swap, delete, duplicate or neighbour substitution. */
  private static String typo(String s, SplittableRandom r) {
    if (s.length() < 5) {
      return null;
    }
    for (int attempt = 0; attempt < 10; attempt++) {
      int i = 1 + r.nextInt(s.length() - 2);
      char c = s.charAt(i);
      String result;
      switch (r.nextInt(4)) {
        case 0 -> {
          char next = s.charAt(i + 1);
          result = s.substring(0, i) + next + c + s.substring(i + 2);
        }
        case 1 -> result = s.substring(0, i) + s.substring(i + 1);
        case 2 -> result = s.substring(0, i) + c + s.substring(i);
        default -> {
          String neighbours = KEYBOARD_NEIGHBOURS.get(Character.toLowerCase(c));
          if (neighbours == null) {
            continue;
          }
          char replacement = neighbours.charAt(r.nextInt(neighbours.length()));
          result =
              s.substring(0, i)
                  + (Character.isUpperCase(c) ? Character.toUpperCase(replacement) : replacement)
                  + s.substring(i + 1);
        }
      }
      if (!result.equals(s) && !result.contains(" ") && !s.contains(" ")) {
        return result;
      }
    }
    return null;
  }

  private static String stripAccents(String s) {
    String decomposed = Normalizer.normalize(s, Normalizer.Form.NFD);
    String stripped =
        decomposed
            .replaceAll("\\p{M}", "")
            .replace((char) 0x142, 'l')
            .replace((char) 0x141, 'L')
            .replace((char) 0xf8, 'o')
            .replace((char) 0xd8, 'O');
    return stripped.equals(s) ? null : stripped;
  }

  private String nicknameFor(String given, SplittableRandom r) {
    List<String> candidates = new ArrayList<>();
    for (String[] pair : corpus.nicknames) {
      if (pair[0].equalsIgnoreCase(given)) {
        candidates.add(pair[1]);
      } else if (pair[1].equalsIgnoreCase(given)) {
        candidates.add(pair[0]);
      }
    }
    return candidates.isEmpty() ? null : pick(candidates, r);
  }

  private String differentGiven(String given, SplittableRandom r) {
    if (r.nextDouble() < 0.4) {
      for (String[] pair : corpus.confusableGivenNames) {
        if (pair[0].equalsIgnoreCase(given)) {
          return pair[1];
        }
        if (pair[1].equalsIgnoreCase(given)) {
          return pair[0];
        }
      }
    }
    String other = pick(corpus.givenByOrigin.get(pick(origins, r)), r);
    return other.charAt(0) == given.charAt(0) ? null : other;
  }

  private static String abbreviationFor(String type) {
    for (String[] pair : ABBREVIATIONS) {
      if (pair[0].equals(type)) {
        return pair[1];
      }
    }
    return null;
  }

  /** Replaces one letter with a lookalike: l to capital I, o to zero, a or e to Cyrillic. */
  private static String spoof(String name, SplittableRandom r) {
    List<int[]> options = new ArrayList<>();
    for (int i = 1; i < name.length(); i++) {
      char c = name.charAt(i);
      if (c == 'l' || c == 'o' || c == 'a' || c == 'e') {
        options.add(new int[] {i});
      }
    }
    if (options.isEmpty()) {
      return null;
    }
    int i = pick(options, r)[0];
    char c = name.charAt(i);
    String replacement =
        switch (c) {
          case 'l' -> "I";
          case 'o' -> "0";
          case 'a' -> CYRILLIC_A;
          default -> CYRILLIC_E;
        };
    return name.substring(0, i) + replacement + name.substring(i + 1);
  }
}
