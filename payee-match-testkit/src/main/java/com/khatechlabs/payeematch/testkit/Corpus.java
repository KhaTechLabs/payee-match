package com.khatechlabs.payeematch.testkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Self-authored synthetic name lists bundled with the testkit. See each file's SOURCE header.
 *
 * @author Navjyot Joshi
 */
final class Corpus {

  private static final String BASE = "payeematch/testkit/corpora/";

  final Map<String, List<String>> givenByOrigin;
  final Map<String, List<String>> surnameByOrigin;
  final List<String[]> nicknames;
  final List<String[]> confusableGivenNames;
  final List<String> distinctiveWords;
  final List<String> descriptorWords;

  private Corpus() {
    givenByOrigin = byOrigin("given-names.txt");
    surnameByOrigin = byOrigin("surnames.txt");
    nicknames = pairs("nickname-pairs.txt");
    confusableGivenNames = pairs("confusable-given-names.txt");
    List<String> distinct = new ArrayList<>();
    List<String> descriptor = new ArrayList<>();
    List<String> current = distinct;
    for (String line : lines("business-words.txt")) {
      if (line.equals("[distinctive]")) {
        current = distinct;
      } else if (line.equals("[descriptor]")) {
        current = descriptor;
      } else {
        current.add(line);
      }
    }
    distinctiveWords = List.copyOf(distinct);
    descriptorWords = List.copyOf(descriptor);
  }

  static Corpus load() {
    return new Corpus();
  }

  private static Map<String, List<String>> byOrigin(String file) {
    Map<String, List<String>> map = new LinkedHashMap<>();
    for (String line : lines(file)) {
      int bar = line.indexOf('|');
      map.computeIfAbsent(line.substring(bar + 1), k -> new ArrayList<>())
          .add(line.substring(0, bar));
    }
    return map;
  }

  private static List<String[]> pairs(String file) {
    List<String[]> out = new ArrayList<>();
    for (String line : lines(file)) {
      int bar = line.indexOf('|');
      out.add(new String[] {line.substring(0, bar), line.substring(bar + 1)});
    }
    return out;
  }

  private static List<String> lines(String file) {
    List<String> out = new ArrayList<>();
    try (InputStream in = Corpus.class.getClassLoader().getResourceAsStream(BASE + file)) {
      if (in == null) {
        throw new IllegalStateException("Missing corpus file: " + file);
      }
      BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
      String line = reader.readLine();
      while (line != null) {
        String t = line.strip();
        if (!t.isEmpty() && !t.startsWith("#")) {
          out.add(t);
        }
        line = reader.readLine();
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }
}
