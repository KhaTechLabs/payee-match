package com.khatechlabs.payeematch.protocol;

/**
 * Thrown by a {@link SchemeCodec} when a message cannot be decoded or encoded. Carries the problem
 * to report to the other side.
 *
 * @author Navjyot Joshi
 */
public final class SchemeException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  @SuppressWarnings("serial") // Problem is an immutable record; serialisation is not supported.
  private final Problem problem;

  /** Creates an exception for the given problem. */
  public SchemeException(Problem problem) {
    super(problem.title());
    this.problem = problem;
  }

  /** The problem to report. */
  public Problem problem() {
    return problem;
  }
}
