package com.khatechlabs.payeematch.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * EU accuracy: the synthetic EU dataset gated in every build, and, when a sample is supplied with
 * {@code -Daccuracy.gleif=FILE}, the gates on real legal-entity names from the GLEIF LEI register.
 * Runs with the EU rule pack and the configuration that follows the EPC matching recommendations.
 *
 * @author Navjyot Joshi
 */
class EuAccuracyTest {

  private static final long SEED = 42;
  private static final Path OUT = Path.of("target", "accuracy");
  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder()
          .rulePack(RulePack.classpath("eu"))
          .config(MatchConfig.epcRecommendations())
          .build();

  @Test
  void euSyntheticGates() throws IOException {
    EuSyntheticDataset dataset =
        EuSyntheticDataset.of(SEED, Integer.getInteger("accuracy.pairs", 20_000));
    Files.createDirectories(OUT);
    CsvPairDataset.write(dataset, OUT.resolve(dataset.name() + ".csv"));
    AccuracyReport report = AccuracyRunner.run(MATCHER, dataset, null);
    Files.writeString(
        OUT.resolve(dataset.name() + ".md"), report.toMarkdown(true), StandardCharsets.UTF_8);
    List<String> violations = Gates.defaults().check(report, null);
    assertTrue(violations.isEmpty(), "EU synthetic gates failed: " + violations);
  }

  @Test
  void syntheticPairsAreStableAndCoverEveryCountry() {
    EuSyntheticDataset a = EuSyntheticDataset.of(7, 3_000);
    assertEquals(a.pairs(), EuSyntheticDataset.of(7, 3_000).pairs());
    Set<String> countries = new TreeSet<>();
    Set<String> categories = new TreeSet<>();
    RulePack eu = RulePack.classpath("eu");
    for (LabeledPair p : a.pairs()) {
      countries.add(p.country());
      categories.add(p.category());
      assertTrue(eu.countries().contains(p.country()), p.toString());
      assertFalse(p.submitted().equals(p.registered()), p.toString());
    }
    assertEquals(12, countries.size(), countries.toString());
    assertTrue(
        categories.containsAll(
            List.of(
                "umlaut-two-letters",
                "joint-holder",
                "surname-only",
                "second-surname-dropped",
                "different-legal-form",
                "spoof")),
        categories.toString());
  }

  @Test
  void samplerKeepsActiveGeneralEntitiesAndTransliterations() throws IOException {
    String header =
        "\"LEI\",\"Entity.LegalName\",\"Entity.TransliteratedOtherEntityNames"
            + ".TransliteratedOtherEntityName.1\",\"Entity.TransliteratedOtherEntityNames"
            + ".TransliteratedOtherEntityName.1.type\",\"Entity.LegalAddress.Country\","
            + "\"Entity.EntityCategory\",\"Entity.EntityStatus\"\n";
    String rows =
        "\"L1\",\"Müller Bau GmbH\",\"\",\"\",\"DE\",\"GENERAL\",\"ACTIVE\"\n"
            + "\"L2\",\"Fund, \"\"A\"\"\",\"\",\"\",\"DE\",\"FUND\",\"ACTIVE\"\n"
            + "\"L3\",\"Old SA\",\"\",\"\",\"FR\",\"GENERAL\",\"INACTIVE\"\n"
            + "\"L4\",\"Acme Inc\",\"\",\"\",\"US\",\"GENERAL\",\"ACTIVE\"\n"
            + "\"L5\",\"ΑΛΦΑ Α.Ε.\",\"ALFA A.E.\",\"AUTO_ASCII_TRANSLITERATED_LEGAL_NAME\","
            + "\"GR\",\"GENERAL\",\"ACTIVE\"\n"
            + "\"L6\",\"Line\nbreak SRL\",\"\",\"\",\"IT\",\"GENERAL\",\"ACTIVE\"\n";
    List<GleifNamesSampler.Entry> sample =
        GleifNamesSampler.sample(new StringReader(header + rows), 10, 10);
    assertEquals(3, sample.size(), sample.toString());
    assertEquals(new GleifNamesSampler.Entry("DE", "Müller Bau GmbH", "", ""), sample.get(0));
    assertEquals("ALFA A.E.", sample.get(1).transliteration());
    assertEquals("Line break SRL", sample.get(2).name());
  }

