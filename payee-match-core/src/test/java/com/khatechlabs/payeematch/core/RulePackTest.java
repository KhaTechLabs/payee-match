package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    write("unit", "pack.properties", "extends=group", "version=3", "countries=im");

    RulePack pack = load("unit");

    assertEquals("unit@3+group@2+uk@0.1.0", pack.ruleSetVersion());
    assertEquals(Set.of("IM"), pack.countries());
  }

  @Test
  void surnameEndingsAreReadAddedAndRemoved() throws IOException {
    write("group", "pack.properties", "extends=uk", "version=1");
    write("group", "surname-endings.csv", "# Czech", "-, ová", "ý,á");
    write("unit", "pack.properties", "extends=group", "version=1");
    write("unit", "surname-endings.remove.csv", "ý,á");

    RulePack group = load("group");
    assertTrue(group.areSurnameForms("novak", "novakova"));
    assertTrue(group.areSurnameForms("novakova", "novak"));
    assertTrue(group.areSurnameForms("novotny", "novotna"));
    assertTrue(!group.areSurnameForms("novak", "novak"));
    assertTrue(!group.areSurnameForms("kaova", "ka"));
    assertTrue(has(group, "Jana Novák", "Jana Nováková", ReasonCode.SURNAME_GENDER_FORM));
    assertTrue(!has(group, "Jana Novák", "Jan Nováková", ReasonCode.SURNAME_GENDER_FORM));

    RulePack unit = load("unit");
    assertTrue(unit.areSurnameForms("novak", "novakova"));
    assertTrue(!unit.areSurnameForms("novotny", "novotna"));
    assertTrue(!RulePack.classpath("uk").areSurnameForms("novak", "novakova"));
  }

  @Test
  void badSurnameEndingsFail() throws IOException {
    write("one", "pack.properties", "extends=uk");
    write("one", "surname-endings.csv", "ova");
    write("digit", "pack.properties", "extends=uk");
    write("digit", "surname-endings.csv", "-,o2");
    write("gone", "pack.properties", "extends=uk");
    write("gone", "surname-endings.remove.csv", "-,ova");

    assertThrows(IllegalArgumentException.class, () -> load("one"));
    assertThrows(IllegalArgumentException.class, () -> load("digit"));
    assertThrows(IllegalArgumentException.class, () -> load("gone"));
  }

  @Test
  void circleAndMissingParentFail() throws IOException {
    write("a", "pack.properties", "extends=b");
    write("b", "pack.properties", "extends=a");
    write("orphan", "pack.properties", "extends=nowhere");

    assertThrows(IllegalArgumentException.class, () -> load("a"));
    assertThrows(IllegalArgumentException.class, () -> load("orphan"));
  }

  @Test
  void extendsMayListSeveralPacksAndASharedParentIsReadOnce() throws IOException {
    write("mix", "pack.properties", "extends=uk,eu", "version=1");

    RulePack pack = load("mix");

    // eu extends uk; uk is read once, before eu.
    assertEquals("mix@1+eu@0.1.0+uk@0.1.0", pack.ruleSetVersion());
    assertTrue(pack.countries().containsAll(Set.of("GB", "DE", "FR")));
  }

  @Test
  void severalPacksCanBeNamedInOneCall() {
    RulePack pack = RulePack.classpath("uk", "eu");

    assertEquals("uk+eu", pack.id());
    assertEquals("uk+eu@eu@0.1.0+uk@0.1.0", pack.ruleSetVersion());
    assertTrue(pack.countries().containsAll(Set.of("GB", "DE")));
  }

  @Test
  void aLaterPackRemovesFromAnEarlierOne() throws IOException {
    write("trim", "pack.properties", "version=1");
    write("trim", "nicknames.remove.csv", "robert,bert");
    Thread thread = Thread.currentThread();
    ClassLoader before = thread.getContextClassLoader();
    URL[] urls = {root.toUri().toURL()};
    try (URLClassLoader loader = new URLClassLoader(urls, RulePackTest.class.getClassLoader())) {
      thread.setContextClassLoader(loader);
      RulePack plain = RulePack.classpath("uk");
      RulePack trimmed = RulePack.classpath("uk", "trim");

      assertTrue(has(plain, "Bert Hill", "Robert Hill", ReasonCode.NICKNAME_MATCH));
      assertFalse(has(trimmed, "Bert Hill", "Robert Hill", ReasonCode.NICKNAME_MATCH));
    } finally {
      thread.setContextClassLoader(before);
    }
  }
}
