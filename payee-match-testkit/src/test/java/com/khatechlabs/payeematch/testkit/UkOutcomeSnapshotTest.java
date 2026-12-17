package com.khatechlabs.payeematch.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Pins the UK engine's exact answers to the golden cases and the seeded synthetic dataset, so that
 * a change made for another scheme cannot quietly alter a UK answer.
 *
 * <p>When a change to UK answers is intended, regenerate the snapshot and review its diff:
 *
 * <pre>{@code
 * mvn -pl payee-match-testkit test -Dtest=UkOutcomeSnapshotTest -Dsnapshot.update=true
 * }</pre>
 *
 * @author Navjyot Joshi
 */
class UkOutcomeSnapshotTest {

  static final Path SNAPSHOT = Path.of("src", "test", "resources", "snapshots", "uk-outcomes.tsv");
  private static final Path DIFF = Path.of("target", "snapshot", "uk-outcomes-diff.txt");
  private static final long SEED = 42;
  private static final int SYNTHETIC_PAIRS = 20_000;
  private static final int SHOWN = 20;
  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

  /** With {@code -Dsnapshot.update=true}, rewrites the snapshot before the checks run. */
  @BeforeAll
  static void updateWhenAsked() throws IOException {
    if (Boolean.getBoolean("snapshot.update")) {
      List<LabeledPair> pairs = new ArrayList<>(GoldenDataset.uk().pairs());
      pairs.addAll(SyntheticDataset.of(SEED, SYNTHETIC_PAIRS).pairs());
      OutcomeSnapshot.record(MATCHER, pairs)
          .write(
              SNAPSHOT,
              List.of(
                  "Pinned answers of the UK engine (rule pack uk, default MatchConfig).",
                  "Pairs: the golden cases, then SyntheticDataset seed "
                      + SEED
                      + ", "
                      + SYNTHETIC_PAIRS
                      + " pairs. Made-up names.",
                  "Regenerate only for an intended change, and review the diff:",
                  "mvn -pl payee-match-testkit test -Dtest=UkOutcomeSnapshotTest"
                      + " -Dsnapshot.update=true"));
    }
  }

  @Test
  void ukAnswersAreUnchanged() throws IOException {
    List<String> diffs = OutcomeSnapshot.read(SNAPSHOT).compare(MATCHER);
    if (!diffs.isEmpty()) {
      Files.createDirectories(DIFF.getParent());
      Files.writeString(DIFF, String.join("\n", diffs) + "\n", StandardCharsets.UTF_8);
    }
    assertTrue(
        diffs.isEmpty(),
        () ->
            diffs.size()
                + " UK answers changed (all of them in "
                + DIFF
                + "). If intended, regenerate with -Dsnapshot.update=true and review the diff.\n"
                + String.join("\n", diffs.subList(0, Math.min(SHOWN, diffs.size()))));
  }

  @Test
  void snapshotHoldsEveryGoldenCaseAsWritten() throws IOException {
    Map<String, OutcomeSnapshot.Entry> byId =
        OutcomeSnapshot.read(SNAPSHOT).entries().stream()
            .collect(Collectors.toMap(OutcomeSnapshot.Entry::id, Function.identity()));
    for (LabeledPair p : GoldenDataset.uk().pairs()) {
      OutcomeSnapshot.Entry e = byId.get(p.id());
      boolean same =
          e != null
              && e.submitted().equals(p.submitted())
              && e.registered().equals(p.registered())
              && e.type() == p.type()
              && e.country().equals(p.country());
      assertTrue(same, p.id() + " was added or edited after the snapshot; regenerate it");
    }
  }

  @Test
  void roundTripsAndReportsEachChangedAnswer(@TempDir Path dir) throws IOException {
    List<LabeledPair> pairs = SyntheticDataset.of(7, 300).pairs();
    OutcomeSnapshot recorded = OutcomeSnapshot.record(MATCHER, pairs);
    Path file = dir.resolve("s.tsv");
    recorded.write(file, List.of("test"));
    OutcomeSnapshot read = OutcomeSnapshot.read(file);

    assertEquals(recorded.entries(), read.entries());
    assertEquals(recorded.ruleSetVersion(), read.ruleSetVersion());
    assertFalse(read.ruleSetVersion().isEmpty());
    assertTrue(read.compare(MATCHER).isEmpty());

    PayeeMatcher stricter =
        PayeeMatcher.builder()
            .rulePack(RulePack.classpath("uk"))
            .config(MatchConfig.defaults().withThresholds(0.99, 0.95))
            .build();
    List<String> diffs = read.compare(stricter);
    assertFalse(diffs.isEmpty());
    assertTrue(diffs.get(0).contains("\n    was: "), diffs.get(0));
  }
}
