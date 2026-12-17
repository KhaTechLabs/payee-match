package com.khatechlabs.payeematch.protocol.eu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/**
 * Reading and writing EPC VOP messages, and the format errors the specification asks for.
 *
 * @author Navjyot Joshi
 */
class EpcVopCodecTest {

  private static final String ID = "123e4567-e89b-12d3-a456-426614174000";
  private static final String TIME = "2024-08-12T15:19:21.123Z";
  private static final String IBAN = "BE68539007547034";

  /** The request of the specification's example 5.1, with a valid IBAN. */
  private static VopWire.Request nameRequest() {
    return new VopWire.Request(
        new VopWire.Party("Dupont Jean", null),
        new VopWire.PartyAccount(IBAN),
        agent("ABCDBEBBXXX"),
        agent("ABCDBEB0XXX"),
        null);
  }

  private static VopWire.Agent agent(String bic) {
    return new VopWire.Agent(new VopWire.FinancialInstitutionId(bic));
  }

  @Test
  void identificationCodesFollowTheReferenceFieldRules() {
    // EPC217-08 section 6.3: basic Latin, no leading or trailing slash, no double slash.
    for (String bad : List.of("/DE123", "DE123/", "DE//123", "DÉ123")) {
      assertFormatError(
          "/party/identification/organisationId/others/0/identification",
          withOthers(List.of(new VopWire.GenericOrganisationId(bad, "TXID", null, null))));
    }
    VopCheck ok =
        EpcVopCodec.decodeRequest(
            ID,
            TIME,
            withOthers(List.of(new VopWire.GenericOrganisationId("DE/123", "TXID", null, null))));
    assertEquals("DE/123", ok.identifier().orElseThrow().value());
  }

  private static VopWire.Request withParty(VopWire.Party party) {
    VopWire.Request r = nameRequest();
    return new VopWire.Request(party, r.partyAccount(), r.partyAgent(), r.requestingAgent(), null);
  }

  private static VopWire.Request withOthers(List<VopWire.GenericOrganisationId> others) {
    return withParty(
        new VopWire.Party(
            null, new VopWire.Identification(new VopWire.OrganisationId(null, null, others))));
  }

  private static void assertFormatError(String pointer, VopWire.Request body) {
    VopException e =
        assertThrows(VopException.class, () -> EpcVopCodec.decodeRequest(ID, TIME, body));
    assertEquals(VopErrorCode.FORMAT_ERROR, e.code());
    assertEquals(Optional.ofNullable(pointer), e.pointer(), e.getMessage());
    assertEquals(400, e.toProblemBody().status());
    assertEquals("FORMAT_ERROR", e.toProblemBody().code());
  }

  @Test
  void readsANameRequest() {
    VopCheck check = EpcVopCodec.decodeRequest(ID, TIME, nameRequest());
    assertEquals(UUID.fromString(ID), check.requestId());
    assertEquals(Instant.parse(TIME), check.timestamp().toInstant());
    assertEquals(Optional.of("Dupont Jean"), check.name());
    assertTrue(check.identifier().isEmpty());
    assertEquals(IBAN, check.iban().value());
    assertEquals("ABCDBEBBXXX", check.responder().value());
    assertEquals("ABCDBEB0XXX", check.requester().value());
    assertFalse(check.toString().contains("Dupont"));
    assertFalse(check.toString().contains(IBAN));
  }

  @Test
  void readsIdentificationCodes() {
    VopCheck byLei =
        EpcVopCodec.decodeRequest(
            ID,
            TIME,
            withParty(
                new VopWire.Party(
                    null,
                    new VopWire.Identification(
                        new VopWire.OrganisationId("5299009N8OZ9BFHT6V31", null, null)))));
    PartyIdentifier lei = byLei.identifier().orElseThrow();
    assertEquals(PartyIdentifier.Kind.LEI, lei.kind());

    VopCheck byVat =
        EpcVopCodec.decodeRequest(
            ID,
            TIME,
            withOthers(
                List.of(new VopWire.GenericOrganisationId("DE123456789", "TXID", null, "BZSt"))));
    PartyIdentifier vat = byVat.identifier().orElseThrow();
    assertEquals(PartyIdentifier.Kind.SCHEME_CODE, vat.kind());
    assertEquals("TXID", vat.scheme());
    assertEquals(Optional.of("BZSt"), vat.issuer());
  }

