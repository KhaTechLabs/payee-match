package com.khatechlabs.payeematch.demo.scheme;

import com.khatechlabs.payeematch.responder.SignerCheck;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Ties signing keys to participants for the responder: a request signed with a key is accepted only
 * from the participant that owns the key in the scheme directory.
 *
 * @author Navjyot Joshi
 */
@Configuration(proxyBeanMethods = false)
public class SchemeConfiguration {

  /** Checks that the requester named by the gateway owns the key that signed its request. */
  @Bean
  public SignerCheck signerCheck(SchemeKeys keys) {
    return SignerCheck.keyOwner(keys::ownerOfKey);
  }
}
