package com.khalabs.payeematch.testkit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khalabs.payeematch.core.MatchConfig;
import com.khalabs.payeematch.core.MatchRequest;
import com.khalabs.payeematch.core.MatchResult;
import com.khalabs.payeematch.core.PayeeMatcher;
import com.khalabs.payeematch.core.RulePack;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * The EU golden cases, run with the EU rule pack and the configuration that follows the EPC
 * matching recommendations. Writes {@code target/accuracy/golden-eu.md}.
 *
 * @author Navjyot Joshi
 */
class EuGoldenTest {

  private static final Path OUT = Path.of("target", "accuracy");
  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder()
          .rulePack(RulePack.classpath("eu"))
          .config(MatchConfig.epcRecommendations())
          .build();

  @Test
  void everyGoldenCaseOutsideTheKnownGapsIsMet() throws IOException {
    CsvPairDataset golden = GoldenDataset.eu();
    List<String> failures = new ArrayList<>();
    Map<String, String> gaps = new TreeMap<>();
    for (LabeledPair p : golden.pairs()) {
      MatchResult r =
          MATCHER.evaluate(MatchRequest.of(p.submitted(), p.registered(), p.type(), p.country()));
      boolean ok = GoldenAndCompanyTest.meets(p.expectation(), r.outcome());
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
        OUT.resolve("golden-eu.md"),
        report.toMarkdown(true) + "\n## Known gaps\n\n" + String.join("\n", gaps.values()) + "\n",
        StandardCharsets.UTF_8);
    assertTrue(failures.isEmpty(), "Golden cases not met:\n" + String.join("\n", failures));
    assertFalse(gaps.isEmpty(), "the golden set keeps its known gaps visible");
  }

  @Test
  void everyCountryOfTheSetIsServedByTheEuPack() {
    RulePack eu = RulePack.classpath("eu");
    for (LabeledPair p : GoldenDataset.eu().pairs()) {
      assertTrue(eu.countries().contains(p.country()), p.id() + " " + p.country());
    }
  }
}
