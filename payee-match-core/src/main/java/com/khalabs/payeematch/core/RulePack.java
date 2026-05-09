package com.khalabs.payeematch.core;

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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Country-specific naming data: honorifics, legal forms, nicknames, abbreviations and trading-name
 * markers. Packs are plain text resources under {@code payeematch/rules/<id>/} so they can be
 * versioned and released separately from the engine.
 *
 * <p>Files (all optional except {@code pack.properties}): {@code honorifics.txt}, {@code
 * noise-words.txt}, {@code trading-markers.txt} (one entry per line), {@code legal-forms.csv}
 * (canonical,variant,...), {@code nicknames.csv} and {@code abbreviations.csv}
 * (canonical,variant,...). Lines starting with {@code #} are comments.
 *
 * @author Navjyot Joshi
 */
public final class RulePack {

  /** A legal-form suffix: canonical key and one of its spellings as normalised tokens. */
  record LegalForm(String canonical, List<String> tokens) {}

  private static final String BASE = "payeematch/rules/";

  private final String id;
  private final String version;
  private final Set<String> countries;
  private final Set<String> honorifics;
  private final Set<String> noiseWords;
  private final List<LegalForm> legalForms;
  private final Map<String, Set<String>> nicknames;
  private final Map<String, String> abbreviations;
  private final Pattern tradingMarker;

  private RulePack(
      String id,
      String version,
      Set<String> countries,
      Set<String> honorifics,
      Set<String> noiseWords,
      List<LegalForm> legalForms,
      Map<String, Set<String>> nicknames,
      Map<String, String> abbreviations,
      Pattern tradingMarker) {
    this.id = id;
    this.version = version;
    this.countries = countries;
    this.honorifics = honorifics;
    this.noiseWords = noiseWords;
    this.legalForms = legalForms;
    this.nicknames = nicknames;
    this.abbreviations = abbreviations;
    this.tradingMarker = tradingMarker;
  }

  /** A pack with no country data: only normalisation and scoring apply. */
  public static RulePack generic() {
    return new RulePack(
        "generic", "0", Set.of(), Set.of(), Set.of(), List.of(), Map.of(), Map.of(), null);
  }

  /** Loads a pack from the classpath using the context class loader. */
  public static RulePack classpath(String id) {
    ClassLoader cl = Thread.currentThread().getContextClassLoader();
    return classpath(id, cl != null ? cl : RulePack.class.getClassLoader());
  }

  /** Loads a pack from the given class loader. */
  public static RulePack classpath(String id, ClassLoader loader) {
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
    String version = props.getProperty("version", "0");
    Set<String> countries = new HashSet<>();
    for (String c : columns(props.getProperty("countries", ""))) {
      if (!c.isBlank()) {
        countries.add(c.trim().toUpperCase(Locale.ROOT));
      }
    }

    Set<String> honorifics = new HashSet<>();
    for (String line : lines(loader, dir + "honorifics.txt")) {
      honorifics.addAll(TextNormalizer.normalizedTokens(line));
    }
    Set<String> noise = new HashSet<>();
    for (String line : lines(loader, dir + "noise-words.txt")) {
      noise.addAll(TextNormalizer.normalizedTokens(line));
    }

    List<LegalForm> forms = new ArrayList<>();
    for (String line : lines(loader, dir + "legal-forms.csv")) {
      List<String> cols = columns(line);
      String canonical = cols.get(0);
      for (String variant : cols) {
        List<String> tokens = TextNormalizer.normalizedTokens(variant);
        if (!tokens.isEmpty()) {
          forms.add(new LegalForm(canonical, List.copyOf(tokens)));
        }
      }
    }
    forms.sort(Comparator.comparingInt((LegalForm f) -> f.tokens().size()).reversed());

    Map<String, Set<String>> nicknames = overlappingGroups(lines(loader, dir + "nicknames.csv"));
    Map<String, String> abbreviations =
        groups(lines(loader, dir + "abbreviations.csv"), "abbreviations");

    StringBuilder alt = new StringBuilder();
    for (String marker : lines(loader, dir + "trading-markers.txt")) {
      if (alt.length() > 0) {
        alt.append('|');
      }
      alt.append(Pattern.quote(marker.trim()));
    }
    Pattern trading =
        alt.length() == 0
            ? null
            : Pattern.compile(
                "(?<![\\p{L}\\p{N}])(?:" + alt + ")(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    return new RulePack(
        id,
        version,
        Collections.unmodifiableSet(countries),
        Collections.unmodifiableSet(honorifics),
        Collections.unmodifiableSet(noise),
        List.copyOf(forms),
        Map.copyOf(nicknames),
        Collections.unmodifiableMap(abbreviations),
        trading);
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
  private static Map<String, Set<String>> overlappingGroups(List<String> lines) {
    Map<String, Set<String>> map = new HashMap<>();
    for (String line : lines) {
      List<String> cols = columns(line);
      String group = String.join(" ", TextNormalizer.normalizedTokens(cols.get(0)));
      for (String variant : cols) {
        String key = String.join(" ", TextNormalizer.normalizedTokens(variant));
        map.computeIfAbsent(key, k -> new HashSet<>()).add(group);
      }
    }
    return map;
  }

  /** Builds variant to canonical map; a variant claimed by two canonicals is a pack error. */
  private static Map<String, String> groups(List<String> lines, String what) {
    Map<String, String> map = new HashMap<>();
    for (String line : lines) {
      List<String> cols = columns(line);
      String canonical = String.join(" ", TextNormalizer.normalizedTokens(cols.get(0)));
      for (String variant : cols) {
        String key = String.join(" ", TextNormalizer.normalizedTokens(variant));
        String previous = map.put(key, canonical);
        if (previous != null && !previous.equals(canonical)) {
          throw new IllegalArgumentException(
              "Ambiguous " + what + " entry '" + key + "': " + previous + " vs " + canonical);
        }
      }
    }
    return map;
  }

  /** Pack identifier, for example {@code uk}. */
  public String id() {
    return id;
  }

  /** Pack version. */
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

  String abbreviationCanonical(String normToken) {
    return abbreviations.getOrDefault(normToken, normToken);
  }

  /** Pattern matching a trading-name marker such as "t/a", or null if the pack has none. */
  Pattern tradingMarker() {
    return tradingMarker;
  }

  @Override
  public String toString() {
    return "RulePack[" + ruleSetVersion() + "]";
  }
}
