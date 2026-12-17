package com.khatechlabs.payeematch.protocol.eu.eds;

/**
 * An EDS file could not be read: it is not well-formed, breaks a rule of the EPC schema, or is
 * inconsistent. Nothing of the file is used when this is thrown. The message names the field and
 * the participant but does not repeat the value that was wrong.
 *
 * @author Navjyot Joshi
 */
public final class EdsFormatException extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  /** An error with a message. */
  public EdsFormatException(String message) {
    super(message);
  }

  /** An error with a message and a cause. */
  public EdsFormatException(String message, Throwable cause) {
    super(message, cause);
  }
}
