package com.khatechlabs.payeematch.protocol.eu;

/**
 * Message codes of a VOP error response, with the HTTP status each is sent with.
 *
 * @author Navjyot Joshi
 */
public enum VopErrorCode {
  /**
   * The request is not in the expected format: malformed JSON, a missing or unknown field, two
   * fields that exclude each other, an invalid value, or an identification code type the responding
   * PSP does not support.
   */
  FORMAT_ERROR(400, "Format error"),
  /** The request timestamp is malformed, in the future or too old. */
  TIMESTAMP_INVALID(400, "Timestamp invalid"),
  /**
   * The client is not recognised: its certificate is valid but it is not in the scheme directory.
   */
  CLIENT_INVALID(401, "Client invalid"),
  /**
   * The client's certificate and the request disagree with the directory, for example the
   * authorisation number in the certificate does not belong to the requesting BIC.
   */
  CLIENT_INCONSISTENT(401, "Client inconsistent");

  private final int status;
  private final String title;

  VopErrorCode(int status, String title) {
    this.status = status;
    this.title = title;
  }

  /** The HTTP status sent with this code. */
  public int status() {
    return status;
  }

  /** A short title for the problem body. */
  public String title() {
    return title;
  }
}
