package com.khatechlabs.payeematch.sandbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.protocol.eu.VopErrorCode;
import com.khatechlabs.payeematch.protocol.eu.VopMatchCode;
import com.khatechlabs.payeematch.requester.EpcVopClient;
import com.khatechlabs.payeematch.requester.EuPayeeCheck;
import com.khatechlabs.payeematch.requester.EuVerificationResult;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The sandbox with and without a character agreement (API specification 3.1): with one, names
 * beyond basic Latin are exchanged as they are; without, the responder refuses them.
 *
 * @author Navjyot Joshi
 */
class SandboxEuCharacterAgreementTest {

  @Test
  void withAnAgreementNamesBeyondBasicLatinAreExchangedAsTheyAre() throws Exception {
    try (PayeeMatchSandbox sandbox =
            PayeeMatchSandbox.builder()
                .euCharacterAgreement(SandboxEuScenarios.REQUESTER_BIC)
                .start();
        EpcVopClient client = sandbox.newEuClient()) {
      EuVerificationResult match =
          client.verify(EuPayeeCheck.name(SandboxEuScenarios.PERSONAL, "Jürgen Müller"));
      assertEquals(Optional.of(VopMatchCode.MTCH), match.code(), match.toString());

      EuVerificationResult close =
          client.verify(EuPayeeCheck.name(SandboxEuScenarios.PERSONAL, "Jürgen Mueler"));
      assertEquals(Optional.of(VopMatchCode.CMTC), close.code(), close.toString());
      assertEquals(Optional.of("Jürgen Müller"), close.matchedName());
    }
  }

  @Test
  void withoutAnAgreementTheResponderRefusesSuchNames() throws Exception {
    try (PayeeMatchSandbox sandbox = PayeeMatchSandbox.builder().start();
        EpcVopClient sendsAsGiven =
            sandbox
                .euClientBuilder()
                .characterAgreements(List.of(SandboxEuScenarios.BIC))
                .attemptTimeout(Duration.ofSeconds(2))
                .deadline(Duration.ofSeconds(4))
                .build();
        EpcVopClient converting = sandbox.newEuClient()) {
      EuVerificationResult refused =
          sendsAsGiven.verify(EuPayeeCheck.name(SandboxEuScenarios.PERSONAL, "Jürgen Müller"));
      assertFalse(refused.answered(), refused.toString());
      assertEquals(Optional.of(VopErrorCode.FORMAT_ERROR), refused.errorCode());

      // The client converts the name for a PSP it has no agreement with, so the check goes through
      // and the close-match name comes back in basic Latin.
      EuVerificationResult close =
          converting.verify(EuPayeeCheck.name(SandboxEuScenarios.PERSONAL, "Jürgen Mueler"));
      assertTrue(close.answered(), close.toString());
      assertEquals(Optional.of("Jurgen Muller"), close.matchedName());
    }
  }
}
