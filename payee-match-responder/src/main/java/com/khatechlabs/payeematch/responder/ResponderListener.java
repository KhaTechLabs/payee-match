package com.khatechlabs.payeematch.responder;

/**
 * Told about every request once it has been answered: for audit logs, metrics or the institution's
 * own monitoring. Exceptions thrown here are logged and otherwise ignored, so a failing listener
 * never changes an answer.
 *
 * <p>Implementations must be thread-safe and should not block.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface ResponderListener {

  /** Called after the answer to a request has been prepared. */
  void onCheck(CheckRecord record);
}
