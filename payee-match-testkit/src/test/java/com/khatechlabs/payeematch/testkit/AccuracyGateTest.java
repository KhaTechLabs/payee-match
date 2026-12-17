package com.khatechlabs.payeematch.testkit;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * Runs the matcher over a synthetic dataset and enforces the accuracy gates. Always writes the
 * report and the dataset to target/accuracy first so failures can be inspected.
 *
 * <p>Options: {@code -Daccuracy.pairs=N} (default 20000), {@code -Daccuracy.updateBaseline=FILE} to
 * rewrite the stored baseline.
 *
 * @author Navjyot Joshi
 */
class AccuracyGateTest {

  private static final long SEED = 42;
  private static final Path OUT = Path.of("target", "accuracy");
  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

  @Test
  void ukSyntheticGates() throws IOException {
    int pairs = Integer.getInteger("accuracy.pairs", 20_000);
    SyntheticDataset dataset = SyntheticDataset.of(SEED, pairs);
    Files.createDirectories(OUT);
    CsvPairDataset.write(dataset, OUT.resolve(dataset.name() + ".csv"));

    AccuracyReport labelled = AccuracyRunner.run(MATCHER, dataset, null);
    Files.writeString(
        OUT.resolve(dataset.name() + "-labelled.md"),
        labelled.toMarkdown(true),
        StandardCharsets.UTF_8);
    AccuracyReport unknown = AccuracyRunner.run(MATCHER, dataset, AccountType.UNKNOWN);
    Files.writeString(
        OUT.resolve(dataset.name() + "-unknown.md"),
        unknown.toMarkdown(true),
        StandardCharsets.UTF_8);

    String update = System.getProperty("accuracy.updateBaseline");
    if (update != null) {
      try (OutputStream out = Files.newOutputStream(Path.of(update))) {
        labelled.toBaseline().store(out, "Accuracy baseline, labelled mode, seed " + SEED);
      }
    }

    Properties baseline = loadBaseline(pairs);
    List<String> violations = Gates.defaults().check(labelled, baseline);
    assertTrue(violations.isEmpty(), "Labelled-mode gates failed: " + violations);

    List<String> unknownViolations = Gates.defaults().check(unknown, null);
    assertTrue(unknownViolations.isEmpty(), "UNKNOWN-mode gates failed: " + unknownViolations);
  }

  private static Properties loadBaseline(int pairs) throws IOException {
    if (pairs != 20_000) {
      return null;
    }
    try (InputStream in =
        AccuracyGateTest.class.getResourceAsStream("/baselines/uk-synthetic-labelled.properties")) {
      if (in == null) {
        return null;
      }
      Properties p = new Properties();
      p.load(in);
      return p;
    }
  }
}
