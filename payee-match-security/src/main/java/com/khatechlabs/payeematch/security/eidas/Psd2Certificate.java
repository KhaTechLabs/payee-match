package com.khatechlabs.payeematch.security.eidas;

import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What an eIDAS certificate for PSD2 (ETSI TS 119 495) says about the payment service provider
 * holding it: the PSP identifier from the subject's organizationIdentifier, and from the qualified
 * certificate statements its roles, its national competent authority, and whether the certificate
 * is qualified and issued for website authentication (a QWAC).
 *
 * <p>Reading these fields does not establish trust. Whether the certificate chains to a qualified
 * trust service provider, is valid and not revoked is decided by the TLS trust configuration.
 *
 * @param identifier the PSP identifier, for example {@code PSDDE-BAFIN-123456}
 * @param roles the PSP roles in the PSD2 statement; empty if the statement is missing
 * @param authorityName the competent authority's name in the PSD2 statement, if present
 * @param authorityId the competent authority's identifier in the PSD2 statement, if present
 * @param qualified whether the certificate declares itself qualified (QcCompliance)
 * @param websiteAuthentication whether its qualified certificate type is website authentication
 *
 * @author Navjyot Joshi
 */
public record Psd2Certificate(
    Psd2Identifier identifier,
    Set<Psd2Role> roles,
    Optional<String> authorityName,
    Optional<String> authorityId,
    boolean qualified,
    boolean websiteAuthentication) {

  /** Subject attribute holding the PSP identifier (X.520 organizationIdentifier). */
  static final String ORGANIZATION_IDENTIFIER = "2.5.4.97";

  /** Extension holding the qualified certificate statements (RFC 3739). */
  static final String QC_STATEMENTS = "1.3.6.1.5.5.7.1.3";

  /** ETSI EN 319 412-5 QcCompliance. */
  static final String QC_COMPLIANCE = "0.4.0.1862.1.1";

  /** ETSI EN 319 412-5 QcType. */
  static final String QC_TYPE = "0.4.0.1862.1.6";

  /** ETSI EN 319 412-5 QcType for website authentication. */
  static final String QC_TYPE_WEB = "0.4.0.1862.1.6.3";

  /** ETSI TS 119 495 PSD2 statement. */
  static final String PSD2_STATEMENT = "0.4.0.19495.2";

  /** Validates and copies. */
  public Psd2Certificate {
    if (identifier == null) {
      throw new IllegalArgumentException("identifier must not be null");
    }
    roles =
        roles == null || roles.isEmpty()
            ? Set.of()
            : Collections.unmodifiableSet(EnumSet.copyOf(roles));
    authorityName = authorityName == null ? Optional.empty() : authorityName;
    authorityId = authorityId == null ? Optional.empty() : authorityId;
  }

  /** Whether the certificate is a qualified certificate for website authentication. */
  public boolean isQwac() {
    return qualified && websiteAuthentication;
  }

  /**
   * Reads a certificate. Empty if its subject has no PSD2 organizationIdentifier; a malformed
   * statements extension is ignored, leaving no roles and no qualified flags.
   */
  public static Optional<Psd2Certificate> from(X509Certificate certificate) {
    Optional<Psd2Identifier> id;
    try {
      id = organizationIdentifier(certificate);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    if (id.isEmpty()) {
      return Optional.empty();
    }
    Set<Psd2Role> roles = EnumSet.noneOf(Psd2Role.class);
    String[] authority = new String[2];
    boolean qualified = false;
    boolean web = false;
    try {
      for (Der.Element statement : statements(certificate)) {
        List<Der.Element> parts = statement.children();
        String oid = parts.get(0).oid();
        Der.Element info = parts.size() > 1 ? parts.get(1) : null;
        if (QC_COMPLIANCE.equals(oid)) {
          qualified = true;
        } else if (QC_TYPE.equals(oid) && info != null) {
          for (Der.Element type : info.children()) {
            web |= QC_TYPE_WEB.equals(type.oid());
          }
        } else if (PSD2_STATEMENT.equals(oid) && info != null) {
          psd2Statement(info, roles, authority);
        }
      }
    } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
      roles.clear();
      authority[0] = null;
      authority[1] = null;
      qualified = false;
      web = false;
    }
    return Optional.of(
        new Psd2Certificate(
            id.get(),
            roles,
            Optional.ofNullable(authority[0]),
            Optional.ofNullable(authority[1]),
            qualified,
            web));
  }

  /** Name ::= SEQUENCE OF SET OF SEQUENCE { type OID, value ANY }. */
  private static Optional<Psd2Identifier> organizationIdentifier(X509Certificate certificate) {
    Der.Element name = Der.parse(certificate.getSubjectX500Principal().getEncoded());
    name.expect(Der.SEQUENCE);
    for (Der.Element rdn : name.children()) {
      for (Der.Element attribute : rdn.children()) {
        List<Der.Element> typeAndValue = attribute.children();
        if (typeAndValue.size() == 2 && ORGANIZATION_IDENTIFIER.equals(typeAndValue.get(0).oid())) {
          String value = typeAndValue.get(1).string();
          Optional<Psd2Identifier> id = Psd2Identifier.parse(value);
          if (id.isPresent()) {
            return id;
          }
        }
      }
    }
    return Optional.empty();
  }

  private static List<Der.Element> statements(X509Certificate certificate) {
    byte[] extension = certificate.getExtensionValue(QC_STATEMENTS);
    if (extension == null) {
      return List.of();
    }
    Der.Element statements = Der.parse(extension).unwrap();
    statements.expect(Der.SEQUENCE);
    return statements.children();
  }

  /** PSD2QcType ::= SEQUENCE { rolesOfPSP RolesOfPSP, nCAName NCAName, nCAId NCAId }. */
  private static void psd2Statement(Der.Element info, Set<Psd2Role> roles, String[] authority) {
    List<Der.Element> parts = info.children();
    for (Der.Element role : parts.get(0).children()) {
      Psd2Role.ofOid(role.children().get(0).oid()).ifPresent(roles::add);
    }
    if (parts.size() > 1) {
      authority[0] = parts.get(1).string();
    }
    if (parts.size() > 2) {
      authority[1] = parts.get(2).string();
    }
  }
}
