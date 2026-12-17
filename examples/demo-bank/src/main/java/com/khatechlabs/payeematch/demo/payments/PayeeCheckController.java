package com.khatechlabs.payeematch.demo.payments;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.uk.SortCode;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.requester.UkCopClient;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by Demo Bank's payment screen when a customer adds a new payee, before any money moves.
 *
 * <pre>
 * POST /api/payee-checks
 * {"sortCode":"11-22-33","accountNumber":"10000001","name":"Jonathan Smith","accountType":"PERSONAL"}
 * </pre>
 *
 * <p>In a real bank this sits behind online banking login and the customer's own limits; that is
 * left out here. Names are never logged.
 *
 * @author Navjyot Joshi
 */
@RestController
public class PayeeCheckController {

  /** Longest name accepted, as in the scheme's 140-character limit. */
  static final int MAX_NAME_LENGTH = 140;

  private final UkCopClient client;

  /** Sends checks with {@code client}. */
  public PayeeCheckController(UkCopClient client) {
    this.client = client;
  }

  /**
   * What the customer entered.
   *
   * @param sortCode six digits, with or without dashes or spaces
   * @param accountNumber eight digits
   * @param rollNumber building society roll number, if the payee has one
   * @param name the payee's name as the customer typed it
   * @param accountType PERSONAL or BUSINESS
   */
  public record PayeeCheckForm(
      String sortCode, String accountNumber, String rollNumber, String name, String accountType) {
    /** Leaves out what the customer typed, so a debug log of the request holds no payee. */
    @Override
    public String toString() {
      return "PayeeCheckForm[redacted]";
    }
  }

  /** Checks the payee and returns advice for the payment screen. */
  @PostMapping("/api/payee-checks")
  public ResponseEntity<?> check(@RequestBody PayeeCheckForm form) {
    PayeeCheckRequest request;
    try {
      request = toRequest(form);
    } catch (IllegalArgumentException e) {
      ProblemDetail problem =
          ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
      problem.setTitle("Check the payee details");
      return ResponseEntity.badRequest().body(problem);
    }
    return ResponseEntity.ok(PayeeAdvice.of(client.verify(request)));
  }

  /** Validates the form; messages name the field, never its value. */
  static PayeeCheckRequest toRequest(PayeeCheckForm form) {
    if (form == null) {
      throw new IllegalArgumentException("Enter the payee details");
    }
    SortCode sortCode;
    try {
      sortCode = SortCode.parse(form.sortCode() == null ? "" : form.sortCode());
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Enter a sort code of six digits", e);
    }
    String number = form.accountNumber() == null ? "" : form.accountNumber().strip();
    if (!number.matches("[0-9]{8}")) {
      throw new IllegalArgumentException("Enter an account number of eight digits");
    }
    String name = form.name() == null ? "" : form.name().strip();
    if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
      throw new IllegalArgumentException(
          "Enter the payee's name, up to " + MAX_NAME_LENGTH + " characters");
    }
    AccountType type;
    try {
      type = AccountType.valueOf(String.valueOf(form.accountType()).toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Choose a personal or business account", e);
    }
    if (type != AccountType.PERSONAL && type != AccountType.BUSINESS) {
      throw new IllegalArgumentException("Choose a personal or business account");
    }
    Optional<String> roll =
        Optional.ofNullable(form.rollNumber()).map(String::strip).filter(s -> !s.isEmpty());
    return new PayeeCheckRequest(new UkAccount(sortCode, number, roll), name, type);
  }
}
