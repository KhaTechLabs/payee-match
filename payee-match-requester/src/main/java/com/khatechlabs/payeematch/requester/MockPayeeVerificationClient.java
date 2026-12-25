package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.protocol.uk.UkCopResponder;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * A {@link PayeeVerificationClient} that answers in memory, for tests and demos of the payer's own
 * application. Nothing is sent over the network.
 *
 * <p>Fixed answers and failures can be set per account. Other accounts are answered by a real
 * {@link UkCopResponder} over a lookup function if one is given, which runs the same name matching
 * a responder would; otherwise they end with {@link VerificationFailure#NOT_IN_DIRECTORY}.
 *
 * <pre>{@code
 * PayeeVerificationClient client = MockPayeeVerificationClient.builder()
 *     .responder(new UkCopResponder(matcher), myTestAccounts::lookup)
 *     .fail(UkAccount.of("40-00-00", "99999999"), VerificationFailure.TIMEOUT)
 *     .build();
 * }</pre>
 *
 * @author Navjyot Joshi
 */
public final class MockPayeeVerificationClient implements PayeeVerificationClient {

  private static final String PARTICIPANT = "mock";

  private final Map<UkAccount, PayeeCheckResponse> answers;
  private final Map<UkAccount, VerificationFailure> failures;
  private final UkCopResponder responder;
  private final Function<UkAccount, AccountLookup> lookup;

  private MockPayeeVerificationClient(Builder b) {
    this.answers = Map.copyOf(b.answers);
    this.failures = Map.copyOf(b.failures);
    this.responder = b.responder;
    this.lookup = b.lookup;
  }

  /** Starts a builder. */
  public static Builder builder() {
    return new Builder();
  }

  @Override
  public VerificationResult verify(PayeeCheckRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("request must not be null");
    }
    if (!(request.account() instanceof UkAccount account)) {
      throw new IllegalArgumentException("only UK accounts are supported");
    }
    String id = UUID.randomUUID().toString();
    VerificationFailure failure = failures.get(account);
    if (failure != null) {
      return VerificationResult.failed(
          failure, Optional.empty(), Optional.of(PARTICIPANT), id, 1, Duration.ZERO);
    }
    PayeeCheckResponse answer = answers.get(account);
    if (answer == null && responder != null) {
      answer = responder.respond(request, lookup.apply(account));
    }
    if (answer == null) {
      return VerificationResult.failed(
          VerificationFailure.NOT_IN_DIRECTORY,
          Optional.empty(),
          Optional.empty(),
          id,
          0,
          Duration.ZERO);
    }
    return VerificationResult.answered(answer, PARTICIPANT, id, 1, Duration.ZERO);
  }

  @Override
  public CompletableFuture<VerificationResult> verifyAsync(PayeeCheckRequest request) {
    try {
      return CompletableFuture.completedFuture(verify(request));
    } catch (RuntimeException e) {
      // Report the failure through the future, as verifyAsync promises.
      return CompletableFuture.failedFuture(e);
    }
  }

  /** Builder for {@link MockPayeeVerificationClient}. */
  public static final class Builder {

    private final Map<UkAccount, PayeeCheckResponse> answers = new HashMap<>();
    private final Map<UkAccount, VerificationFailure> failures = new HashMap<>();
    private UkCopResponder responder;
    private Function<UkAccount, AccountLookup> lookup;

    private Builder() {}

    /** Always gives {@code response} for {@code account}, whatever the name. */
    public Builder answer(UkAccount account, PayeeCheckResponse response) {
      if (account == null || response == null) {
        throw new IllegalArgumentException("account and response are required");
      }
      answers.put(account, response);
      return this;
    }

    /** Always fails checks for {@code account} with {@code failure}. */
    public Builder fail(UkAccount account, VerificationFailure failure) {
      if (account == null || failure == null) {
        throw new IllegalArgumentException("account and failure are required");
      }
      failures.put(account, failure);
      return this;
    }

    /** Answers other accounts with {@code responder} over the accounts {@code lookup} finds. */
    public Builder responder(UkCopResponder responder, Function<UkAccount, AccountLookup> lookup) {
      if (responder == null || lookup == null) {
        throw new IllegalArgumentException("responder and lookup are required");
      }
      this.responder = responder;
      this.lookup = lookup;
      return this;
    }

    /** Builds the client. */
    public MockPayeeVerificationClient build() {
      return new MockPayeeVerificationClient(this);
    }
  }
}
