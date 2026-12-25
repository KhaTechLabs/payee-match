package com.khatechlabs.payeematch.demo.payments;

import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How Demo Bank sends checks to other institutions. Every file is read once at startup.
 *
 * @param clientId Demo Bank's client id at the other institutions' authorisation servers
 * @param transport mutual TLS files
 * @param signing message and client assertion signing key
 * @param participants institutions Demo Bank can check names with, by sort code range
 * @param attemptTimeout time allowed for one attempt
 * @param deadline time allowed for the whole check, retries included
 * @param maxAttempts attempts per check, the first included
 *
 * @author Navjyot Joshi
 */
@ConfigurationProperties("demo.requester")
public record RequesterProperties(
    String clientId,
    Transport transport,
    Signing signing,
    List<ParticipantSettings> participants,
    @DefaultValue("3s") Duration attemptTimeout,
    @DefaultValue("5s") Duration deadline,
    @DefaultValue("2") int maxAttempts) {

  /** Copies the list. */
  public RequesterProperties {
    participants = participants == null ? List.of() : List.copyOf(participants);
  }

  /**
   * Mutual TLS files.
   *
   * @param certificate Demo Bank's transport certificate chain, PEM
   * @param privateKey its key, unencrypted PKCS#8 PEM; readable only by the application
   * @param trust the scheme's certificate authorities, PEM; nothing else is trusted
   */
  public record Transport(Path certificate, Path privateKey, Path trust) {}

  /**
   * Signing key for messages and client assertions.
   *
   * @param algorithm ES256 or PS256
   * @param kid the key's id, as registered in the scheme directory
   * @param privateKey the key, unencrypted PKCS#8 PEM
   */
  public record Signing(
      @DefaultValue("ES256") JwsAlgorithm algorithm, String kid, Path privateKey) {}

  /**
   * One institution Demo Bank sends checks to.
   *
   * @param id the institution's participant id
   * @param endpoint its check endpoint
   * @param tokenUri its authorisation server's token endpoint
   * @param firstSortCode first sort code of the range it serves
   * @param lastSortCode last sort code of the range, the same as the first for one sort code
   */
  public record ParticipantSettings(
      String id, URI endpoint, URI tokenUri, String firstSortCode, String lastSortCode) {}
}
