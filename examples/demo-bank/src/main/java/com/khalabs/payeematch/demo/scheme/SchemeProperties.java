package com.khalabs.payeematch.demo.scheme;

import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * What Demo Bank knows about other participants from the scheme directory.
 *
 * @param keys public signing keys of other participants by key id ({@code kid}), as PEM files
 *     ({@code BEGIN PUBLIC KEY}); used to check signatures on requests and on answers
 * @author Navjyot Joshi
 */
@ConfigurationProperties("demo.scheme")
public record SchemeProperties(Map<String, Path> keys) {

  /** Copies the map. */
  public SchemeProperties {
    keys = keys == null ? Map.of() : Map.copyOf(keys);
  }
}
