package com.khatechlabs.payeematch.requester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.protocol.eu.Iban;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/**
 * A bulk request from a payer is one inter-PSP request for each IBAN (rulebook 3.2).
 *
 * @author Navjyot Joshi
 */
class EuBulkVerificationTest {

  private static final Iban GOOD = Iban.parse("DE89 3704 0044 0532 0130 00");
  private static final Iban OTHER = Iban.parse("FR14 2004 1010 0505 0001 3M02 606");

  /** Fails every check for {@code OTHER} and records the request ids it made. */
  private static final class Stub implements EuPayeeVerificationClient {
    final Set<UUID> ids = new HashSet<>();

    @Override
    public synchronized EuVerificationResult verify(EuPayeeCheck check) {
      UUID id = UUID.randomUUID();
      ids.add(id);
      return EuVerificationResult.failed(
          check.iban().equals(OTHER) ? VerificationFailure.TIMEOUT : VerificationFailure.BUSY,
          Optional.empty(),
          Optional.empty(),
          id,
          1,
          Duration.ZERO);
    }

    @Override
    public CompletableFuture<EuVerificationResult> verifyAsync(EuPayeeCheck check) {
      return CompletableFuture.supplyAsync(() -> verify(check));
    }
  }

  @Test
  void everyIbanIsARequestOfItsOwnAndTheOrderIsKept() {
    Stub client = new Stub();
    List<EuPayeeCheck> checks =
        List.of(
            EuPayeeCheck.name(GOOD, "Anna Becker"),
            EuPayeeCheck.name(OTHER, "Marie Dupont"),
            EuPayeeCheck.name(GOOD, "Hans Weiss"));

    List<EuVerificationResult> results = client.verifyAll(checks);

    assertEquals(3, results.size());
    assertEquals(3, client.ids.size());
    assertEquals(VerificationFailure.BUSY, results.get(0).failure().orElseThrow());
    assertEquals(VerificationFailure.TIMEOUT, results.get(1).failure().orElseThrow());
    assertEquals(VerificationFailure.BUSY, results.get(2).failure().orElseThrow());
  }

  @Test
  void anEmptyBulkRequestGivesNoResults() {
    assertTrue(new Stub().verifyAll(List.of()).isEmpty());
  }

  @Test
  void aBulkRequestIsLimitedAndHoldsNoNull() {
    Stub client = new Stub();
    List<EuPayeeCheck> tooMany = new ArrayList<>();
    for (int i = 0; i <= EuPayeeVerificationClient.MAX_BULK; i++) {
      tooMany.add(EuPayeeCheck.name(GOOD, "Anna Becker"));
    }
    assertThrows(IllegalArgumentException.class, () -> client.verifyAll(tooMany));
    List<EuPayeeCheck> withNull = new ArrayList<>();
    withNull.add(null);
    assertThrows(IllegalArgumentException.class, () -> client.verifyAll(withNull));
    assertThrows(IllegalArgumentException.class, () -> client.verifyAll(null));
    assertEquals(0, client.ids.size());
  }
}
