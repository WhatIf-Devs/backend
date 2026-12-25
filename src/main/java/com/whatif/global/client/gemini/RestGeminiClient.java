package com.whatif.global.client.gemini;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.whatif.global.client.gemini.GeminiClientException.Reason;
import com.whatif.global.config.GeminiConfig;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Gemini generateContent REST API 호출 (gemini.mode=real, 기본값).
 * 로그에는 purpose, model, Reason, HTTP 상태, 걸린 시간만 남긴다. 요청·응답 본문과 키는 남기지 않는다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "gemini.mode", havingValue = "real", matchIfMissing = true)
public class RestGeminiClient implements GeminiClient {

	private static final String API_KEY_HEADER = "x-goog-api-key";

	private final RestClient restClient;
	private final GeminiProperties properties;
	private final JsonMapper jsonMapper;

	public RestGeminiClient(@Qualifier(GeminiConfig.GEMINI_REST_CLIENT) RestClient restClient,
		GeminiProperties properties, JsonMapper jsonMapper) {
		this.restClient = restClient;
		this.properties = properties;
		this.jsonMapper = jsonMapper;
	}

	@Override
	public String generate(GeminiCall call) {
		long startNanos = System.nanoTime();
		if (!properties.hasApiKey()) {
			throw fail(call, Reason.NO_API_KEY, null, startNanos);
		}
		byte[] responseBody = send(call, startNanos);
		return extractText(call, responseBody, startNanos);
	}

	private byte[] send(GeminiCall call, long startNanos) {
		try {
			return restClient.post()
				.uri("/models/{model}:generateContent", call.model())
				.header(API_KEY_HEADER, properties.apiKey())
				.contentType(MediaType.APPLICATION_JSON)
				.body(jsonMapper.writeValueAsBytes(requestBody(call)))
				.retrieve()
				.body(byte[].class);
		} catch (RestClientResponseException e) {
			int status = e.getStatusCode().value();
			Reason reason = e.getStatusCode().is4xxClientError() ? Reason.CLIENT_ERROR : Reason.SERVER_ERROR;
			throw fail(call, reason, status, startNanos);
		} catch (ResourceAccessException e) {
			throw fail(call, isTimeout(e) ? Reason.TIMEOUT : Reason.SERVER_ERROR, null, startNanos);
		} catch (RestClientException e) {
			throw fail(call, Reason.SERVER_ERROR, null, startNanos);
		}
	}

	// ai/tests/run_gemini_eval.py의 call_gemini와 같은 본문. 선택 값은 있을 때만 넣는다
	private ObjectNode requestBody(GeminiCall call) {
		ObjectNode body = jsonMapper.createObjectNode();
		body.putObject("systemInstruction").putArray("parts").addObject().put("text", call.systemPrompt());
		ObjectNode content = body.putArray("contents").addObject();
		content.put("role", "user");
		content.putArray("parts").addObject().put("text", call.userJson());

		ObjectNode config = body.putObject("generationConfig");
		config.put("responseMimeType", "application/json");
		if (call.responseSchema() != null) {
			config.set("responseSchema", jsonMapper.readTree(call.responseSchema()));
		}
		if (call.temperature() != null) {
			config.put("temperature", call.temperature());
		}
		if (call.thinkingLevel() != null) {
			config.putObject("thinkingConfig").put("thinkingLevel", call.thinkingLevel());
		}
		return body;
	}

	// candidates[0].content.parts에서 thought가 아닌 text만 이어 붙이고, 그 결과가 JSON인지 확인한다
	private String extractText(GeminiCall call, byte[] responseBody, long startNanos) {
		if (responseBody == null || responseBody.length == 0) {
			throw fail(call, Reason.EMPTY, null, startNanos);
		}
		JsonNode parts;
		try {
			parts = jsonMapper.readTree(responseBody).path("candidates").path(0).path("content").path("parts");
		} catch (JacksonException e) {
			throw fail(call, Reason.MALFORMED, null, startNanos);
		}
		StringBuilder text = new StringBuilder();
		for (JsonNode part : parts) {
			if (!part.path("thought").asBoolean(false)) {
				text.append(part.path("text").asString(""));
			}
		}
		if (text.toString().isBlank()) {
			throw fail(call, Reason.EMPTY, null, startNanos);
		}
		try {
			jsonMapper.readTree(text.toString());
		} catch (JacksonException e) {
			throw fail(call, Reason.MALFORMED, null, startNanos);
		}
		return text.toString();
	}

	private static boolean isTimeout(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException) {
				return true;
			}
		}
		return false;
	}

	private static GeminiClientException fail(GeminiCall call, Reason reason, Integer status, long startNanos) {
		long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
		log.warn("Gemini 호출 실패 purpose={} model={} reason={} status={} elapsedMs={}",
			call.purpose(), call.model(), reason, status, elapsedMs);
		return new GeminiClientException(reason);
	}

}