  @Test
  void rejectsWhatTheSpecificationCallsFormatErrors() {
    VopWire.Request ok = nameRequest();
    assertFormatError("", null);
    assertFormatError("/party", withParty(null));
    assertFormatError("/party", withParty(new VopWire.Party(null, null)));
    assertFormatError(
        "/party",
        withParty(
            new VopWire.Party(
                "Acme",
                new VopWire.Identification(new VopWire.OrganisationId(null, "DEUTDEFF", null)))));
    assertFormatError("/party/name", withParty(new VopWire.Party(" Dupont", null)));
    assertFormatError("/party/name", withParty(new VopWire.Party("", null)));
    assertFormatError("/party/name", withParty(new VopWire.Party("x".repeat(141), null)));
    assertFormatError("/party/name", withParty(new VopWire.Party("Dupont\nJean", null)));
    assertFormatError(
        "/partyAccount/iban",
        new VopWire.Request(
            ok.party(),
            new VopWire.PartyAccount("BE68539007547035"),
            ok.partyAgent(),
            ok.requestingAgent(),
            null));
    assertFormatError(
        "/partyAccount/iban",
        new VopWire.Request(
            ok.party(),
            new VopWire.PartyAccount("BE68 5390 0754 7034"),
            ok.partyAgent(),
            ok.requestingAgent(),
            null));
    assertFormatError(
        "/partyAgent/financialInstitutionId/bicfi",
        new VopWire.Request(
            ok.party(), ok.partyAccount(), agent("ABCDBEBBXXX "), ok.requestingAgent(), null));
    assertFormatError(
        "/requestingAgent",
        new VopWire.Request(ok.party(), ok.partyAccount(), ok.partyAgent(), null, null));
    assertFormatError(
        "/unstructuredRemittanceInformation",
        new VopWire.Request(
            ok.party(),
            ok.partyAccount(),
            ok.partyAgent(),
            ok.requestingAgent(),
            List.of("a", "b")));
    assertFormatError(
        "/party/identification/organisationId/others",
        withOthers(
            List.of(
                new VopWire.GenericOrganisationId("1", "TXID", null, null),
                new VopWire.GenericOrganisationId("2", "TXID", null, null))));
    assertFormatError(
        "/party/identification/organisationId/others/0",
        withOthers(List.of(new VopWire.GenericOrganisationId("1", "TXID", "VAT", null))));
    assertFormatError(
        "/party/identification/organisationId/others/0/schemeNameCode",
        withOthers(List.of(new VopWire.GenericOrganisationId("1", "VATNUM", null, null))));
    assertFormatError(
        "/party/identification/organisationId/lei",
        withParty(
            new VopWire.Party(
                null,
                new VopWire.Identification(
                    new VopWire.OrganisationId("5299009N8OZ9BFHT6V32", null, null)))));
    assertFormatError(
        "/party/identification/organisationId",
        withParty(new VopWire.Party(null, new VopWire.Identification(null))));
  }

  @Test
  void rejectsBadHeaders() {
    VopException id =
        assertThrows(
            VopException.class, () -> EpcVopCodec.decodeRequest("42", TIME, nameRequest()));
    assertEquals(VopErrorCode.FORMAT_ERROR, id.code());
    VopException time =
        assertThrows(
            VopException.class,
            () -> EpcVopCodec.decodeRequest(ID, "2024-08-12T15:19:21.120Z", nameRequest()));
    assertEquals(VopErrorCode.TIMESTAMP_INVALID, time.code());
  }

