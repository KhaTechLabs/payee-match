package com.khatechlabs.payeematch.responder.autoconfigure;

import com.khatechlabs.payeematch.protocol.eu.VopWire;
import com.khatechlabs.payeematch.responder.EuResponderEngine;
import com.khatechlabs.payeematch.responder.ResponderEngine;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Connects the {@link EuResponderEngine} to Spring MVC: reads the raw body, the {@code
 * X-Request-ID} and {@code X-Request-Timestamp} headers and the requester's certificate (from the
 * TLS connection, or in proxy mode from the header the gateway forwards it in), and writes the
 * engine's answer.
 *
 * @author Navjyot Joshi
 */
final class EuResponderEndpoint {

  private static final Logger LOG = LoggerFactory.getLogger(EuResponderEndpoint.class);
  private static final String CERTIFICATES = "jakarta.servlet.request.X509Certificate";
  private static final int MAX_CERTIFICATE_HEADER = 16 * 1024;

  private final EuResponderEngine engine;
  private final String certificateHeader;

  /**
   * Creates the endpoint.
   *
   * @param certificateHeader header carrying the forwarded certificate in proxy mode; null to read
   *     the certificate of the TLS connection
   */
  EuResponderEndpoint(EuResponderEngine engine, String certificateHeader) {
    this.engine = engine;
    this.certificateHeader = certificateHeader;
  }

  RouterFunction<ServerResponse> route(String path) {
    return RouterFunctions.route().POST(path, this::handle).build();
  }

  ServerResponse handle(ServerRequest request) throws IOException {
    HttpServletRequest servlet = request.servletRequest();
    byte[] body;
    try (InputStream in = servlet.getInputStream()) {
      // One byte more than allowed, so the engine can tell an oversized body.
      body = in.readNBytes(engine.maxBodyBytes() + 1);
    }
    ResponderEngine.Outbound out =
        engine.handle(
            new EuResponderEngine.Inbound(
                body,
                Optional.ofNullable(servlet.getHeader(VopWire.REQUEST_ID)),
                Optional.ofNullable(servlet.getHeader(VopWire.REQUEST_TIMESTAMP)),
                certificate(servlet)));
    return ServerResponse.status(out.status())
        .build(
            (req, res) -> {
              write(res, out);
              return null;
            });
  }

  /** Reads a certificate forwarded as URL-encoded PEM or as Base64 DER. */
  static Optional<X509Certificate> forwarded(String value) {
    byte[] bytes;
    try {
      // URL-encoded PEM has escapes such as %0A for its line breaks; neither raw PEM nor Base64
      // contains a %.
      String text =
          value.indexOf('%') >= 0 ? URLDecoder.decode(value, StandardCharsets.UTF_8) : value;
      bytes =
          text.startsWith("-----")
              ? text.getBytes(StandardCharsets.US_ASCII)
              : Base64.getMimeDecoder().decode(text);
      CertificateFactory factory = CertificateFactory.getInstance("X.509");
      return Optional.of(
          (X509Certificate) factory.generateCertificate(new ByteArrayInputStream(bytes)));
    } catch (IllegalArgumentException | CertificateException | ClassCastException e) {
      LOG.warn("Forwarded client certificate could not be read: {}", e.getClass().getSimpleName());
      return Optional.empty();
    }
  }

  private static void write(HttpServletResponse res, ResponderEngine.Outbound out)
      throws IOException {
    res.setContentType(out.contentType());
    res.setHeader("Cache-Control", "no-store");
    out.headers().forEach(res::setHeader);
    res.setContentLength(out.body().length);
    try (OutputStream os = res.getOutputStream()) {
      os.write(out.body());
    }
  }

  private Optional<X509Certificate> certificate(HttpServletRequest request) {
    if (certificateHeader == null) {
      Object value = request.getAttribute(CERTIFICATES);
      if (value instanceof X509Certificate[] chain && chain.length > 0) {
        return Optional.of(chain[0]);
      }
      return Optional.empty();
    }
    String value = request.getHeader(certificateHeader);
    if (value == null || value.isBlank() || value.length() > MAX_CERTIFICATE_HEADER) {
      return Optional.empty();
    }
    return forwarded(value.strip());
  }
}
