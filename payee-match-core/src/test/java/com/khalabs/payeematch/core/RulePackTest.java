package com.khalabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Packs that build on another pack with their own additions and removals.
 *
 * @author Navjyot Joshi
 */
class RulePackTest {

  @TempDir Path root;

  private void write(String pack, String file, String... lines) throws IOException {
    Path dir = Files.createDirectories(root.resolve("payeematch/rules/" + pack));
    Files.writeString(dir.resolve(file), String.join("\n", lines));
  }

  private RulePack load(String id) throws IOException {
    URL[] urls = {root.toUri().toURL()};
    try (URLClassLoader loader = new URLClassLoader(urls, RulePackTest.class.getClassLoader())) {
      return RulePack.classpath(id, loader);
    }
  }

  private static MatchResult evaluate(
      RulePack pack, String submitted, String registered, AccountType type) {
    return PayeeMatcher.builder()
        .rulePack(pack)
        .build()
        .evaluate(MatchRequest.of(submitted, registered, type, "GB"));
  }

  private static boolean has(RulePack pack, String a, String b, ReasonCode code) {
    return evaluate(pack, a, b, AccountType.PERSONAL).reasonCodes().contains(code);
  }

  @Test
  void extensionKeepsParentEntriesAndAddsItsOwn() throws IOException {
    write("acme", "pack.properties", "extends=uk", "version=1");
    write("acme", "nicknames.csv", "margaret,madge");
    write("acme", "abbreviations.csv", "manufacturing,mfg");

    RulePack pack = load("acme");

    assertEquals("acme@1+uk@0.1.0", pack.ruleSetVersion());
    assertEquals(Set.of("GB"), pack.countries());
    assertTrue(has(pack, "Madge Hill", "Margaret Hill", ReasonCode.NICKNAME_MATCH));
    assertTrue(has(pack, "Peggy Hill", "Margaret Hill", ReasonCode.NICKNAME_MATCH));
    assertTrue(has(pack, "Madge Hill", "Peggy Hill", ReasonCode.NICKNAME_MATCH));
    MatchResult business =
        evaluate(pack, "Acme Mfg Ltd", "Acme Manufacturing Limited", AccountType.BUSINESS);
    assertEquals(MatchOutcome.MATCH, business.outcome(), business.toString());
  }

  @Test
  void removalDropsOneVariantOrAWholeGroup() throws IOException {
    write("acme", "pack.properties", "extends=uk", "version=1");
    write("acme", "nicknames.remove.csv", "robert,bert", "william");
    write("acme", "honorifics.remove.txt", "dame");

    RulePack pack = load("acme");

    assertTrue(!has(pack, "Bert Hill", "Robert Hill", ReasonCode.NICKNAME_MATCH));
    assertTrue(has(pack, "Bob Hill", "Robert Hill", ReasonCode.NICKNAME_MATCH));
    assertTrue(!has(pack, "Bill Hill", "William Hill", ReasonCode.NICKNAME_MATCH));
    assertTrue(!has(pack, "Dame Jane Hill", "Jane Hill", ReasonCode.TITLE_STRIPPED));
    assertTrue(has(pack, "Mrs Jane Hill", "Jane Hill", ReasonCode.TITLE_STRIPPED));
  }

  @Test
  void removedAbbreviationCanBeMappedAgain() throws IOException {
    write("acme", "pack.properties", "extends=uk", "version=1");
    write("acme", "abbreviations.remove.csv", "company,co");
    write("acme", "abbreviations.csv", "cooperative,co");

    RulePack pack = load("acme");

    assertEquals("cooperative", pack.abbreviationCanonical("co"));
  }

  @Test
  void removingAnUnknownEntryFails() throws IOException {
    write("acme", "pack.properties", "extends=uk", "version=1");
    write("acme", "nicknames.remove.csv", "robert,bobbo");

    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> load("acme"));
    assertTrue(e.getMessage().contains("robert,bobbo"), e.getMessage());
  }

  @Test
  void conflictingAdditionFails() throws IOException {
    write("acme", "pack.properties", "extends=uk", "version=1");
    write("acme", "abbreviations.csv", "cooperative,co");

    assertThrows(IllegalArgumentException.class, () -> load("acme"));
  }

  @Test
  void chainRecordsEveryVersionAndMayReplaceCountries() throws IOException {
    write("group", "pack.properties", "extends=uk", "version=2");
    write("unit", "pack.properties", "extends=group", "version=3", "countries=gb,im");

    RulePack pack = load("unit");

    assertEquals("unit@3+group@2+uk@0.1.0", pack.ruleSetVersion());
    assertEquals(Set.of("GB", "IM"), pack.countries());
  }

  @Test
  void circleAndMissingParentFail() throws IOException {
    write("a", "pack.properties", "extends=b");
    write("b", "pack.properties", "extends=a");
    write("orphan", "pack.properties", "extends=nowhere");

    assertThrows(IllegalArgumentException.class, () -> load("a"));
    assertThrows(IllegalArgumentException.class, () -> load("orphan"));
  }
}
