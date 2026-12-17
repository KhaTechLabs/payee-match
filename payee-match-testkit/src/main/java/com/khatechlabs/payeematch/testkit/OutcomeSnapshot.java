package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * A recorded copy of a matcher's exact answers to a fixed list of name pairs, used to pin
 * behaviour: any later difference in outcome, score, reason codes, disclosed name or rule set
 * version shows up pair by pair, even when the aggregate accuracy figures hardly move.
 *
 * <p>The file is self-contained: it holds the inputs as well as the answers, so it keeps working
 * when the datasets it was built from change. Each pair is answered twice, once with its labelled
 * account type and once with {@link AccountType#UNKNOWN}.
 *
 * <p>Format: UTF-8, one tab-separated line per pair, {@code #} lines are comments. The columns are
 * id, account type, country, submitted name, registered name, the answer and the answer with an
 * unknown account type ({@code =} when the two are the same). An answer reads {@code OUTCOME score
 * REASON,REASON}, followed by {@code -> name} when a name is disclosed. The rule set version is
 * kept in a {@code # ruleSet:} comment line.
 *
 * @author Navjyot Joshi
 */
public final class OutcomeSnapshot {

  private static final String RULE_SET = "# ruleSet: ";
  private static final String SAME = "=";

  /**
   * One recorded pair.
   *
   * @param id the pair's id from its dataset
   * @param type the labelled account type
   * @param country the country code
   * @param submitted the name typed by the payer
   * @param registered the name held by the payee's bank
   * @param answer the recorded answer with the labelled account type
   * @param unknownAnswer the recorded answer with an unknown account type
   */
  public record Entry(
      String id,
      AccountType type,
      String country,
      String submitted,
      String registered,
      String answer,
      String unknownAnswer) {}

  private final String ruleSetVersion;
  private final List<Entry> entries;

  private OutcomeSnapshot(String ruleSetVersion, List<Entry> entries) {
    this.ruleSetVersion = ruleSetVersion;
    this.entries = List.copyOf(entries);
  }

  /** The rule set version the answers were recorded with. */
  public String ruleSetVersion() {
    return ruleSetVersion;
  }

  /** The recorded pairs, in file order. */
  public List<Entry> entries() {
    return entries;
  }

  /** Records {@code matcher}'s answers to {@code pairs}. */
  public static OutcomeSnapshot record(PayeeMatcher matcher, List<LabeledPair> pairs) {
    List<Entry> out = new ArrayList<>(pairs.size());
    String version = null;
    for (LabeledPair p : pairs) {
      for (String field : List.of(p.id(), p.country(), p.submitted(), p.registered())) {
        if (field.indexOf('\t') >= 0 || field.indexOf('\n') >= 0 || field.indexOf('\r') >= 0) {
          throw new IllegalArgumentException("tab or line break in pair " + p.id());
        }
      }
      MatchResult labelled = answer(matcher, p.submitted(), p.registered(), p.type(), p.country());
      MatchResult unknown =
          answer(matcher, p.submitted(), p.registered(), AccountType.UNKNOWN, p.country());
      version = labelled.ruleSetVersion();
      String a = describe(labelled);
      String u = describe(unknown);
      out.add(
          new Entry(
              p.id(),
              p.type(),
              p.country(),
              p.submitted(),
              p.registered(),
              a,
              u.equals(a) ? SAME : u));
    }
    return new OutcomeSnapshot(version == null ? "" : version, out);
  }

  /**
   * Answers every recorded pair again with {@code matcher} and lists each difference, one line per
   * changed answer; empty when nothing changed.
   */
  public List<String> compare(PayeeMatcher matcher) {
    List<String> diffs = new ArrayList<>();
    String versionNow = null;
    for (Entry e : entries) {
      MatchResult labelled = answer(matcher, e.submitted(), e.registered(), e.type(), e.country());
      MatchResult unknown =
          answer(matcher, e.submitted(), e.registered(), AccountType.UNKNOWN, e.country());
      versionNow = labelled.ruleSetVersion();
      String a = describe(labelled);
      String u = describe(unknown);
      String storedUnknown = SAME.equals(e.unknownAnswer()) ? e.answer() : e.unknownAnswer();
      if (!a.equals(e.answer())) {
        diffs.add(line(e, e.type().name(), e.answer(), a));
      }
      if (!u.equals(storedUnknown)) {
        diffs.add(line(e, AccountType.UNKNOWN.name(), storedUnknown, u));
      }
    }
    if (versionNow != null && !versionNow.equals(ruleSetVersion)) {
      diffs.add(0, "rule set version: was " + ruleSetVersion + ", now " + versionNow);
    }
    return diffs;
  }

  /** Writes the snapshot to {@code file}, with {@code header} lines as comments. */
  public void write(Path file, List<String> header) throws IOException {
    Path parent = file.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
      for (String h : header) {
        w.write("# " + h + "\n");
      }
      w.write(RULE_SET + ruleSetVersion + "\n");
      w.write("# id\ttype\tcountry\tsubmitted\tregistered\tanswer\tanswer if type unknown\n");
      for (Entry e : entries) {
        w.write(
            String.join(
                    "\t",
                    e.id(),
                    e.type().name(),
                    e.country(),
                    e.submitted(),
                    e.registered(),
                    e.answer(),
                    e.unknownAnswer())
                + "\n");
      }
    }
  }

  /** Reads a snapshot written by {@link #write}. */
  public static OutcomeSnapshot read(Reader reader) throws IOException {
    BufferedReader in = new BufferedReader(reader);
    String version = "";
    List<Entry> out = new ArrayList<>();
    int number = 0;
    for (String l = in.readLine(); l != null; l = in.readLine()) {
      number++;
      if (l.startsWith(RULE_SET)) {
        version = l.substring(RULE_SET.length());
        continue;
      }
      if (l.isEmpty() || l.startsWith("#")) {
        continue;
      }
      String[] f = l.split("\t", -1);
      if (f.length != 7) {
        throw new IOException("line " + number + ": expected 7 tab-separated fields");
      }
      out.add(new Entry(f[0], AccountType.valueOf(f[1]), f[2], f[3], f[4], f[5], f[6]));
    }
    return new OutcomeSnapshot(version, out);
  }

  /** Reads a snapshot file written by {@link #write}. */
  public static OutcomeSnapshot read(Path file) throws IOException {
    try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
      return read(r);
    }
  }

  /** The answer as written in the file: {@code OUTCOME score REASONS[ -> name]}. */
  static String describe(MatchResult r) {
    String reasons = r.reasonCodes().stream().map(Enum::name).collect(Collectors.joining(","));
    String text =
        r.outcome().name() + " " + String.format(Locale.ROOT, "%.4f", r.score()) + " " + reasons;
    return r.matchedName().map(n -> text + " -> " + n).orElse(text);
  }

  private static MatchResult answer(
      PayeeMatcher matcher, String submitted, String registered, AccountType type, String country) {
    return matcher.evaluate(MatchRequest.of(submitted, registered, type, country));
  }

  private static String line(Entry e, String type, String was, String now) {
    return e.id()
        + " ["
        + type
        + "] "
        + e.submitted()
        + " | "
        + e.registered()
        + "\n    was: "
        + was
        + "\n    now: "
        + now;
  }
}
