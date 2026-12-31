package com.khatechlabs.payeematch.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Country-specific naming data: honorifics, legal forms, nicknames, abbreviations and trading-name
 * markers. Packs are plain text resources under {@code payeematch/rules/<id>/}. The {@code uk} and
 * {@code eu} packs ship inside this module; your own packs live in your application and can build
 * on them.
 *
 * <p>Files (all optional except {@code pack.properties}): {@code honorifics.txt}, {@code
 * noise-words.txt}, {@code trading-markers.txt}, {@code joint-words.txt} (words joining the holders
 * of a joint account besides "and"; one entry per line), {@code legal-forms.csv}
 * (canonical,variant,...), {@code leading-legal-forms.txt} (the legal forms that may also stand before
 * the name; one per line), {@code nicknames.csv} and {@code abbreviations.csv}
 * (canonical,variant,...), and {@code surname-endings.csv} (the endings of one surname's male and
 * female forms, such as {@code -,ova} for Novák and Nováková, where {@code -} is no ending). Lines
 * starting with {@code #} are comments.
 *
 * <p>A pack may set {@code extends=<id>} in {@code pack.properties} to build on another pack, or
 * {@code extends=<id>,<id>} to build on several, which are read in the order given. It then lists
 * only its own entries, plus optional removal files named like {@code nicknames.remove.csv} or
 * {@code honorifics.remove.txt}.
 *
 * @author Navjyot Joshi
 */
public final class RulePack {

  /** A legal-form suffix: canonical key and one of its spellings as normalised tokens. */
  record LegalForm(String canonical, List<String> tokens) {
  }

  private static final String BASE = "payeematch/rules/";
  private static final String DEFAULT_JOINT_WORD = "and";

  /** Fewest letters a surname keeps once its ending is taken off, for the endings rule. */
  private static final int MIN_SURNAME_STEM = 3;

  private final String id;
  private final String version;
  private final Set<String> countries;
  private final Set<String> honorifics;
  private final Set<String> noiseWords;
  private final List<LegalForm> legalForms;
  private final List<LegalForm> leadingLegalForms;
  private final Map<String, Set<String>> nicknames;
  private final Map<String, String> abbreviations;
  private final Pattern tradingMarker;
  private final List<String> jointWords;
  private final Pattern jointPattern;
  private final List<List<String>> surnameEndings;

  private RulePack(String id, String version, Set<String> countries, Set<String> honorifics, Set<String> noiseWords, List<LegalForm> legalForms, List<LegalForm> leadingLegalForms,
      Map<String, Set<String>> nicknames, Map<String, String> abbreviations, Pattern tradingMarker, List<String> jointWords, List<List<String>> surnameEndings) {
    this.id = id;
    this.version = version;
    this.countries = countries;
    this.honorifics = honorifics;
    this.noiseWords = noiseWords;
    this.legalForms = legalForms;
    this.leadingLegalForms = leadingLegalForms;
    this.nicknames = nicknames;
    this.abbreviations = abbreviations;
    this.tradingMarker = tradingMarker;
    this.jointWords = jointWords;
    this.surnameEndings = surnameEndings;
    StringBuilder alt = new StringBuilder("&");
    for (String word : jointWords) {
      alt.append('|').append(Pattern.quote(word));
    }
    this.jointPattern = Pattern.compile("\\s+(?:" + alt + ")\\s+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  }

  /** A pack with no country data: only normalisation and scoring apply. */
  public static RulePack generic() {
    return new RulePack("generic", "0", Set.of(), Set.of(), Set.of(), List.of(), List.of(), Map.of(), Map.of(), null, List.of(DEFAULT_JOINT_WORD), List.of());
  }

  /** Loads a pack from the classpath using the context class loader. */
  public static RulePack classpath(String id) {
    ClassLoader cl = Thread.currentThread().getContextClassLoader();
    return classpath(id, cl != null ? cl : RulePack.class.getClassLoader());
  }

  /**
   * Loads a pack from the given class loader. A pack that names a parent in {@code extends} starts
   * from the parent's entries, drops the ones listed in its {@code .remove} files, then adds its
   * own.
   *
   * @throws IllegalArgumentException if a pack is missing, packs extend each other in a circle, a
   *     removal names an entry that does not exist, or an entry is ambiguous after merging
   */
  public static RulePack classpath(String id, ClassLoader loader) {
    return load(List.of(id), loader);
  }

  /**
   * Combines several packs from the classpath, read in the order given, as if one pack extended all
   * of them. A later pack adds to the earlier ones and its removal files apply to what was read
   * before it. The countries of the result are those of all the packs.
   *
   * @throws IllegalArgumentException as for {@link #classpath(String)}
   */
  public static RulePack classpath(String first, String second, String... more) {
    ClassLoader cl = Thread.currentThread().getContextClassLoader();
    List<String> ids = new ArrayList<>(List.of(first, second));
    ids.addAll(List.of(more));
    return load(ids, cl != null ? cl : RulePack.class.getClassLoader());
  }

  /** Entries collected across a pack and its parents. Groups map a canonical to its variants. */
  private static final class Data {
    // The loaded pack's version first, then each parent as id@version.
    final List<String> versions = new ArrayList<>();
    // The countries of each pack read so far, so a pack named twice (a shared parent) is read once.
    final Map<String, Set<String>> packCountries = new HashMap<>();
    final Set<String> honorifics = new HashSet<>();
    final Set<String> noiseWords = new HashSet<>();
    final Set<String> tradingMarkers = new LinkedHashSet<>();
    final Set<String> jointWords = new LinkedHashSet<>(List.of(DEFAULT_JOINT_WORD));
    final Map<String, Set<String>> legalForms = new LinkedHashMap<>();
    final Map<String, Set<String>> nicknames = new LinkedHashMap<>();
    final Map<String, Set<String>> abbreviations = new LinkedHashMap<>();
    final Set<String> leadingLegalForms = new LinkedHashSet<>();
    final Set<List<String>> surnameEndings = new LinkedHashSet<>();
  }

  /** Pack identifier, for example {@code uk}. */
  public String id() {
    return id;
  }

  /** Pack version; for an extending pack it also names each parent, as in {@code 1+uk@0.1.0}. */
  public String version() {
    return version;
  }

  /** Upper-case ISO country codes this pack serves. */
  public Set<String> countries() {
    return countries;
  }

  /** Identifier recorded in every result for audit reproducibility, for example {@code uk@1}. */
  String ruleSetVersion() {
    return id + "@" + version;
  }

  boolean isHonorific(String normToken) {
    return honorifics.contains(normToken);
  }

  boolean isNoiseWord(String normToken) {
    return noiseWords.contains(normToken);
  }

  List<LegalForm> legalForms() {
    return legalForms;
  }

  /** The legal forms that may also stand before the name, longest first. */
  List<LegalForm> leadingLegalForms() {
    return leadingLegalForms;
  }

  /**
   * True when both names are known and share at least one nickname group (Harry: Henry, Harold).
   */
  boolean sharesNicknameGroup(String a, String b) {
    Set<String> groupsA = nicknames.get(a);
    Set<String> groupsB = nicknames.get(b);
    if (groupsA == null || groupsB == null) {
      return false;
    }
    for (String group : groupsA) {
      if (groupsB.contains(group)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether two folded words are forms of one surname under the pack's {@code surname-endings.csv}:
   * Novák and Nováková, Novotný and Novotná, Kazlauskas and Kazlauskienė. Both share everything but
   * the ending, and at least three letters.
   */
  boolean areSurnameForms(String a, String b) {
    if (a.equals(b)) {
      return false;
    }
    for (List<String> group : surnameEndings) {
      for (String ea : group) {
        int stem = a.length() - ea.length();
        if (stem < MIN_SURNAME_STEM || !a.endsWith(ea)) {
          continue;
        }
        for (String eb : group) {
          if (!eb.equals(ea) && b.length() == stem + eb.length() && b.endsWith(eb) && b.regionMatches(0, a, 0, stem)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  String abbreviationCanonical(String normToken) {
    return abbreviations.getOrDefault(normToken, normToken);
  }

  /** Pattern matching a trading-name marker such as "t/a", or null if the pack has none. */
  Pattern tradingMarker() {
    return tradingMarker;
  }

  /**
   * Pattern matching the word that joins the holders of a joint account, with the spaces around it:
   * an ampersand, "and", or a word from the pack's {@code joint-words.txt} ("et", "und").
   */
  Pattern jointPattern() {
    return jointPattern;
  }

  /**
   * Cheap test that lets names without an ampersand or any joining word skip the joint-holder
   * pattern. It may answer true for a name that has no joint holders.
   */
  boolean mayContainJoint(String name) {
    if (name.indexOf('&') >= 0) {
      return true;
    }
    for (String word : jointWords) {
      int last = name.length() - word.length();
      for (int i = 0; i <= last; i++) {
        if (name.regionMatches(true, i, word, 0, word.length())) {
          return true;
        }
      }
    }
    return false;
  }

  private static RulePack load(List<String> ids, ClassLoader loader) {
    Data data = new Data();
    Set<String> countries = new HashSet<>();
    for (String id : ids) {
      countries.addAll(read(id, loader, data, new LinkedHashSet<>(), ids.size() == 1));
    }

    List<LegalForm> forms = new ArrayList<>();
    flatten(data.legalForms, "legal form").forEach((variant, canonical) -> forms.add(new LegalForm(canonical, List.of(variant.split(" ")))));
    forms.sort(Comparator.comparingInt((LegalForm f) -> f.tokens().size()).reversed());
    Set<String> mayLead = new HashSet<>();
    data.leadingLegalForms.forEach(form -> mayLead.add(String.join(" ", TextNormalizer.normalizedTokens(form))));
    List<LegalForm> leading = forms.stream().filter(form -> mayLead.contains(String.join(" ", form.tokens()))).toList();

    StringBuilder alt = new StringBuilder();
    for (String marker : data.tradingMarkers) {
      if (alt.length() > 0) {
        alt.append('|');
      }
      alt.append(Pattern.quote(marker));
    }
    Pattern trading = alt.length() == 0 ? null : Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + alt + ")(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    return new RulePack(String.join("+", ids), String.join("+", data.versions), Collections.unmodifiableSet(countries), Collections.unmodifiableSet(data.honorifics),
        Collections.unmodifiableSet(data.noiseWords), List.copyOf(forms), leading, Map.copyOf(overlapping(data.nicknames)), Collections.unmodifiableMap(flatten(data.abbreviations, "abbreviation")),
        trading, List.copyOf(data.jointWords), List.copyOf(data.surnameEndings));
  }

  /**
   * Reads a pack and its parents into {@code data} and returns the countries of the pack. A pack
   * that is already read (a parent shared by two packs) is not read again.
   */
  private static Set<String> read(String id, ClassLoader loader, Data data, Set<String> seen, boolean root) {
    if (!seen.add(id)) {
      throw new IllegalArgumentException("Rule packs extend each other in a circle: " + seen);
    }
    try {
      Set<String> done = data.packCountries.get(id);
      return done != null ? done : readPack(id, loader, data, seen, root);
    } finally {
      seen.remove(id);
    }
  }

  private static Set<String> readPack(String id, ClassLoader loader, Data data, Set<String> seen, boolean root) {
    String dir = BASE + id + "/";
    Properties props = new Properties();
    try (InputStream in = loader.getResourceAsStream(dir + "pack.properties")) {
      if (in == null) {
        throw new IllegalArgumentException("Rule pack not found on classpath: " + id);
      }
      props.load(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }

    // Parents are read in the order given; a pack after another adds to it.
    Set<String> inherited = new HashSet<>();
    for (String parent : columns(props.getProperty("extends", ""))) {
      inherited.addAll(read(parent, loader, data, seen, false));
    }
    String version = props.getProperty("version", "0").strip();
    // A single requested pack shows its own version first, so that the result reads
    // acme@1+uk@0.1.0.
    data.versions.add(0, root ? version : id + "@" + version);
    // A pack that declares no countries keeps those of its parents.
    List<String> declared = columns(props.getProperty("countries", ""));
    Set<String> countries = new HashSet<>(inherited);
    if (!declared.isEmpty()) {
      countries.clear();
      declared.forEach(c -> countries.add(c.toUpperCase(Locale.ROOT)));
    }
    data.packCountries.put(id, countries);

    mergeWords(data.honorifics, loader, dir + "honorifics");
    mergeWords(data.noiseWords, loader, dir + "noise-words");
    mergeMarkers(data.tradingMarkers, loader, dir + "trading-markers");
    mergeMarkers(data.jointWords, loader, dir + "joint-words");
    mergeGroups(data.legalForms, loader, dir + "legal-forms");
    mergeMarkers(data.leadingLegalForms, loader, dir + "leading-legal-forms");
    mergeGroups(data.nicknames, loader, dir + "nicknames");
    mergeGroups(data.abbreviations, loader, dir + "abbreviations");
    mergeEndings(data.surnameEndings, loader, dir + "surname-endings");
    return countries;
  }

  /** Applies a surname-endings file and its removals; a removal line repeats a whole line. */
  private static void mergeEndings(Set<List<String>> groups, ClassLoader loader, String path) {
    String removals = path + ".remove.csv";
    for (String line : lines(loader, removals)) {
      if (!groups.remove(endings(line))) {
        throw unknownRemoval(removals, line);
      }
    }
    for (String line : lines(loader, path + ".csv")) {
      groups.add(endings(line));
    }
  }

  /** One line of surname endings, folded; {@code -} stands for no ending. */
  private static List<String> endings(String line) {
    List<String> out = new ArrayList<>();
    for (String col : columns(line)) {
      String ending = col.equals("-") ? "" : TextNormalizer.fold(TextNormalizer.lower(col));
      if (!col.equals("-") && !ending.chars().allMatch(c -> c >= 'a' && c <= 'z')) {
        throw new IllegalArgumentException("A surname ending must be letters or '-': " + line);
      }
      if (!out.contains(ending)) {
        out.add(ending);
      }
    }
    if (out.size() < 2) {
      throw new IllegalArgumentException("Surname endings need at least two forms: " + line);
    }
    return List.copyOf(out);
  }

  private static void mergeWords(Set<String> words, ClassLoader loader, String path) {
    for (String line : lines(loader, path + ".remove.txt")) {
      for (String word : TextNormalizer.normalizedTokens(line)) {
        if (!words.remove(word)) {
          throw unknownRemoval(path + ".remove.txt", word);
        }
      }
    }
    for (String line : lines(loader, path + ".txt")) {
      words.addAll(TextNormalizer.normalizedTokens(line));
    }
  }

  private static void mergeMarkers(Set<String> markers, ClassLoader loader, String path) {
    for (String line : lines(loader, path + ".remove.txt")) {
      if (!markers.remove(line.toLowerCase(Locale.ROOT))) {
        throw unknownRemoval(path + ".remove.txt", line);
      }
    }
    for (String line : lines(loader, path + ".txt")) {
      markers.add(line.toLowerCase(Locale.ROOT));
    }
  }

  /**
   * Applies one group file and its removals. A removal line naming only the canonical drops the
   * whole group; otherwise it drops the listed variants from that group.
   */
  private static void mergeGroups(Map<String, Set<String>> groups, ClassLoader loader, String path) {
    String removals = path + ".remove.csv";
    for (String line : lines(loader, removals)) {
      List<String> cols = normalizedColumns(line);
      String canonical = cols.get(0);
      Set<String> variants = groups.get(canonical);
      if (variants == null) {
        throw unknownRemoval(removals, canonical);
      }
      if (cols.size() == 1) {
        groups.remove(canonical);
        continue;
      }
      for (String variant : cols.subList(1, cols.size())) {
        if (!variants.remove(variant)) {
          throw unknownRemoval(removals, canonical + "," + variant);
        }
      }
    }
    for (String line : lines(loader, path + ".csv")) {
      List<String> cols = normalizedColumns(line);
      groups.computeIfAbsent(cols.get(0), k -> new LinkedHashSet<>()).addAll(cols);
    }
  }

  private static IllegalArgumentException unknownRemoval(String file, String entry) {
    return new IllegalArgumentException(file + " removes an entry that does not exist: " + entry);
  }

  private static List<String> normalizedColumns(String line) {
    List<String> out = new ArrayList<>();
    for (String col : columns(line)) {
      String normalized = String.join(" ", TextNormalizer.normalizedTokens(col));
      if (!normalized.isEmpty()) {
        out.add(normalized);
      }
    }
    if (out.isEmpty()) {
      throw new IllegalArgumentException("Rule line has no words: " + line);
    }
    return out;
  }

  private static List<String> lines(ClassLoader loader, String path) {
    List<String> out = new ArrayList<>();
    try (InputStream in = loader.getResourceAsStream(path)) {
      if (in == null) {
        return out;
      }
      BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
      String line = reader.readLine();
      while (line != null) {
        String t = line.strip();
        if (!t.isEmpty() && !t.startsWith("#")) {
          out.add(t);
        }
        line = reader.readLine();
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }

  private static List<String> columns(String line) {
    List<String> cols = new ArrayList<>();
    int start = 0;
    while (true) {
      int comma = line.indexOf(',', start);
      String col = (comma < 0 ? line.substring(start) : line.substring(start, comma)).strip();
      if (!col.isEmpty()) {
        cols.add(col);
      }
      if (comma < 0) {
        return cols;
      }
      start = comma + 1;
    }
  }

  /**
   * Builds variant to groups map for nicknames. A short form may legitimately belong to several
   * formal names (Harry is Henry and Harold), so overlap is allowed.
   */
  private static Map<String, Set<String>> overlapping(Map<String, Set<String>> groups) {
    Map<String, Set<String>> map = new HashMap<>();
    groups.forEach((canonical, variants) -> variants.forEach(v -> map.computeIfAbsent(v, k -> new HashSet<>()).add(canonical)));
    return map;
  }

  /** Builds variant to canonical map; a variant claimed by two canonicals is a pack error. */
  private static Map<String, String> flatten(Map<String, Set<String>> groups, String what) {
    Map<String, String> map = new LinkedHashMap<>();
    groups.forEach((canonical, variants) -> {
      for (String variant : variants) {
        String previous = map.put(variant, canonical);
        if (previous != null && !previous.equals(canonical)) {
          throw new IllegalArgumentException("Ambiguous " + what + " entry '" + variant + "': " + previous + " vs " + canonical);
        }
      }
    });
    return map;
  }

  @Override
  public String toString() {
    return "RulePack[" + ruleSetVersion() + "]";
  }
}
