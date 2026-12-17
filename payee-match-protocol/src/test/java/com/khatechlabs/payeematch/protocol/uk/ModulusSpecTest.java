package com.khatechlabs.payeematch.protocol.uk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Vocalink's published test cases ("Validating account numbers: UK modulus checking", chapter 3),
 * run against Vocalink's own tables. The tables are not part of this project, so the test is
 * skipped unless both files are supplied:
 *
 * <pre>
 * mvn -pl payee-match-protocol test -Dpayeematch.modulus.weights=/path/valacdos.txt
 *     -Dpayeematch.modulus.substitutions=/path/scsubtab.txt
 * </pre>
 *
 * <p>Sort codes in the cases may not be in use; they exist only to exercise the rules.
 *
 * @author Navjyot Joshi
 */
class ModulusSpecTest {

  @ParameterizedTest(name = "case {index}: {0} {1} valid={2}")
  @CsvSource({
    "089999,66374958,true", "107999,88837491,true", "202959,63748472,true",
    "871427,46238510,true", "872427,46238510,true", "871427,09123496,true",
    "871427,99123496,true", "820000,73688637,true", "827999,73988638,true",
    "827101,28748352,true", "134020,63849203,true", "118765,64371389,true",
    "200915,41011166,true", "938611,07806039,true", "938600,42368003,true",
    "938063,55065200,true", "772798,99345694,true", "086090,06774744,true",
    "309070,02355688,true", "309070,12345668,true", "309070,12345677,true",
    "309070,99345694,true", "938063,15764273,false", "938063,15764264,false",
    "938063,15763217,false", "118765,64371388,false", "203099,66831036,false",
    "203099,58716970,false", "089999,66374959,false", "107999,88837493,false",
    "074456,12345112,true", "070116,34012583,true", "074456,11104102,true",
    "180002,00000190,true"
  })
  void vocalinkTestCase(String sortCode, String account, boolean valid) throws IOException {
    String weights = System.getProperty("payeematch.modulus.weights");
    String substitutions = System.getProperty("payeematch.modulus.substitutions");
    assumeTrue(weights != null && substitutions != null, "Vocalink tables not supplied");
    ModulusChecker checker = ModulusChecker.load(Path.of(weights), Path.of(substitutions));
    ModulusResult result = checker.check(SortCode.parse(sortCode), account);
    assertEquals(valid, result != ModulusResult.INVALID, result.name());
  }
}
