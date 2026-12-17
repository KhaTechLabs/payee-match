package com.khatechlabs.payeematch.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regressions are judged against the allowed share and the error bars, in both kinds of score.
 *
 * @author Navjyot Joshi
 */
class BenchCompareTest {

  @Test
  void slowerThroughputAndLongerTimesAreRegressionsOnlyBeyondNoise() {
    Map<String, BenchCompare.Score> base = new LinkedHashMap<>();
    Map<String, BenchCompare.Score> head = new LinkedHashMap<>();
    // Throughput down 20% with small error bars: regressed.
    base.put("a thrpt", new BenchCompare.Score(100, 2, "ops/us"));
    head.put("a thrpt", new BenchCompare.Score(80, 2, "ops/us"));
    // Time up 20%, but the error bars are wider than the change: not judged a regression.
    base.put("b sample", new BenchCompare.Score(10, 2, "us/op"));
    head.put("b sample", new BenchCompare.Score(12, 2, "us/op"));
    // Time down 30%: faster.
    base.put("c sample", new BenchCompare.Score(10, 0.1, "us/op"));
    head.put("c sample", new BenchCompare.Score(7, 0.1, "us/op"));
    // Only in one run.
    head.put("d sample", new BenchCompare.Score(1, 0, "us/op"));
    base.put("e sample", new BenchCompare.Score(1, 0, "us/op"));

    StringBuilder table = new StringBuilder();
    assertEquals(1, BenchCompare.compare(base, head, 0.10, table));
    String t = table.toString();
    assertTrue(t.contains("| a thrpt |") && t.contains("REGRESSED"), t);
    assertTrue(t.contains("| b sample |") && t.contains("same"), t);
    assertTrue(t.contains("faster"), t);
    assertTrue(t.contains("new") && t.contains("removed"), t);
  }

  @Test
  void readsJmhJson(@TempDir Path dir) throws IOException {
    Path f = dir.resolve("r.json");
    Files.writeString(
        f,
        "[{\"benchmark\":\"com.x.bench.ResponderEngineBenchmark.handle\",\"mode\":\"thrpt\","
            + "\"params\":{\"signing\":\"ES256\"},"
            + "\"primaryMetric\":{\"score\":12.5,\"scoreError\":0.5,\"scoreUnit\":\"ops/ms\"}},"
            + "{\"benchmark\":\"com.x.bench.PayeeMatcherBenchmark.exactPersonal\",\"mode\":\"sample\","
            + "\"primaryMetric\":{\"score\":9.1,\"scoreError\":\"NaN\",\"scoreUnit\":\"us/op\"}}]");
    Map<String, BenchCompare.Score> m = BenchCompare.read(f);
    assertEquals(
        new BenchCompare.Score(12.5, 0.5, "ops/ms"),
        m.get("ResponderEngineBenchmark.handle thrpt signing=ES256"));
    assertEquals(
        new BenchCompare.Score(9.1, 0.0, "us/op"),
        m.get("PayeeMatcherBenchmark.exactPersonal sample"));
  }
}
