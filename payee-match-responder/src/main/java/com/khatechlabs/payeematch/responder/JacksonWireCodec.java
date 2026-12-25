package com.khatechlabs.payeematch.responder;

import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.SchemeCodec;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link WireCodec} for JSON messages: Jackson turns the body into the scheme's own request class
 * and the {@link SchemeCodec} turns that into a {@link PayeeCheckRequest}, and back again for the
 * answer. Problems are written as RFC 9457 problem details.
 *
 * @param <Q> the scheme's request message
 * @param <S> the scheme's response message
 *
 * @author Navjyot Joshi
 */
public final class JacksonWireCodec<Q, S> implements WireCodec {

  private final SchemeCodec<Q, S> codec;
  private final Class<Q> requestType;
  private final JsonMapper mapper;

  private JacksonWireCodec(SchemeCodec<Q, S> codec, Class<Q> requestType, JsonMapper mapper) {
    if (codec == null || requestType == null || mapper == null) {
      throw new IllegalArgumentException("codec, requestType and mapper are required");
    }
    this.codec = codec;
    this.requestType = requestType;
    this.mapper = mapper;
  }

  /** Wraps {@code codec}, whose request messages are of class {@code requestType}. */
  public static <Q, S> JacksonWireCodec<Q, S> of(
      SchemeCodec<Q, S> codec, Class<Q> requestType, JsonMapper mapper) {
    return new JacksonWireCodec<>(codec, requestType, mapper);
  }

  @Override
  public PayeeCheckRequest decodeRequest(byte[] body) {
    Q message;
    try {
      message = mapper.readValue(body, requestType);
    } catch (JacksonException e) {
      // Jackson's message can quote the body, so it is not passed on.
      throw ResponderProblems.malformed("Request body is not valid JSON for this API");
    }
    if (message == null) {
      throw ResponderProblems.malformed("Request body is empty");
    }
    return codec.decodeRequest(message);
  }

  @Override
  public byte[] encodeResponse(PayeeCheckResponse response) {
    return mapper.writeValueAsBytes(codec.encodeResponse(response));
  }

  @Override
  public byte[] encodeProblem(Problem problem) {
    Map<String, Object> json = new LinkedHashMap<>();
    json.put("type", problem.type().toString());
    json.put("title", problem.title());
    json.put("status", problem.status());
    problem.detail().ifPresent(d -> json.put("detail", d));
    problem.instance().ifPresent(i -> json.put("instance", i.toString()));
    return mapper.writeValueAsBytes(json);
  }
}
