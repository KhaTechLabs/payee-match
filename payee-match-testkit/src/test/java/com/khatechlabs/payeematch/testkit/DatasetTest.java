package com.khatechlabs.payeematch.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests of the synthetic generator and the CSV dataset format.
 *
 * @author Navjyot Joshi
 */
class DatasetTest {

  @Test
  void syntheticIsDeterministicAndCoversEveryExpectation() {
    SyntheticDataset a = SyntheticDataset.of(7, 2000);
    SyntheticDataset b = SyntheticDataset.of(7, 2000);
    assertEquals(a.pairs(), b.pairs());
    assertEquals(2000, a.pairs().size());
    assertFalse(a.pairs().equals(SyntheticDataset.of(8, 2000).pairs()));

    Set<Expectation> seen = EnumSet.noneOf(Expectation.class);
    Set<String> categories = new HashSet<>();
    for (LabeledPair p : a.pairs()) {
      seen.add(p.expectation());
      categories.add(p.category());
      assertFalse(p.submitted().isBlank());
      assertFalse(p.registered().isBlank());
    }
    assertEquals(EnumSet.allOf(Expectation.class), seen);
    assertTrue(categories.size() >= 15, "expected many mutation categories: " + categories);
  }

  @Test
  void spoofsAlwaysDifferFromTheRegisteredName() {
    for (LabeledPair p : SyntheticDataset.of(3, 3000).pairs()) {
      if (p.expectation() == Expectation.NO_MATCH_REQUIRED) {
        assertFalse(p.submitted().equals(p.registered()));
      }
    }
  }

  @Test
  void csvRoundTripKeepsEverythingIncludingQuotesAndWhitespace(@TempDir Path dir) {
    SyntheticDataset original = SyntheticDataset.of(5, 500);
    Path file = dir.resolve("pairs.csv");
    CsvPairDataset.write(original, file);
    CsvPairDataset loaded = CsvPairDataset.fromFile(file, "test");
    assertEquals(original.pairs(), loaded.pairs());
  }

  @Test
  void csvDefaultsAndValidation() throws IOException {
    String csv =
        "submitted,registered,expectation\n"
            + "\"Smith, John\",\"John \"\"Jack\"\" Smith\",MATCH_OR_CLOSE\n";
    CsvPairDataset ds = CsvPairDataset.fromReader("x", "inline", new StringReader(csv));
    LabeledPair p = ds.pairs().get(0);
    assertEquals("Smith, John", p.submitted());
    assertEquals("John \"Jack\" Smith", p.registered());
    assertEquals(AccountType.UNKNOWN, p.type());
    assertEquals("GB", p.country());

    assertThrows(
        IllegalArgumentException.class,
        () -> CsvPairDataset.fromReader("x", "y", new StringReader("submitted,registered\na,b\n")));
    Path unused = Files.createTempFile("x", ".csv");
    Files.deleteIfExists(unused);
  }
}
