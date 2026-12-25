package com.khatechlabs.payeematch.protocol.eu.eds;

import java.util.ArrayList;
import java.util.List;

/**
 * What a reader found in an EDS file, as text, before {@link EdsMapper} checks and converts it. The
 * three readers (XML, JSON and CSV) all produce this, so the same rules apply to each.
 *
 * @author Navjyot Joshi
 */
final class EdsRaw {

  private EdsRaw() {}

  /** The attributes of the file: {@code null} fields when the format has none (CSV). */
  record Header(String product, String fileType, String fileDate, String effectiveDateTime) {}

  /** One scheme option of a participant. */
  record Option(String code, String readinessDate, String leavingDate) {}

  /** One address record. */
  record Uri(
      String environment,
      String operation,
      String apiUri,
      String apiVersion,
      String priorityNumber,
      List<String> accountHoldingBics,
      String startDateTime,
      String endDateTime,
      String note) {}

  /** One participant with its VOP scheme entry. */
  static final class Participant {
    final List<String> nans = new ArrayList<>();
    final List<String> operationalContacts = new ArrayList<>();
    final List<String> schemeCodes = new ArrayList<>();
    final List<String> roles = new ArrayList<>();
    final List<Option> options = new ArrayList<>();
    final List<Uri> uris = new ArrayList<>();
    String bic;
    String name;
    String countryCode;
    String readinessDate;
    String leavingDate;
  }

  /** The whole file. */
  record File(Header header, List<Participant> participants) {}
}
