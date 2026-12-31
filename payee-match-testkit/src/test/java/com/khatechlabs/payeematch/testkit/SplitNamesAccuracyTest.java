package com.khatechlabs.payeematch.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Personal names written as two words on one side and as one on the other, by naming tradition. No
 * tradition may be rejected more often than another, and a different second part must never pass.
 * Writes {@code target/accuracy/split-names-*.md}.
 *
 * @author Navjyot Joshi
 */
class SplitNamesAccuracyTest {

  private static final Path OUT = Path.of("target", "accuracy");

  /** Tradition, first part, second part, second part of a different name, surnames. */
  private static final String[][] NAMES = {{"ARABIC", "Abdul", "Rahman", "Rahim", "Khan", "Hussain"}, {"ARABIC", "Abdul", "Aziz", "Karim", "Saleh", "Mansour"},
      {"ARABIC", "Noor", "Jahan", "Aisha", "Begum", "Ahmed"}, {"EAST_ASIAN", "Xiao", "Ming", "Hong", "Zhang", "Wang"}, {"EAST_ASIAN", "Mei", "Ling", "Hua", "Chen", "Li"},
      {"EAST_ASIAN", "Soo", "Jin", "Young", "Kim", "Park"}, {"SOUTH_ASIAN", "Venkata", "Ramana", "Krishna", "Rao", "Reddy"}, {"SOUTH_ASIAN", "Jaya", "Lakshmi", "Shree", "Iyer", "Nair"},
      {"AFRICAN", "Oluwa", "Seun", "Tobi", "Adeyemi", "Balogun"}, {"AFRICAN", "Chukwu", "Emeka", "Ebuka", "Okafor", "Eze"}, {"BRITISH_IRISH", "Mary", "Ann", "Beth", "Smith", "Murphy"},
      {"BRITISH_IRISH", "Anna", "Belle", "Louise", "Taylor", "Evans"}, {"EUROPEAN", "Jean", "Pierre", "Claude", "Martin", "Dubois"}, {"EUROPEAN", "Hans", "Peter", "Jürgen", "Weber", "Schmidt"}};

  private record Pairs(List<LabeledPair> pairs) implements PairDataset {
    @Override
    public String name() {
      return "split-names";
    }

    @Override
    public String provenance() {
      return "Names written by the project; not real people.";
    }
  }

  private static PairDataset dataset(String country) {
    List<LabeledPair> out = new ArrayList<>();
    for (String[] n : NAMES) {
      String joined = n[1] + n[2].toLowerCase(Locale.ROOT);
      for (int k = 4; k < n.length; k++) {
        String split = n[1] + " " + n[2] + " " + n[k];
        String other = n[1] + " " + n[3] + " " + n[k];
        String whole = joined + " " + n[k];
        add(out, split, whole, country, Expectation.MATCH_OR_CLOSE, "split-given", n[0]);
        add(out, whole, split, country, Expectation.MATCH_OR_CLOSE, "joined-given", n[0]);
        add(out, other, whole, country, Expectation.NEVER_MATCH, "different-second-part", n[0]);
        add(out, whole, other, country, Expectation.NEVER_MATCH, "different-second-part", n[0]);
      }
    }
    return new Pairs(List.copyOf(out));
  }

  private static void add(List<LabeledPair> out, String submitted, String registered, String country, Expectation e, String category, String origin) {
    out.add(new LabeledPair("N" + (out.size() + 1), submitted, registered, AccountType.PERSONAL, country, e, category, origin, "split-names"));
  }

  @Test
  void everyTraditionIsTreatedAlike() throws IOException {
    check(PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build(), "GB");
    check(PayeeMatcher.builder().rulePack(RulePack.classpath("eu")).config(MatchConfig.epcRecommendations()).build(), "FR");
  }

  @Test
  void coversEveryTradition() {
    assertEquals(6, dataset("GB").pairs().stream().map(LabeledPair::origin).collect(Collectors.toSet()).size());
    assertEquals(NAMES.length * 2 * 4, dataset("GB").pairs().size());
  }

  private static void check(PayeeMatcher matcher, String country) throws IOException {
    AccuracyReport report = AccuracyRunner.run(matcher, dataset(country), null);
    Files.createDirectories(OUT);
    Files.writeString(OUT.resolve("split-names-" + country + ".md"), report.toMarkdown(true), StandardCharsets.UTF_8);
    List<String> violations = new Gates(0, 0, 0, 0, 0, 0, 0).check(report, null);
    assertTrue(violations.isEmpty(), country + ": " + violations);
  }
}
