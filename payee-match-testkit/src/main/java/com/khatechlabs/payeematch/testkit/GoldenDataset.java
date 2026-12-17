package com.khatechlabs.payeematch.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Hand-written cases with the answer a careful reviewer would give, kept in {@code
 * payeematch/testkit/golden/}. Unlike the generated datasets, every label here was chosen pair by
 * pair, and labels follow what is right, not what the engine does today.
 *
 * <p>Cases whose category starts with {@code gap-} are known weaknesses: the label is right and the
 * engine does not meet it yet (for example transliterated or phonetic spellings). They are reported
 * but not gated, so that fixing one shows up as progress rather than going unnoticed.
 *
 * @author Navjyot Joshi
 */
public final class GoldenDataset {

  /** Category prefix of cases the engine is known not to meet yet. */
  public static final String GAP_PREFIX = "gap-";

  private GoldenDataset() {}

  /** The UK golden cases. */
  public static CsvPairDataset uk() {
    return load(
        "uk-golden.csv",
        "golden-uk",
        "Hand-written UK cases, labelled pair by pair by the project from public naming"
            + " conventions. Made-up names.");
  }

  /**
   * The EU golden cases: personal and business names of European countries, labelled pair by pair
   * following the EPC recommendations for the matching processes under the VOP scheme rulebook. The
   * origin column holds the language group of a personal name, for per-group results.
   */
  public static CsvPairDataset eu() {
    return load(
        "eu-golden.csv",
        "golden-eu",
        "Hand-written EU cases, labelled pair by pair by the project from public naming"
            + " conventions and the EPC matching recommendations. Made-up names.");
  }

  private static CsvPairDataset load(String file, String name, String description) {
    String resource = "payeematch/testkit/golden/" + file;
    try (InputStream in = GoldenDataset.class.getClassLoader().getResourceAsStream(resource)) {
      if (in == null) {
        throw new IllegalStateException("Missing resource " + resource);
      }
      return CsvPairDataset.fromReader(
          name, description, new InputStreamReader(in, StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Whether {@code pair} is a known weakness, reported but not gated. */
  public static boolean isGap(LabeledPair pair) {
    return pair.category().startsWith(GAP_PREFIX);
  }
}
