package com.khatechlabs.payeematch.security.tls;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;

/**
 * Builds the TLS setup for mutual TLS: the institution's own certificate and key, and the
 * certificate authorities it trusts.
 *
 * <pre>{@code
 * TlsSetup tls = TlsContextBuilder.create()
 *     .pkcs12(Path.of("transport.p12"), password)
 *     .trustPem(Path.of("scheme-ca.pem"))
 *     .build();
 * }</pre>
 *
 * <p>Keys can come from a PKCS#12 file, PEM files, or any {@link KeyStore}, including one backed by
 * a hardware security module through a PKCS#11 provider. Only TLS 1.3 and 1.2 are allowed by
 * default. Passwords are copied and cleared after use; nothing is logged.
 *
 * @author Navjyot Joshi
 */
public final class TlsContextBuilder {

  private static final String ALIAS = "transport";

  private KeyStore keyStore;
  private char[] keyPassword;
  private KeyStore trustStore;
  private String[] protocols = {"TLSv1.3", "TLSv1.2"};
  private boolean requireClientCertificate = true;

  private TlsContextBuilder() {}

  /** Starts a builder. */
  public static TlsContextBuilder create() {
    return new TlsContextBuilder();
  }

  /** Own certificate and key from a key store, for example a PKCS#11 (HSM) key store. */
  public TlsContextBuilder keyStore(KeyStore store, char[] password) {
    this.keyStore = store;
    this.keyPassword = password == null ? new char[0] : password.clone();
    return this;
  }

  /** Own certificate and key from a PKCS#12 file. */
  public TlsContextBuilder pkcs12(Path file, char[] password)
      throws IOException, GeneralSecurityException {
    KeyStore store = KeyStore.getInstance("PKCS12");
    try (InputStream in = Files.newInputStream(file)) {
      store.load(in, password);
    }
    return keyStore(store, password);
  }

  /**
   * Own certificate chain and key from PEM files. The key must be unencrypted PKCS#8 ({@code BEGIN
   * PRIVATE KEY}); keep it readable only by the service.
   */
  public TlsContextBuilder pem(Path certificateChain, Path privateKey)
      throws IOException, GeneralSecurityException {
    List<X509Certificate> chain = Pem.certificates(certificateChain);
    PrivateKey key = Pem.privateKey(privateKey);
    KeyStore store = KeyStore.getInstance("PKCS12");
    store.load(null, null);
    char[] generated = new char[0];
    store.setKeyEntry(ALIAS, key, generated, chain.toArray(new Certificate[0]));
    return keyStore(store, generated);
  }

  /** Trusted certificate authorities from a key store. */
  public TlsContextBuilder trustStore(KeyStore store) {
    this.trustStore = store;
    return this;
  }

  /** Trusted certificate authorities from a PEM file holding one or more certificates. */
  public TlsContextBuilder trustPem(Path caCertificates)
      throws IOException, GeneralSecurityException {
    KeyStore store = KeyStore.getInstance("PKCS12");
    store.load(null, null);
    int i = 0;
    for (X509Certificate c : Pem.certificates(caCertificates)) {
      store.setCertificateEntry("ca-" + i++, c);
    }
    return trustStore(store);
  }

  /** Allowed protocol versions; default TLSv1.3 and TLSv1.2. */
  public TlsContextBuilder protocols(String... values) {
    if (values == null || values.length == 0) {
      throw new IllegalArgumentException("at least one protocol is required");
    }
    this.protocols = values.clone();
    return this;
  }

  /** Whether a server built from this setup demands a client certificate; default true. */
  public TlsContextBuilder requireClientCertificate(boolean value) {
    this.requireClientCertificate = value;
    return this;
  }

  /**
   * Builds the setup.
   *
   * @throws IllegalStateException if no trusted authorities were given; the JDK default trust store
   *     is never used implicitly, because scheme connections trust only the scheme's CA
   */
  public TlsSetup build() throws GeneralSecurityException {
    if (trustStore == null) {
      throw new IllegalStateException("trusted certificate authorities are required");
    }
    TrustManagerFactory tmf =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    tmf.init(trustStore);
    KeyManagerFactory kmf = null;
    if (keyStore != null) {
      kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
      try {
        kmf.init(keyStore, keyPassword);
      } finally {
        Arrays.fill(keyPassword, '\0');
      }
    }
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(
        kmf == null ? null : kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());
    SSLParameters parameters = new SSLParameters();
    parameters.setProtocols(protocols.clone());
    parameters.setNeedClientAuth(requireClientCertificate);
    return new TlsSetup(context, parameters);
  }
}