  @Test
  void gleifPairsHaveTrueLabels() {
    List<GleifNameDataset.Entity> entities =
        List.of(
            entity("DE", "Alpenblick Logistik GmbH"),
            entity("DE", "Alpenblick Immobilien GmbH"),
            entity("DE", "Nordlicht Gerätebau AG"),
            entity("DE", "Sonnenhof Lebensmittel GmbH & Co. KG"),
            entity("DE", "Alpenblick Logistik Gruppe GmbH"),
            entity("FR", "Lumière Conseil SARL"),
            entity("FR", "Belvédère Transports SAS"),
            new GleifNameDataset.Entity(
                "GR",
                "ΑΛΦΑ ΤΕΧΝΙΚΗ Α.Ε.",
                "ALFA TECHNIKI A.E.",
                "AUTO_ASCII_TRANSLITERATED_LEGAL_NAME"));
    GleifNameDataset d = GleifNameDataset.of("test", "made-up names", entities, 3);
    assertTrue(d.pairs().size() >= 10, "pairs " + d.pairs().size());
    for (LabeledPair p : d.pairs()) {
      if (p.expectation() == Expectation.NEVER_MATCH) {
        assertFalse(
            GleifNameDataset.sameAs(p.submitted()).equals(GleifNameDataset.sameAs(p.registered())),
            p.toString());
        assertTrue(p.country().equals(entityCountry(entities, p.submitted())), p.toString());
      }
    }
    assertEquals(
        List.of("transliteration-auto"),
        d.transliterations().pairs().stream().map(LabeledPair::category).toList());
    assertEquals("Mueller Bau OÜ", GleifNameDataset.umlautsWrittenOut("Müller Bau OÜ"));
    assertEquals(
        "Alpenblick Logistik", GleifNameDataset.withoutLegalForm("Alpenblick Logistik GmbH"));
    assertEquals("Lumière Conseil", GleifNameDataset.withoutLegalForm("Lumière Conseil S.A.R.L."));
    assertEquals(
        "Sonnenhof Lebensmittel",
        GleifNameDataset.withoutLegalForm("Sonnenhof Lebensmittel GmbH & Co. KG"));
    assertNull(GleifNameDataset.withoutLegalForm("GmbH"));
    assertEquals(
        "B & B Invest Lux 4", GleifNameDataset.withoutLegalForm("B & B Invest Lux 4 S.à r.l."));
    // A Latin lookalike never lands in the legal form; a Cyrillic one may.
    boolean cyrillicInForm = false;
    for (String[] c :
        new String[][] {
          {"B & B Invest Lux 4 S.à r.l.", "B & B Invest Lux 4"},
          {"Alpenblick Gesellschaft mit beschränkter Haftung", "Alpenblick"}
        }) {
      for (long seed = 0; seed < 400; seed++) {
        String spoofed = GleifNameDataset.spoofName(c[0], new java.util.SplittableRandom(seed));
        if (spoofed == null) {
          continue;
        }
        int at = 0;
        while (c[0].charAt(at) == spoofed.charAt(at)) {
          at++;
        }
        if (at >= c[1].length()) {
          assertTrue(spoofed.charAt(at) > 127, spoofed);
          cyrillicInForm = true;
        }
      }
    }
    assertTrue(cyrillicInForm);
    assertEquals(
        GleifNameDataset.sameAs("Alpenblick Logistik GmbH"),
        GleifNameDataset.sameAs("ALPENBLICK LOGISTIK GRUPPE AG"));
  }

  private static GleifNameDataset.Entity entity(String country, String name) {
    return new GleifNameDataset.Entity(country, name, "", "");
  }

  private static String entityCountry(List<GleifNameDataset.Entity> entities, String name) {
    for (GleifNameDataset.Entity e : entities) {
      if (e.name().equals(name)) {
        return e.country();
      }
    }
    return "?";
  }

  /** Gates on real legal-entity names; runs only when a sample file is given. */
  @Test
  void gleifGates() throws IOException {
    String file = System.getProperty("accuracy.gleif");
    Assumptions.assumeTrue(file != null, "no -Daccuracy.gleif=FILE given");
    GleifNameDataset d = GleifNameDataset.fromFile(Path.of(file), SEED);
    AccuracyReport report = AccuracyRunner.run(MATCHER, d, null);
    Files.createDirectories(OUT);
    // Aggregates only: the names stay out of the report.
    Files.writeString(
        OUT.resolve(d.name() + ".md"),
        report.toMarkdown(false)
            + "\nDifferent-entity candidates skipped as possibly related: "
            + d.uncertainSkipped()
            + "\nEntities left out as longer than 140 characters: "
            + d.tooLong()
            + "\n",
        StandardCharsets.UTF_8);
    PairDataset translit = d.transliterations();
    Files.writeString(
        OUT.resolve(translit.name() + ".md"),
        AccuracyRunner.run(MATCHER, translit, null).toMarkdown(false),
        StandardCharsets.UTF_8);
    List<String> violations = Gates.defaults().check(report, null);
    assertTrue(violations.isEmpty(), "GLEIF gates failed: " + violations);
  }
}
