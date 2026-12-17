package com.khatechlabs.payeematch.demo.eu;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.Lei;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import com.khatechlabs.payeematch.requester.EpcVopClient;
import com.khatechlabs.payeematch.requester.EuPayeeCheck;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by Demo Bank's payment screen before a customer sends a euro credit transfer, as the
 * Instant Payments Regulation requires, before any money moves.
 *
 * <pre>
 * POST /api/eu/payee-checks
 * {"iban":"DE44 0000 0001 0000 0000 01","name":"Jürgen Müller"}
 * {"iban":"DE87000000010000000003","lei":"5299009N8OZ9BFHT6V31"}
 * </pre>
 *
 * <p>Give the payee's name, or for a business its LEI instead. The payee's bank is found from the
 * IBAN; a BIC the customer entered may be given with {@code bic}. In a real bank this sits behind
 * online banking login and the customer's own limits; that is left out here. Names, IBANs and codes
 * are never logged.
 *
 * @author Navjyot Joshi
 */
@RestController
public class EuPayeeCheckController {

  /** Longest name accepted, the scheme's 140-character limit. */
  static final int MAX_NAME_LENGTH = 140;

  private final EpcVopClient client;

  /** Sends checks with {@code client}. */
  public EuPayeeCheckController(EpcVopClient client) {
    this.client = client;
  }

  /**
   * What the customer entered.
   *
   * @param iban the payee's IBAN, with or without spaces
   * @param name the payee's name as the customer typed it; or else
   * @param lei the payee's Legal Entity Identifier, for a business
   * @param bic the payee's bank's BIC, if the customer gave one
   */
  public record EuPayeeCheckForm(String iban, String name, String lei, String bic) {
    /** Leaves out what the customer typed, so a debug log of the request holds no payee. */
    @Override
    public String toString() {
      return "EuPayeeCheckForm[redacted]";
    }
  }

  /** Checks the payee and returns advice for the payment screen. */
  @PostMapping("/api/eu/payee-checks")
  public ResponseEntity<?> check(@RequestBody EuPayeeCheckForm form) {
    EuPayeeCheck check;
    try {
      check = toCheck(form);
    } catch (IllegalArgumentException e) {
      ProblemDetail problem =
          ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
      problem.setTitle("Check the payee details");
      return ResponseEntity.badRequest().body(problem);
    }
    return ResponseEntity.ok(EuPayeeAdvice.of(client.verify(check), check.name().isPresent()));
  }

  /** Validates the form; messages name the field, never its value. */
  static EuPayeeCheck toCheck(EuPayeeCheckForm form) {
    if (form == null) {
      throw new IllegalArgumentException("Enter the payee details");
    }
    Iban iban =
        Iban.tryParse(form.iban())
            .orElseThrow(() -> new IllegalArgumentException("Enter a valid IBAN"));
    String name = blankToNull(form.name());
    String lei = blankToNull(form.lei());
    if ((name == null) == (lei == null)) {
      throw new IllegalArgumentException("Enter the payee's name, or a business's LEI, not both");
    }
    EuPayeeCheck check;
    if (name != null) {
      if (name.length() > MAX_NAME_LENGTH) {
        throw new IllegalArgumentException(
            "Enter the payee's name, up to " + MAX_NAME_LENGTH + " characters");
      }
      check = EuPayeeCheck.name(iban, name);
    } else {
      if (!Lei.isValid(lei)) {
        throw new IllegalArgumentException("Enter a valid LEI of 20 characters");
      }
      check = EuPayeeCheck.identifier(iban, PartyIdentifier.lei(lei));
    }
    String bic = blankToNull(form.bic());
    if (bic != null) {
      check =
          check.atBic(
              Bic.tryParse(bic)
                  .orElseThrow(() -> new IllegalArgumentException("Enter a valid BIC")));
    }
    return check;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
