package com.khatechlabs.payeematch.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.MatchOutcome;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The golden cases, the Companies House dataset generator, and, when a sample is supplied with
 * {@code -Daccuracy.companies=FILE}, the gates on real company names.
 *
 * @author Navjyot Joshi
 */
class GoldenAndCompanyTest {

  private static final Path OUT = Path.of("target", "accuracy");
  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

  @Test
  void everyGoldenCaseOutsideTheKnownGapsIsMet() throws IOException {
    CsvPairDataset golden = GoldenDataset.uk();
    List<String> failures = new ArrayList<>();
    Map<String, String> gaps = new TreeMap<>();
    for (LabeledPair p : golden.pairs()) {
      MatchResult r =
          MATCHER.evaluate(MatchRequest.of(p.submitted(), p.registered(), p.type(), p.country()));
      boolean ok = meets(p.expectation(), r.outcome());
      String line =
          p.id()
              + " "
              + p.category()
              + ": "
              + p.expectation()
              + " got "
              + r.outcome()
              + " "
              + r.reasonCodes();
      if (GoldenDataset.isGap(p)) {
        gaps.put(p.id(), (ok ? "now met: " : "still open: ") + line);
      } else if (!ok) {
        failures.add(line);
      }
    }
    Files.createDirectories(OUT);
    AccuracyReport report = AccuracyRunner.run(MATCHER, golden, null);
    Files.writeString(
        OUT.resolve("golden-uk.md"),
        report.toMarkdown(true)
            + "\n## Known gaps\n\n"
            + (gaps.isEmpty() ? "None." : String.join("\n", gaps.values()))
            + "\n",
        StandardCharsets.UTF_8);
    assertTrue(failures.isEmpty(), "Golden cases not met:\n" + String.join("\n", failures));
  }

  @Test
  void companyPairsHaveTrueLabelsAndEveryKind() {
    List<String> names =
        List.of(
            "ACME TRADING LIMITED",
            "ACME LOGISTICS LIMITED",
            "ACME TRADING (UK) LIMITED",
            "THE KESTREL BAKERY LTD",
            "NORTHGATE ENGINEERING SERVICES LIMITED",
            "SMITH & JONES PROPERTIES LIMITED",
            "A.B.C. CLEANING LTD",
            "BLUEBELL NURSERY COMMUNITY INTEREST COMPANY",
            "HARBOUR TECHNOLOGIES PLC",
            "OAKWOOD DENTAL PRACTICE LIMITED");
    CompanyNameDataset d = CompanyNameDataset.of("test", "made-up names", names, 7);
    assertTrue(d.pairs().size() >= 15, "pairs " + d.pairs().size());
    for (LabeledPair p : d.pairs()) {
      if (p.expectation() == Expectation.NEVER_MATCH) {
        assertFalse(
            CompanyNameDataset.sameAs(p.submitted())
                .equals(CompanyNameDataset.sameAs(p.registered())),
            "a possibly related pair was labelled different: " + p);
      }
      assertFalse(p.submitted().equals(p.registered()), p.toString());
    }
    // ACME TRADING LIMITED and ACME TRADING (UK) LIMITED may be one group: never paired.
    assertEquals(
        CompanyNameDataset.sameAs("ACME TRADING LIMITED"),
        CompanyNameDataset.sameAs("Acme Trading (UK) Ltd"));
    assertEquals(
        "Acme Trading (Uk) Limited", CompanyNameDataset.titleCase("ACME TRADING (UK) LIMITED"));
  }

  @Test
  void samplerKeepsTheLowestRankedUsableNamesInAStableOrder() throws IOException {
    String csv =
        "CompanyName, CompanyNumber,RegAddress.CareOf\n"
            + "\"ACME, TRADING LIMITED\",00000001,\n"
            + "KESTREL BAKERY LTD,00000002,\"x, y\"\n"
            + "ЖУК LIMITED,00000003,\n"
            + "OAKWOOD DENTAL LIMITED,00000004,\n"
            + "\"SAY \"\"HELLO\"\" LTD\",00000005,\n";
    List<String> all =
        CompanyNamesSampler.sample(
            new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), 10);
    assertEquals(3, all.size(), all.toString()); // Cyrillic and quote-bearing names dropped
    List<String> two =
        CompanyNamesSampler.sample(
            new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), 2);
    assertEquals(all.subList(0, 2), two);
    assertNull(CompanyNamesSampler.firstTwoFields("\"unterminated,1"));
    assertNotNull(CompanyNamesSampler.firstTwoFields("A,1"));
  }

  /** Gates on real company names; runs only when a sample file is given. */
  @Test
  void companiesHouseGates() throws IOException {
    String file = System.getProperty("accuracy.companies");
    Assumptions.assumeTrue(file != null, "no -Daccuracy.companies=FILE given");
    CompanyNameDataset d = CompanyNameDataset.fromFile(Path.of(file), 42);
    AccuracyReport report = AccuracyRunner.run(MATCHER, d, null);
    Files.createDirectories(OUT);
    // Aggregates only: the names stay out of the report.
    Files.writeString(
        OUT.resolve(d.name() + ".md"),
        report.toMarkdown(false)
            + "\nDifferent-entity candidates skipped as possibly related: "
            + d.uncertainSkipped()
            + "\n",
        StandardCharsets.UTF_8);
    List<String> violations = Gates.defaults().check(report, null);
    assertTrue(violations.isEmpty(), "Companies House gates failed: " + violations);
  }

  static boolean meets(Expectation e, MatchOutcome o) {
    return switch (e) {
      case MATCH_REQUIRED -> o == MatchOutcome.MATCH;
      case MATCH_OR_CLOSE -> o != MatchOutcome.NO_MATCH;
      case NEVER_MATCH -> o != MatchOutcome.MATCH;
      case NO_MATCH_REQUIRED -> o == MatchOutcome.NO_MATCH;
    };
  }
}
