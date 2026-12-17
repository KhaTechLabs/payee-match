package com.khatechlabs.payeematch.responder.http;

import com.khatechlabs.payeematch.responder.AccessTokenVerifier;
import com.khatechlabs.payeematch.responder.CheckRecord;
import com.khatechlabs.payeematch.responder.Fixtures;
import com.khatechlabs.payeematch.responder.ResponderListener;
import com.khatechlabs.payeematch.responder.UkAccountDirectory;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * What an institution's application declares: an account directory, a codec for the scheme messages
 * and, in direct mode, a token verifier. Signing keys come from the tests.
 *
 * @author Navjyot Joshi
 */
@SpringBootConfiguration
@EnableAutoConfiguration
class TestApplication {

  /** Check records seen, for assertions. */
  static final List<CheckRecord> RECORDS = new CopyOnWriteArrayList<>();

  @Bean
  UkAccountDirectory directory() {
    return Fixtures::lookup;
  }

  @Bean
  Fixtures.TestCodec codec() {
    return new Fixtures.TestCodec();
  }

  @Bean
  ResponderListener recorder() {
    return RECORDS::add;
  }

  /** Accepts the token {@code t-1} when it comes over the connection of client {@code bank-a}. */
  @Bean
  AccessTokenVerifier tokens() {
    return (token, certificate) ->
        token.equals("t-1") && certificate.getSubjectX500Principal().getName().equals("CN=bank-a")
            ? Optional.of("bank-a")
            : Optional.empty();
  }
}
