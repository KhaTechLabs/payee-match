package com.khatechlabs.payeematch.protocol.eu.eds;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads an EDS file in JSON. Needs {@code tools.jackson.core:jackson-databind} 3.x on the class
 * path; the other formats do not. Keys the schema does not define are ignored.
 *
 * @author Navjyot Joshi
 */
final class EdsJsonReader {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private EdsJsonReader() {}

  static EdsRaw.File read(InputStream in) {
    JsonNode root;
    try {
      root = MAPPER.readTree(in);
    } catch (JacksonException e) {
      // Jackson's message can quote the content, so it is not passed on.
      throw new EdsFormatException("The file is not well-formed JSON");
    }
    if (root == null || !root.isObject() || !root.path("schemeParticipants").isArray()) {
      throw new EdsFormatException("Not an EDS file: no schemeParticipants list");
    }
    EdsRaw.Header header =
        new EdsRaw.Header(
            str(root, "product"),
            str(root, "fileType"),
            str(root, "fileDate"),
            str(root, "effectiveDateTime"));
    List<EdsRaw.Participant> participants = new ArrayList<>();
    for (JsonNode e : root.path("schemeParticipants")) {
      participants.add(participant(e));
    }
    return new EdsRaw.File(header, participants);
  }

  private static EdsRaw.Participant participant(JsonNode e) {
    if (!e.isObject()) {
      throw new EdsFormatException("A schemeParticipants entry is not an object");
    }
    EdsRaw.Participant p = new EdsRaw.Participant();
    p.bic = str(e, "participantBic");
    p.name = str(e, "participantName");
    p.countryCode = str(e, "countryCode");
    for (JsonNode nan : array(e, "nans")) {
      p.nans.add(scalar(nan));
    }
    for (JsonNode c : array(e, "operationalContacts")) {
      p.operationalContacts.add(str(c, "email"));
    }
    JsonNode scheme = e.path("scheme");
    if (scheme.isObject()) {
      p.schemeCodes.add(str(scheme, "code"));
      for (JsonNode u : array(scheme, "uris")) {
        p.uris.add(uri(u));
      }
      for (JsonNode r : array(scheme, "roles")) {
        p.roles.add(str(r, "code"));
      }
      for (JsonNode o : array(scheme, "options")) {
        p.options.add(
            new EdsRaw.Option(str(o, "code"), str(o, "readinessDate"), str(o, "leavingDate")));
      }
      p.readinessDate = str(scheme, "readinessDate");
      p.leavingDate = str(scheme, "leavingDate");
    }
    return p;
  }

  private static EdsRaw.Uri uri(JsonNode u) {
    List<String> bics = new ArrayList<>();
    for (JsonNode b : array(u, "accountHoldingBics")) {
      bics.add(scalar(b));
    }
    return new EdsRaw.Uri(
        str(u, "environment"),
        str(u, "operation"),
        str(u, "apiUri"),
        str(u, "apiVersion"),
        str(u, "priorityNumber"),
        bics,
        str(u, "startDateTime"),
        str(u, "endDateTime"),
        str(u, "note"));
  }

  /** The list under {@code key}, or an empty one; anything but an array is a format error. */
  private static Iterable<JsonNode> array(JsonNode parent, String key) {
    JsonNode n = parent.path(key);
    if (n.isMissingNode() || n.isNull()) {
      return List.of();
    }
    if (!n.isArray()) {
      throw new EdsFormatException(key + " must be a list");
    }
    return n;
  }

  private static String str(JsonNode parent, String key) {
    if (parent == null || !parent.isObject()) {
      return null;
    }
    return scalar(parent.path(key));
  }

  private static String scalar(JsonNode n) {
    if (n == null || n.isMissingNode() || n.isNull()) {
      return null;
    }
    if (n.isString() || n.isNumber()) {
      return n.asString();
    }
    throw new EdsFormatException("A value is not a string or number where one is expected");
  }
}
