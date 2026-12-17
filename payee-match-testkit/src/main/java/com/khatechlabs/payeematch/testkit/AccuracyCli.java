package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Command line runner for any labelled dataset.
 *
 * <pre>
 * --dataset FILE.csv | --synthetic N [--seed S]
 * --pack ID           rule pack on the classpath (default uk)
 * --type labelled|unknown
 * --out DIR           report directory (default target/accuracy)
 * --examples          include names in the report (leave off for real personal data)
 * --sweep             also print match- and close-threshold sweeps
 * --gates             exit with status 1 when a gate fails
 * </pre>
 *
 * @author Navjyot Joshi
 */
public final class AccuracyCli {

  private AccuracyCli() {}

  /** Entry point. */
  public static void main(String[] args) throws IOException {
    Path dataset = null;
    int synthetic = 0;
    long seed = 42;
    String pack = "uk";
    AccountType override = null;
    Path out = Path.of("target", "accuracy");
    boolean examples = false;
    boolean enforce = false;
    boolean sweep = false;
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--dataset" -> dataset = Path.of(args[++i]);
        case "--synthetic" -> synthetic = Integer.parseInt(args[++i]);
        case "--seed" -> seed = Long.parseLong(args[++i]);
        case "--pack" -> pack = args[++i];
        case "--type" ->
            override = "unknown".equalsIgnoreCase(args[++i]) ? AccountType.UNKNOWN : null;
        case "--out" -> out = Path.of(args[++i]);
        case "--examples" -> examples = true;
        case "--gates" -> enforce = true;
        case "--sweep" -> sweep = true;
        default -> throw new IllegalArgumentException("Unknown option: " + args[i]);
      }
    }
    PairDataset data;
    if (dataset != null) {
      data = CsvPairDataset.fromFile(dataset, "User-supplied file " + dataset.getFileName());
    } else if (synthetic > 0) {
      data = SyntheticDataset.of(seed, synthetic);
    } else {
      throw new IllegalArgumentException("Give --dataset FILE or --synthetic N");
    }
    PayeeMatcher matcher = PayeeMatcher.builder().rulePack(RulePack.classpath(pack)).build();
    AccuracyReport report = AccuracyRunner.run(matcher, data, override);

    Files.createDirectories(out);
    Path file = out.resolve(data.name() + ".md");
    Files.writeString(file, report.toMarkdown(examples), StandardCharsets.UTF_8);
    System.out.printf(
        "%s: FAR %.3f%%, FRR %.3f%%, friction %.2f%% -> %s%n",
        data.name(), report.far() * 100, report.frr() * 100, report.friction() * 100, file);
    List<String> violations = Gates.defaults().check(report, null);
    violations.forEach(v -> System.out.println("GATE FAILED: " + v));
    if (sweep) {
      String packId = pack;
      java.util.function.Function<MatchConfig, PayeeMatcher> factory =
          config ->
              PayeeMatcher.builder().rulePack(RulePack.classpath(packId)).config(config).build();
      System.out.println("\nMatch-threshold sweep (close threshold 0.78)");
      System.out.println(
          ThresholdSweep.run(factory, data, override, 0.78, 0.84, 0.88, 0.90, 0.92, 0.94, 0.96));
      System.out.println("Close-threshold sweep (match threshold 0.92)");
      System.out.println(
          ThresholdSweep.runClose(
              factory, data, 0.92, 0.60, 0.70, 0.74, 0.76, 0.78, 0.80, 0.82, 0.85));
    }
    if (enforce && !violations.isEmpty()) {
      System.exit(1);
    }
  }
}
