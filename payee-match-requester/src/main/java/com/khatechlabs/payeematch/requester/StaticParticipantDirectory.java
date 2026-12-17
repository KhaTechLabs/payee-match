package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.uk.SortCode;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A directory held in memory: single sort codes and ranges of sort codes, each mapped to a
 * participant. Ranges must not overlap. Immutable and thread-safe.
 *
 * <pre>{@code
 * ParticipantDirectory directory = StaticParticipantDirectory.builder()
 *     .range("200000", "209999", Participant.of("bank-a", "https://cop.bank-a.example/check"))
 *     .add("400530", Participant.of("bank-b", "https://cop.bank-b.example/check"))
 *     .build();
 * }</pre>
 *
 * @author Navjyot Joshi
 */
public final class StaticParticipantDirectory implements ParticipantDirectory {

  private record Range(String last, Participant participant) {}

  private final NavigableMap<String, Range> ranges;

  private StaticParticipantDirectory(NavigableMap<String, Range> ranges) {
    this.ranges = ranges;
  }

  /** Starts a builder. */
  public static Builder builder() {
    return new Builder();
  }

  @Override
  public Optional<Participant> find(SortCode sortCode) {
    Map.Entry<String, Range> e = ranges.floorEntry(sortCode.digits());
    if (e == null || sortCode.digits().compareTo(e.getValue().last()) > 0) {
      return Optional.empty();
    }
    return Optional.of(e.getValue().participant());
  }

  /** Builder for {@link StaticParticipantDirectory}. */
  public static final class Builder {

    private final TreeMap<String, Range> ranges = new TreeMap<>();

    private Builder() {}

    /** Maps one sort code. */
    public Builder add(String sortCode, Participant participant) {
      return range(sortCode, sortCode, participant);
    }

    /** Maps the sort codes from {@code first} to {@code last}, both included. */
    public Builder range(String first, String last, Participant participant) {
      String from = SortCode.parse(first).digits();
      String to = SortCode.parse(last).digits();
      if (participant == null) {
        throw new IllegalArgumentException("participant must not be null");
      }
      if (from.compareTo(to) > 0) {
        throw new IllegalArgumentException("first sort code is after the last");
      }
      Map.Entry<String, Range> before = ranges.floorEntry(to);
      if (before != null && before.getValue().last().compareTo(from) >= 0) {
        throw new IllegalArgumentException(
            "sort codes " + from + "-" + to + " overlap an earlier range");
      }
      ranges.put(from, new Range(to, participant));
      return this;
    }

    /** Builds the directory. */
    public StaticParticipantDirectory build() {
      return new StaticParticipantDirectory(new TreeMap<>(ranges));
    }
  }
}