  @Test
  void aRequestSurvivesTheRoundTrip() {
    Iban iban = new Iban(IBAN);
    Bic responder = new Bic("ABCDBEBBXXX");
    Bic requester = new Bic("ABCDBEB0XXX");
    UnaryOperator<VopCheck> roundTrip =
        c ->
            EpcVopCodec.decodeRequest(
                EpcVopCodec.requestIdHeader(c),
                EpcVopCodec.timestampHeader(c),
                EpcVopCodec.encodeRequest(c));
    VopCheck byName =
        new VopCheck(
            UUID.randomUUID(),
            Instant.parse("2026-12-16T10:00:00.25Z").atOffset(ZoneOffset.UTC),
            iban,
            Optional.of("Jean Dupont"),
            Optional.empty(),
            responder,
            requester,
            Optional.of("sub-account 7"));
    assertEquals(byName, roundTrip.apply(byName));
    for (PartyIdentifier pid :
        List.of(
            PartyIdentifier.lei("5299009N8OZ9BFHT6V31"),
            PartyIdentifier.bic("DEUTDEFF"),
            PartyIdentifier.code("TXID", "DE123456789").withIssuer("BZSt"),
            PartyIdentifier.proprietary("Handelsregister", "HRB 12345"))) {
      VopCheck byId =
          new VopCheck(
              UUID.randomUUID(),
              byName.timestamp(),
              iban,
              Optional.empty(),
              Optional.of(pid),
              responder,
              requester,
              Optional.empty());
      assertEquals(byId, roundTrip.apply(byId), pid.toString());
    }
    VopWire.Request wire = EpcVopCodec.encodeRequest(byName);
    assertNull(wire.party().identification());
  }

  @Test
  void onlyTheElevenCharacterBicIsAcceptedOnTheWire() {
    // Rulebook AT-C002 and AT-D002 and the API specification's BICFI pattern: eleven characters.
    VopWire.Request ok = nameRequest();
    assertFormatError(
        "/partyAgent/financialInstitutionId/bicfi",
        new VopWire.Request(
            ok.party(), ok.partyAccount(), agent("ABCDBEBB"), ok.requestingAgent(), null));
    assertFormatError(
        "/requestingAgent/financialInstitutionId/bicfi",
        new VopWire.Request(
            ok.party(), ok.partyAccount(), ok.partyAgent(), agent("ABCDBEB0"), null));
  }

  @Test
  void writesEightCharacterBicsAsElevenCharacters() {
    VopCheck check =
        VopCheck.ofName(
            Iban.parse(IBAN), "Dupont Jean", Bic.parse("ABCDBEBB"), Bic.parse("ABCDBEB0"));
    VopWire.Request wire = EpcVopCodec.encodeRequest(check);
    assertEquals("ABCDBEBBXXX", wire.partyAgent().financialInstitutionId().bicfi());
    assertEquals("ABCDBEB0XXX", wire.requestingAgent().financialInstitutionId().bicfi());
  }

  @Test
  void writesAndReadsResponses() {
    VopWire.Response close = EpcVopCodec.encodeResponse(VopAnswer.closeMatch("Dupond Jean"));
    assertEquals(new VopWire.Response("CMTC", null, "Dupond Jean"), close);
    assertEquals(
        new VopWire.Response(null, "NOAP", null),
        EpcVopCodec.encodeResponse(VopAnswer.id(VopMatchCode.NOAP)));
    assertEquals(VopAnswer.closeMatch("Dupond Jean"), EpcVopCodec.decodeResponse(close));
    assertEquals(
        VopAnswer.name(VopMatchCode.MTCH),
        EpcVopCodec.decodeResponse(new VopWire.Response("MTCH", null, null)));
    for (VopWire.Response bad :
        List.of(
            new VopWire.Response("CMTC", null, null),
            new VopWire.Response("NMTC", null, "Dupond Jean"),
            new VopWire.Response(null, "CMTC", null),
            new VopWire.Response("MTCH", "MTCH", null),
            new VopWire.Response(null, null, null),
            new VopWire.Response("YES", null, null),
            new VopWire.Response("CMTC", null, " Dupond"))) {
      VopException e = assertThrows(VopException.class, () -> EpcVopCodec.decodeResponse(bad));
      assertEquals(VopErrorCode.FORMAT_ERROR, e.code(), bad.toString());
      assertFalse(e.getMessage().contains("Dupond"), e.getMessage());
    }
  }
}
