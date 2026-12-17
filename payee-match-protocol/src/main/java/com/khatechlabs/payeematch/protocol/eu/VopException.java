package com.khatechlabs.payeematch.protocol.eu;

import java.util.Optional;

/**
 * A VOP request or response that cannot be accepted, with the error to report. The detail never
 * contains a name, an IBAN or an identification code, because errors end up in logs.
 *
 * @author Navjyot Joshi
 */
public final class VopException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final VopErrorCode code;
  private final String detail;
  private final String pointer;

  /**
   * Creates an exception.
   *
   * @param code the EPC message code
   * @param detail what is wrong, without personal data
   * @param pointer JSON pointer to the offending part of the request, or null
   */
  public VopException(VopErrorCode code, String detail, String pointer) {
    super(code + ": " + detail + (pointer == null ? "" : " at " + pointer));
    this.code = code;
    this.detail = detail;
    this.pointer = pointer;
  }

  /** The EPC message code. */
  public VopErrorCode code() {
    return code;
  }

  /** What is wrong. */
  public String detail() {
    return detail;
  }

  /** JSON pointer to the offending part of the request, if known. */
  public Optional<String> pointer() {
    return Optional.ofNullable(pointer);
  }

  /** The error response body. */
  public VopWire.ProblemBody toProblemBody() {
    return new VopWire.ProblemBody(
        "about:blank", code.name(), code.title(), code.status(), detail, pointer);
  }
}
