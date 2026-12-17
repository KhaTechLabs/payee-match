package com.khatechlabs.payeematch.protocol.eu;

/**
 * The roles a participant has in the VOP scheme, as the EPC Directory Service lists them (EDS local
 * file specification, appendix B).
 *
 * @author Navjyot Joshi
 */
public enum VopRole {
  /** {@code REQUES}: a requesting PSP. */
  REQUES,
  /** {@code RESPON}: a responding PSP. */
  RESPON
}
