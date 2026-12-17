package com.khatechlabs.payeematch.bench;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Compares two JMH JSON results ({@code -rf json}) and exits with status 1 if any benchmark got
 * slower than the allowed share, beyond the error bars of both runs.
 *
 * <pre>
 * java -cp "$CP" com.khatechlabs.payeematch.bench.BenchCompare base.json head.json [maxRegression]
 * </pre>
 *
 * <p>Only compare runs made on the same machine, one after the other: figures from different
 * machines differ by more than any regression worth catching. {@code maxRegression} defaults to
 * 0.10 (10%). Throughput scores fall when slower and time scores rise; both are handled. Benchmarks
 * present in only one file are listed and not judged.
 *
 * @author Navjyot Joshi
 */
public final class BenchCompare {

  /** One benchmark score with its error bar. */
  record Score(double value, double error, String unit) {
    boolean higherIsBetter() {
      return unit.startsWith("ops/");
    }
  }

  private BenchCompare() {}

  /** Entry point. */
  public static void main(String[] args) throws IOException {
    if (args.length < 2) {
      System.err.println("Usage: BenchCompare BASE.json HEAD.json [maxRegression]");
      System.exit(2);
    }
    double max = args.length > 2 ? Double.parseDouble(args[2]) : 0.10;
    Map<String, Score> base = read(Path.of(args[0]));
    Map<String, Score> head = read(Path.of(args[1]));
    StringBuilder table = new StringBuilder();
    int regressions = compare(base, head, max, table);
    System.out.print(table);
    if (regressions > 0) {
      System.out.printf(
          Locale.ROOT, "%n%d benchmark(s) regressed by more than %.0f%%%n", regressions, max * 100);
      System.exit(1);
    }
  }

  /** Writes a Markdown table to {@code out} and returns the number of regressions. */
  static int compare(
      Map<String, Score> base, Map<String, Score> head, double max, StringBuilder out) {
    out.append(
        "| Benchmark | Base | Head | Change (+ is worse) | Verdict |\n|---|---|---|---|---|\n");
    int regressions = 0;
    for (Map.Entry<String, Score> e : head.entrySet()) {
      Score h = e.getValue();
      Score b = base.get(e.getKey());
      if (b == null) {
        out.append(row(e.getKey(), "-", fmt(h), "-", "new"));
        continue;
      }
      // Positive change = worse.
      double change =
          h.higherIsBetter()
              ? (b.value() - h.value()) / b.value()
              : (h.value() - b.value()) / b.value();
      double noise = (b.error() + h.error()) / b.value();
      String verdict;
      if (change > max && change > noise) {
        verdict = "REGRESSED";
        regressions++;
      } else if (change < -max && -change > noise) {
        verdict = "faster";
      } else {
        verdict = "same";
      }
      out.append(
          row(
              e.getKey(),
              fmt(b),
              fmt(h),
              String.format(Locale.ROOT, "%+.1f%%", change * 100),
              verdict));
    }
    for (String k : base.keySet()) {
      if (!head.containsKey(k)) {
        out.append(row(k, fmt(base.get(k)), "-", "-", "removed"));
      }
    }
    return regressions;
  }

  /** Reads a JMH JSON result into benchmark-and-params keys. */
  static Map<String, Score> read(Path file) throws IOException {
    JsonNode root = JsonMapper.builder().build().readTree(Files.readString(file));
    Map<String, Score> out = new LinkedHashMap<>();
    for (JsonNode run : root) {
      String name = run.get("benchmark").asString();
      name = name.substring(name.lastIndexOf('.', name.lastIndexOf('.') - 1) + 1);
      StringBuilder key = new StringBuilder(name).append(' ').append(run.get("mode").asString());
      JsonNode params = run.get("params");
      if (params != null) {
        for (Map.Entry<String, JsonNode> p : params.properties()) {
          key.append(' ').append(p.getKey()).append('=').append(p.getValue().asString());
        }
      }
      JsonNode m = run.get("primaryMetric");
      double error = m.get("scoreError").isNumber() ? m.get("scoreError").asDouble() : 0.0;
      out.put(
          key.toString(),
          new Score(m.get("score").asDouble(), Math.abs(error), m.get("scoreUnit").asString()));
    }
    return out;
  }

  private static String fmt(Score s) {
    return String.format(Locale.ROOT, "%.3f ± %.3f %s", s.value(), s.error(), s.unit());
  }

  private static String row(String... cells) {
    return "| " + String.join(" | ", cells) + " |\n";
  }
}
