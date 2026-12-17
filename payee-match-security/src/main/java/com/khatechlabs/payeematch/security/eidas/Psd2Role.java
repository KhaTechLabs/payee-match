package com.khatechlabs.payeematch.security.eidas;

import java.util.Optional;

/**
 * Roles of a payment service provider in an eIDAS certificate for PSD2 (ETSI TS 119 495).
 *
 * @author Navjyot Joshi
 */
public enum Psd2Role {
  /** Account servicing. */
  PSP_AS("0.4.0.19495.1.1"),
  /** Payment initiation. */
  PSP_PI("0.4.0.19495.1.2"),
  /** Account information. */
  PSP_AI("0.4.0.19495.1.3"),
  /** Issuing of card-based payment instruments. */
  PSP_IC("0.4.0.19495.1.4");

  private final String oid;

  Psd2Role(String oid) {
    this.oid = oid;
  }

  /** The object identifier of the role. */
  public String oid() {
    return oid;
  }

  /** The role with this object identifier, if it is one of the four. */
  public static Optional<Psd2Role> ofOid(String oid) {
    for (Psd2Role role : values()) {
      if (role.oid.equals(oid)) {
        return Optional.of(role);
      }
    }
    return Optional.empty();
  }
}
