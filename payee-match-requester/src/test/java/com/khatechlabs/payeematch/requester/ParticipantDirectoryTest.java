package com.khatechlabs.payeematch.requester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khatechlabs.payeematch.protocol.uk.SortCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Static and caching participant directories.
 *
 * @author Navjyot Joshi
 */
class ParticipantDirectoryTest {

  private static final Participant A = Participant.of("bank-a", "https://cop.bank-a.example/c");
  private static final Participant B = Participant.of("bank-b", "https://cop.bank-b.example/c");

  @Test
  void staticDirectoryFindsSingleCodesAndRanges() {
    ParticipantDirectory d =
        StaticParticipantDirectory.builder()
            .range("20-00-00", "20-99-99", A)
            .add("400530", B)
            .build();
    assertEquals(Optional.of(A), d.find(SortCode.parse("200000")));
    assertEquals(Optional.of(A), d.find(SortCode.parse("205555")));
    assertEquals(Optional.of(A), d.find(SortCode.parse("209999")));
    assertEquals(Optional.of(B), d.find(SortCode.parse("40-05-30")));
    assertEquals(Optional.empty(), d.find(SortCode.parse("210000")));
    assertEquals(Optional.empty(), d.find(SortCode.parse("199999")));
    assertEquals(Optional.empty(), d.find(SortCode.parse("400531")));
  }

  @Test
  void overlappingRangesAreRefused() {
    StaticParticipantDirectory.Builder b =
        StaticParticipantDirectory.builder().range("200000", "209999", A);
    assertThrows(IllegalArgumentException.class, () -> b.add("205000", B));
    assertThrows(IllegalArgumentException.class, () -> b.range("190000", "200000", B));
    assertThrows(IllegalArgumentException.class, () -> b.range("300000", "200000", B));
  }

  @Test
  void participantNeedsAnHttpEndpoint() {
    assertThrows(IllegalArgumentException.class, () -> Participant.of("x", "ftp://host/x"));
    assertThrows(IllegalArgumentException.class, () -> Participant.of("x", "/relative"));
    assertThrows(IllegalArgumentException.class, () -> Participant.of(" ", "https://host/x"));
  }

  @Test
  void cacheKeepsAnswersUntilTheyExpire() {
    Fixtures.MutableClock clock = new Fixtures.MutableClock(Instant.parse("2026-12-01T00:00:00Z"));
    AtomicInteger calls = new AtomicInteger();
    ParticipantDirectory slow =
        sortCode -> {
          calls.incrementAndGet();
          return sortCode.digits().startsWith("20") ? Optional.of(A) : Optional.empty();
        };
    CachingParticipantDirectory d =
        CachingParticipantDirectory.builder(slow)
            .ttl(Duration.ofMinutes(60))
            .notFoundTtl(Duration.ofMinutes(5))
            .clock(clock)
            .build();

    assertEquals(Optional.of(A), d.find(SortCode.parse("200000")));
    assertEquals(Optional.of(A), d.find(SortCode.parse("200000")));
    assertEquals(Optional.empty(), d.find(SortCode.parse("300000")));
    assertEquals(Optional.empty(), d.find(SortCode.parse("300000")));
    assertEquals(2, calls.get());

    clock.advance(Duration.ofMinutes(10));
    d.find(SortCode.parse("200000"));
    d.find(SortCode.parse("300000"));
    assertEquals(3, calls.get());

    clock.advance(Duration.ofMinutes(60));
    d.find(SortCode.parse("200000"));
    assertEquals(4, calls.get());
  }

  @Test
  void expiredAnswerIsUsedWhileTheDirectoryFails() {
    Fixtures.MutableClock clock = new Fixtures.MutableClock(Instant.parse("2026-12-01T00:00:00Z"));
    AtomicBoolean down = new AtomicBoolean();
    ParticipantDirectory flaky =
        sortCode -> {
          if (down.get()) {
            throw new IllegalStateException("down");
          }
          return Optional.of(A);
        };
    CachingParticipantDirectory d =
        CachingParticipantDirectory.builder(flaky)
            .ttl(Duration.ofMinutes(1))
            .staleIfError(Duration.ofMinutes(10))
            .clock(clock)
            .build();
    d.find(SortCode.parse("200000"));
    down.set(true);
    clock.advance(Duration.ofMinutes(5));
    assertEquals(Optional.of(A), d.find(SortCode.parse("200000")));
    clock.advance(Duration.ofMinutes(10));
    assertThrows(IllegalStateException.class, () -> d.find(SortCode.parse("200000")));
    assertThrows(IllegalStateException.class, () -> d.find(SortCode.parse("210000")));
  }

  @Test
  void fullCacheStartsAgain() {
    AtomicInteger calls = new AtomicInteger();
    CachingParticipantDirectory d =
        CachingParticipantDirectory.builder(
                sortCode -> {
                  calls.incrementAndGet();
                  return Optional.of(A);
                })
            .maxEntries(2)
            .build();
    d.find(SortCode.parse("100000"));
    d.find(SortCode.parse("100001"));
    d.find(SortCode.parse("100002"));
    d.find(SortCode.parse("100002"));
    assertEquals(3, calls.get());
    d.find(SortCode.parse("100000"));
    assertEquals(4, calls.get());
  }
}
