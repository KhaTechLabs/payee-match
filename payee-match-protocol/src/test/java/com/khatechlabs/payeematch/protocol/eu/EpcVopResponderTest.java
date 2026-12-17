package com.khatechlabs.payeematch.protocol.eu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.DisclosurePolicy;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The answers an EU responding PSP gives for names and identification codes.
 *
 * @author Navjyot Joshi
 */
class EpcVopResponderTest {

  private static final PayeeMatcher MATCHER =
      PayeeMatcher.builder()
          .rulePack(RulePack.classpath("eu"))
          .config(MatchConfig.epcRecommendations())
          .build();
  private static final EpcVopResponder RESPONDER =
      new EpcVopResponder(MATCHER, Set.of("lei", "TXID"), Set.of());
  private static final Iban IBAN = new Iban("DE89370400440532013000");
  private static final Bic RESPONDER_BIC = new Bic("COBADEFFXXX");
  private static final Bic REQUESTER_BIC = new Bic("BNPAFRPPXXX");

  private static VopAnswer name(String submitted, RegisteredAccount account) {
    return RESPONDER.respond(
        VopCheck.ofName(IBAN, submitted, RESPONDER_BIC, REQUESTER_BIC),
        VopAccountLookup.found(account));
  }

  private static RegisteredAccount person(String name) {
    return RegisteredAccount.of(name, AccountType.PERSONAL);
  }

  @Test
  void answersNameChecks() {
    assertEquals(
        VopAnswer.name(VopMatchCode.MTCH), name("Juergen Mueller", person("Jürgen Müller")));
    assertEquals(
        VopAnswer.closeMatch("Jurgen Muller"), name("J. Mueller", person("Jürgen Müller")));
    assertEquals(VopAnswer.name(VopMatchCode.NMTC), name("Klaus Weber", person("Jürgen Müller")));
    assertEquals(VopAnswer.closeMatch("Ivan Petrov"), name("I. Petrov", person("Иван Петров")));
    assertEquals(VopAnswer.closeMatch("Jean Dupont"), name("Dupont", person("Jean Dupont")));
  }

  @Test
  void aCloseMatchOnAJointAccountDisclosesOnlyTheHolderNamed() {
    RegisteredAccount joint = person("Jean et Marie Dupont");
    assertEquals(VopAnswer.name(VopMatchCode.MTCH), name("Marie Dupont", joint));
    assertEquals(VopAnswer.closeMatch("Marie Dupont"), name("M. Dupont", joint));
  }

  @Test
  void theNameCanBeReturnedAsHeldByAgreement() {
    EpcVopResponder asHeld = new EpcVopResponder(MATCHER, Set.of(), Set.of(REQUESTER_BIC));
    VopAnswer answer =
        asHeld.respond(
            VopCheck.ofName(IBAN, "J. Müller", RESPONDER_BIC, REQUESTER_BIC),
            VopAccountLookup.found(person("Jürgen Müller")));
    assertEquals(VopAnswer.closeMatch("Jürgen Müller"), answer);
  }

  @Test
  void aNameOutsideBasicLatinIsRefusedWithoutAnAgreement() {
    VopCheck check = VopCheck.ofName(IBAN, "Jürgen Müller", RESPONDER_BIC, REQUESTER_BIC);
    VopException e =
        assertThrows(
            VopException.class,
            () -> RESPONDER.respond(check, VopAccountLookup.found(person("Jürgen Müller"))));
    assertEquals(VopErrorCode.FORMAT_ERROR, e.code());
    assertEquals(java.util.Optional.of("/party/name"), e.pointer());
    // An agreement with another PSP does not help this one.
    EpcVopResponder other = new EpcVopResponder(MATCHER, Set.of(), Set.of(new Bic("DEUTDEFFXXX")));
    assertThrows(
        VopException.class, () -> other.respond(check, VopAccountLookup.found(person("x"))));
  }

  @Test
  void aNameOutsideBasicLatinIsReadAsSentFromAPspWithAnAgreement() {
    EpcVopResponder agreed = new EpcVopResponder(MATCHER, Set.of(), Set.of(new Bic("BNPAFRPP")));
    assertEquals(
        VopAnswer.name(VopMatchCode.MTCH),
        agreed.respond(
            VopCheck.ofName(IBAN, "Jürgen Müller", RESPONDER_BIC, REQUESTER_BIC),
            VopAccountLookup.found(person("Jürgen Müller"))));
  }

  @Test
  void verificationIsNotPossibleForUnknownOrInactiveAccounts() {
    VopCheck check = VopCheck.ofName(IBAN, "Jurgen Muller", RESPONDER_BIC, REQUESTER_BIC);
    assertEquals(
        VopAnswer.name(VopMatchCode.NOAP), RESPONDER.respond(check, VopAccountLookup.notFound()));
    for (AccountStatus status :
        List.of(AccountStatus.CLOSED, AccountStatus.SWITCHED, AccountStatus.NOT_SUPPORTED)) {
      assertEquals(
          VopAnswer.name(VopMatchCode.NOAP),
          RESPONDER.respond(
              check, VopAccountLookup.found(person("Jürgen Müller").withStatus(status))),
          status.name());
    }
  }

  @Test
  void aNaturalPersonCanBeCheckedByNameOnly() {
    // API specification 4.2.1: for a natural person only name and IBAN are possible.
    VopAccountLookup held =
        VopAccountLookup.found(
            person("Jean Dupont"), List.of(PartyIdentifier.code("TXID", "DE123456789")));
    assertEquals(
        VopAnswer.id(VopMatchCode.NOAP), id(PartyIdentifier.code("TXID", "DE123456789"), held));
  }

  @Test
  void answersIdentificationCodeChecks() {
    RegisteredAccount company = RegisteredAccount.of("Acme GmbH", AccountType.BUSINESS);
    VopAccountLookup withVat =
        VopAccountLookup.found(company, List.of(PartyIdentifier.code("TXID", "DE123456789")));
    assertEquals(
        VopAnswer.id(VopMatchCode.MTCH),
        id(PartyIdentifier.code("TXID", "de 123.456.789"), withVat));
    assertEquals(
        VopAnswer.id(VopMatchCode.NMTC), id(PartyIdentifier.code("TXID", "DE123456788"), withVat));
    assertEquals(
        VopAnswer.id(VopMatchCode.NOAP),
        id(PartyIdentifier.lei("5299009N8OZ9BFHT6V31"), withVat),
        "a supported type not held for this payee");
    assertEquals(
        VopAnswer.id(VopMatchCode.NOAP),
        id(PartyIdentifier.code("TXID", "DE123456789"), VopAccountLookup.notFound()));
    VopException unsupported =
        assertThrows(VopException.class, () -> id(PartyIdentifier.bic("ACMEDEFF"), withVat));
    assertEquals(VopErrorCode.FORMAT_ERROR, unsupported.code());
  }

  private static VopAnswer id(PartyIdentifier identifier, VopAccountLookup lookup) {
    return RESPONDER.respond(
        VopCheck.ofIdentifier(IBAN, identifier, RESPONDER_BIC, REQUESTER_BIC), lookup);
  }

  @Test
  void refusesAMatcherThatWouldNotDiscloseTheName() {
    PayeeMatcher silent =
        PayeeMatcher.builder()
            .rulePack(RulePack.classpath("eu"))
            .config(MatchConfig.epcRecommendations().withDisclosurePolicy(DisclosurePolicy.never()))
            .build();
    assertThrows(IllegalArgumentException.class, () -> new EpcVopResponder(silent));
  }
}
