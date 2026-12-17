package com.khatechlabs.payeematch.demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Demo Bank: a made-up bank that uses payee-match on both sides of UK Confirmation of Payee and,
 * for its euro branch, of EU Verification of Payee.
 *
 * <ul>
 *   <li><b>Answering:</b> other institutions check names against Demo Bank's accounts. The
 *       responder starter does the work; this application supplies the account lookup ({@link
 *       com.khatechlabs.payeematch.demo.ledger.LedgerDirectory}), the message codec ({@link
 *       com.khatechlabs.payeematch.demo.format.DemoCopCodec}) and the scheme keys ({@link
 *       com.khatechlabs.payeematch.demo.scheme.SchemeKeys}).
 *   <li><b>Sending:</b> before a customer pays someone new, the payment screen calls {@code POST
 *       /api/payee-checks}, which checks the name with the payee's institution through the
 *       requester and turns the answer into advice for the customer ({@link
 *       com.khatechlabs.payeematch.demo.payments.PayeeCheckController}).
 *   <li><b>EU:</b> the same for the euro branch. The responder starter answers on {@code POST
 *       /vop/v1/payee-verifications} from {@link
 *       com.khatechlabs.payeematch.demo.eu.EuLedgerDirectory}, and {@code POST
 *       /api/eu/payee-checks} verifies payees with other PSPs ({@link
 *       com.khatechlabs.payeematch.demo.eu.EuPayeeCheckController}).
 * </ul>
 *
 * <p>Not a real bank: accounts, sort codes, IBANs, BICs and keys are made up. See {@code README.md}
 * for running it against the sandbox.
 *
 * @author Navjyot Joshi
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class DemoBankApplication {

  /** Starts the application. */
  public static void main(String[] args) {
    SpringApplication.run(DemoBankApplication.class, args);
  }
}
