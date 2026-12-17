package com.khatechlabs.payeematch.demo.scheme;

import com.khatechlabs.payeematch.security.jws.PublicKeyResolver;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Other participants' public signing keys, by key id. The responder starter uses this bean to check
 * signatures on incoming requests, and the requester uses it to check signatures on answers.
 *
 * <p>Here the keys come from PEM files listed in {@code demo.scheme.keys} and are read once at
 * startup. A real participant reads them from the scheme directory and refreshes them, so that new
 * and rotated keys are picked up without a restart.
 *
 * <p>It also knows which participant owns each key, from {@code demo.scheme.key-owners}, so the
 * responder accepts a signed request only from the participant whose key signed it.
 *
 * @author Navjyot Joshi
 */
@Component
public class SchemeKeys implements PublicKeyResolver {

  private static final String BEGIN = "-----BEGIN PUBLIC KEY-----";
  private static final String END = "-----END PUBLIC KEY-----";

  private final Map<String, PublicKey> keys;
  private final Map<String, String> owners;

  /** Reads every key in {@code properties}; fails startup if one cannot be read. */
  public SchemeKeys(SchemeProperties properties) {
    Map<String, PublicKey> loaded = new HashMap<>();
    for (Map.Entry<String, Path> e : properties.keys().entrySet()) {
      try {
        loaded.put(e.getKey(), read(e.getValue()));
      } catch (IOException | GeneralSecurityException ex) {
        throw new IllegalStateException(
            "Cannot read the public key for kid " + e.getKey() + " from " + e.getValue(), ex);
      }
    }
    this.keys = Map.copyOf(loaded);
    this.owners = properties.keyOwners();
  }

  @Override
  public Optional<PublicKey> resolve(String kid) {
    return Optional.ofNullable(keys.get(kid));
  }

  /** The participant that owns {@code kid}, or empty if the key is unknown. */
  public Optional<String> ownerOfKey(String kid) {
    return Optional.ofNullable(owners.get(kid));
  }

  /** Reads a PEM {@code PUBLIC KEY} (X.509 SubjectPublicKeyInfo) holding an EC or RSA key. */
  static PublicKey read(Path file) throws IOException, GeneralSecurityException {
    String text = Files.readString(file, StandardCharsets.US_ASCII);
    int begin = text.indexOf(BEGIN);
    int end = text.indexOf(END);
    if (begin < 0 || end < begin) {
      throw new InvalidKeySpecException("not a PEM public key (BEGIN PUBLIC KEY)");
    }
    byte[] der =
        Base64.getMimeDecoder().decode(text.substring(begin + BEGIN.length(), end).strip());
    X509EncodedKeySpec spec = new X509EncodedKeySpec(der);
    for (String algorithm : new String[] {"EC", "RSA"}) {
      try {
        return KeyFactory.getInstance(algorithm).generatePublic(spec);
      } catch (InvalidKeySpecException e) {
        // Try the next algorithm.
      }
    }
    throw new InvalidKeySpecException("neither an EC nor an RSA public key");
  }
}
