package com.khatechlabs.payeematch.responder.autoconfigure;

import com.khatechlabs.payeematch.responder.ResponderEngine;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.cert.X509Certificate;
import java.util.Optional;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Connects the {@link ResponderEngine} to Spring MVC: reads the raw body (signatures cover the
 * exact bytes, so no message conversion happens on the way in or out), the signature and
 * authorisation headers and the TLS client certificate, and writes the engine's answer unchanged.
 *
 * @author Navjyot Joshi
 */
final class ResponderEndpoint {

  private static final String CERTIFICATES = "jakarta.servlet.request.X509Certificate";

  private final ResponderEngine engine;
  private final String signatureHeader;
  private final String clientIdHeader;

  ResponderEndpoint(ResponderEngine engine, String signatureHeader, String clientIdHeader) {
    this.engine = engine;
    this.signatureHeader = signatureHeader;
    this.clientIdHeader =
        clientIdHeader == null || clientIdHeader.isBlank() ? null : clientIdHeader;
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
    Optional<String> forwarded =
        clientIdHeader == null ? Optional.empty() : header(servlet, clientIdHeader);
    ResponderEngine.Outbound out =
        engine.handle(
            new ResponderEngine.Inbound(
                body,
                header(servlet, signatureHeader),
                header(servlet, "Authorization"),
                certificate(servlet),
                forwarded));
    return ServerResponse.status(out.status())
        .build(
            (req, res) -> {
              write(res, out);
              return null;
            });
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

  private static Optional<String> header(HttpServletRequest request, String name) {
    return Optional.ofNullable(request.getHeader(name));
  }

  private static Optional<X509Certificate> certificate(HttpServletRequest request) {
    Object value = request.getAttribute(CERTIFICATES);
    if (value instanceof X509Certificate[] chain && chain.length > 0) {
      return Optional.of(chain[0]);
    }
    return Optional.empty();
  }
}
