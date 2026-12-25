package com.khatechlabs.payeematch.security.tls;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * An SSL context together with the parameters that restrict it to the allowed protocol versions.
 * Pass both to the HTTP client or server, for example {@code
 * HttpClient.newBuilder().sslContext(setup.context()).sslParameters(setup.parameters())}.
 *
 * @param context keys and trust for mutual TLS
 * @param parameters allowed protocol versions; client certificate required on the server side
 *
 * @author Navjyot Joshi
 */
public record TlsSetup(SSLContext context, SSLParameters parameters) {
}
