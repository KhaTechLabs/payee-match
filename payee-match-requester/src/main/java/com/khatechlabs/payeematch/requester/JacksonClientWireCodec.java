package com.khatechlabs.payeematch.requester;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.SchemeCodec;
import com.khatechlabs.payeematch.protocol.SchemeException;
import java.net.URI;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link ClientWireCodec} for JSON messages: the {@link SchemeCodec} builds the scheme's own
 * request class and Jackson writes it, and the other way round for the answer. Needs {@code
 * tools.jackson.core:jackson-databind} 3.x on the class path.
 *
 * <p>Of an error answer only the problem type, title and status are kept. The detail is dropped
 * because it is free text from another institution and could end up in logs.
 *
 * @param <Q> the scheme's request message
 * @param <S> the scheme's response message
 *
 * @author Navjyot Joshi
 */
public final class JacksonClientWireCodec<Q, S> implements ClientWireCodec {

  private static final int MAX_TITLE = 200;

  private final SchemeCodec<Q, S> codec;
  private final Class<S> responseType;
  private final JsonMapper mapper;

  private JacksonClientWireCodec(
      SchemeCodec<Q, S> codec, Class<S> responseType, JsonMapper mapper) {
    if (codec == null || responseType == null || mapper == null) {
      throw new IllegalArgumentException("codec, responseType and mapper are required");
    }
    this.codec = codec;
    this.responseType = responseType;
    this.mapper = mapper;
  }

  /** Wraps {@code codec}, whose response messages are of class {@code responseType}. */
  public static <Q, S> JacksonClientWireCodec<Q, S> of(
      SchemeCodec<Q, S> codec, Class<S> responseType, JsonMapper mapper) {
    return new JacksonClientWireCodec<>(codec, responseType, mapper);
  }

  @Override
  public byte[] encodeRequest(PayeeCheckRequest request) {
    return mapper.writeValueAsBytes(codec.encodeRequest(request));
  }

  @Override
  public PayeeCheckResponse decodeResponse(byte[] body) {
    S message;
    try {
      message = mapper.readValue(body, responseType);
    } catch (JacksonException e) {
      // Jackson's message can quote the body, so it is not passed on.
      throw new SchemeException(Problem.of(502, "Invalid response", "Response is not valid JSON"));
    }
    if (message == null) {
      throw new SchemeException(Problem.of(502, "Invalid response", "Response body is empty"));
    }
    return codec.decodeResponse(message);
  }

  @Override
  public Optional<Problem> decodeProblem(int status, byte[] body) {
    if (status < 400 || status > 599 || body == null || body.length == 0) {
      return Optional.empty();
    }
    try {
      JsonNode json = mapper.readTree(body);
      if (json == null || !json.isObject()) {
        return Optional.empty();
      }
      String title = clean(json.path("title").asString(""));
      if (title.isEmpty()) {
        return Optional.empty();
      }
      URI type = null;
      String typeText = json.path("type").asString("");
      if (!typeText.isEmpty()) {
        try {
          type = URI.create(typeText);
        } catch (IllegalArgumentException e) {
          type = null;
        }
      }
      return Optional.of(new Problem(type, title, status, Optional.empty(), Optional.empty()));
    } catch (JacksonException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static String clean(String text) {
    StringBuilder out = new StringBuilder(Math.min(text.length(), MAX_TITLE));
    for (int i = 0; i < text.length() && out.length() < MAX_TITLE; i++) {
      char ch = text.charAt(i);
      out.append(Character.isISOControl(ch) ? ' ' : ch);
    }
    return out.toString().strip();
  }
}
