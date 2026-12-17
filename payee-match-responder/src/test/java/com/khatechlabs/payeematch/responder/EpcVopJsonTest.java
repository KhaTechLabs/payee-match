package com.khatechlabs.payeematch.responder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.khatechlabs.payeematch.protocol.eu.EpcVopCodec;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import com.khatechlabs.payeematch.protocol.eu.VopAnswer;
import com.khatechlabs.payeematch.protocol.eu.VopCheck;
import com.khatechlabs.payeematch.protocol.eu.VopMatchCode;
import com.khatechlabs.payeematch.protocol.eu.VopWire;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The EPC VOP records map to the JSON of the specification's examples with a plain Jackson mapper
 * that leaves out null fields and rejects unknown ones.
 *
 * @author Navjyot Joshi
 */
class EpcVopJsonTest {

  private static final JsonMapper JSON =
      JsonMapper.builder()
          .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .changeDefaultPropertyInclusion(
              incl -> JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, null))
          .build();

  private static final String ID = "123e4567-e89b-12d3-a456-426614174000";
  private static final String TIME = "2024-08-12T15:19:21.123Z";

  @Test
  void readsTheNameRequestOfTheSpecification() {
    String body =
        """
        {
          "party": { "name": "Dupont Jean" },
          "partyAccount": { "iban": "BE68539007547034" },
          "partyAgent": { "financialInstitutionId": { "bicfi": "ABCDBEBBXXX" } },
          "requestingAgent": { "financialInstitutionId": { "bicfi": "ABCDBEB0XXX" } }
        }
        """;
    VopCheck check =
        EpcVopCodec.decodeRequest(ID, TIME, JSON.readValue(body, VopWire.Request.class));
    assertEquals(Optional.of("Dupont Jean"), check.name());
    assertEquals("ABCDBEB0XXX", check.requester().value());
  }

  @Test
  void readsTheIdentificationRequestOfTheSpecification() {
    String body =
        """
        {
          "party": { "identification": { "organisationId": { "others": [
            { "identification": "ABC1234", "schemeNameCode": "TXID", "issuer": "BE" } ] } } },
          "partyAccount": { "iban": "BE68539007547034" },
          "partyAgent": { "financialInstitutionId": { "bicfi": "ABCDBEBBXXX" } },
          "requestingAgent": { "financialInstitutionId": { "bicfi": "ABCDBEB0XXX" } },
          "unstructuredRemittanceInformation": ["Wallet 42"]
        }
        """;
    VopCheck check =
        EpcVopCodec.decodeRequest(ID, TIME, JSON.readValue(body, VopWire.Request.class));
    PartyIdentifier pid = check.identifier().orElseThrow();
    assertEquals("TXID", pid.scheme());
    assertEquals(Optional.of("BE"), pid.issuer());
    assertEquals(Optional.of("Wallet 42"), check.accountInformation());

    String byBic =
        "{\"party\":{\"identification\":{\"organisationId\":{\"anyBIC\":\"ACMEBEBBXXX\"}}},"
            + "\"partyAccount\":{\"iban\":\"BE68539007547034\"},"
            + "\"partyAgent\":{\"financialInstitutionId\":{\"bicfi\":\"ABCDBEBBXXX\"}},"
            + "\"requestingAgent\":{\"financialInstitutionId\":{\"bicfi\":\"ABCDBEB0XXX\"}}}";
    assertEquals(
        PartyIdentifier.Kind.BIC,
        EpcVopCodec.decodeRequest(ID, TIME, JSON.readValue(byBic, VopWire.Request.class))
            .identifier()
            .orElseThrow()
            .kind());
  }

  @Test
  void anUnknownFieldIsRejected() {
    String body = "{\"party\":{\"name\":\"Dupont Jean\",\"nickname\":\"JD\"}}";
    assertThrows(JacksonException.class, () -> JSON.readValue(body, VopWire.Request.class));
  }

  @Test
  void writesTheResponsesOfTheSpecification() {
    assertEquals(
        "{\"partyNameMatch\":\"MTCH\"}",
        JSON.writeValueAsString(EpcVopCodec.encodeResponse(VopAnswer.name(VopMatchCode.MTCH))));
    assertEquals(
        "{\"partyNameMatch\":\"CMTC\",\"matchedName\":\"Dupond Jean\"}",
        JSON.writeValueAsString(EpcVopCodec.encodeResponse(VopAnswer.closeMatch("Dupond Jean"))));
    assertEquals(
        "{\"partyIdMatch\":\"NOAP\"}",
        JSON.writeValueAsString(EpcVopCodec.encodeResponse(VopAnswer.id(VopMatchCode.NOAP))));
    assertEquals(
        VopAnswer.closeMatch("Dupond Jean"),
        EpcVopCodec.decodeResponse(
            JSON.readValue(
                "{\"partyNameMatch\":\"CMTC\",\"matchedName\":\"Dupond Jean\"}",
                VopWire.Response.class)));
  }
}
