package com.whatif.global.client.gemini;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.whatif.global.client.gemini.GeminiClientException.Reason;
import com.whatif.global.client.gemini.GeminiProperties.Mode;

import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class RestGeminiClientTest {

	private static final String BASE_URL = "https://gemini.test/v1beta";
	private static final String TEST_KEY = "test-key-not-real";
	private static final String URL = BASE_URL + "/models/test-model:generateContent";
	private static final String SYSTEM_PROMPT = "시스템 지시문";
	private static final String USER_JSON = "{\"question\":\"비밀 질문 원문\"}";
	private static final String SCHEMA = "{\"type\":\"OBJECT\",\"properties\":{\"type\":{\"type\":\"STRING\"}}}";
	private static final String ERROR_BODY = "{\"error\":{\"message\":\"응답 본문 비밀\"}}";

	private MockRestServiceServer server;
	private RestGeminiClient client;

	@BeforeEach
	void setUp() {
		client = clientWithKey(TEST_KEY);
	}

	private RestGeminiClient clientWithKey(String apiKey) {
		GeminiProperties properties = new GeminiProperties(Mode.REAL, apiKey, BASE_URL, "test-model", "test-model",
			Duration.ofSeconds(3), Duration.ofSeconds(20));
		RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
		server = MockRestServiceServer.bindTo(builder).build();
		return new RestGeminiClient(builder.build(), properties, JsonMapper.builder().build());
	}

	private static GeminiCall call() {
		return new GeminiCall("interpret", "test-model", SYSTEM_PROMPT, USER_JSON, SCHEMA, 0.2, "low");
	}

	private static String response(String partsJson) {
		return "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":" + partsJson + "}}]}";
	}

	@Test
	@DisplayName("성공하면 모델이 낸 JSON 문자열을 돌려준다")
	void success() {
		server.expect(requestTo(URL))
			.andRespond(withSuccess(response("[{\"text\":\"{\\\"type\\\":\\\"change\\\"}\"}]"), MediaType.APPLICATION_JSON));

		assertThat(client.generate(call())).isEqualTo("{\"type\":\"change\"}");
		server.verify();
	}

	@Test
	@DisplayName("thought가 true인 부분은 빼고 나머지 text를 이어 붙인다")
	void skipsThoughtParts() {
		String parts = "[{\"text\":\"생각 중...\",\"thought\":true},{\"text\":\"{\\\"a\\\":\"},{\"text\":\"1}\"}]";
		server.expect(requestTo(URL)).andRespond(withSuccess(response(parts), MediaType.APPLICATION_JSON));

		assertThat(client.generate(call())).isEqualTo("{\"a\":1}");
	}

	@Test
	@DisplayName("키는 x-goog-api-key 헤더로, 본문은 call_gemini와 같은 모양으로 보낸다")
	void sendsKeyHeaderAndBody() {
		server.expect(requestTo(URL))
			.andExpect(method(HttpMethod.POST))
			.andExpect(header("x-goog-api-key", TEST_KEY))
			.andExpect(jsonPath("$.systemInstruction.parts[0].text").value(SYSTEM_PROMPT))
			.andExpect(jsonPath("$.contents[0].role").value("user"))
			.andExpect(jsonPath("$.contents[0].parts[0].text").value(USER_JSON))
			.andExpect(jsonPath("$.generationConfig.responseMimeType").value("application/json"))
			.andExpect(jsonPath("$.generationConfig.responseSchema.type").value("OBJECT"))
			.andExpect(jsonPath("$.generationConfig.temperature").value(0.2))
			.andExpect(jsonPath("$.generationConfig.thinkingConfig.thinkingLevel").value("low"))
			.andRespond(withSuccess(response("[{\"text\":\"{}\"}]"), MediaType.APPLICATION_JSON));

		client.generate(call());
		server.verify();
	}

	@Test
	@DisplayName("선택 값(스키마, 온도, 생각 수준)이 null이면 본문에 넣지 않는다")
	void omitsNullOptions() {
		server.expect(requestTo(URL))
			.andExpect(jsonPath("$.generationConfig.responseSchema").doesNotExist())
			.andExpect(jsonPath("$.generationConfig.temperature").doesNotExist())
			.andExpect(jsonPath("$.generationConfig.thinkingConfig").doesNotExist())
			.andRespond(withSuccess(response("[{\"text\":\"{}\"}]"), MediaType.APPLICATION_JSON));

		client.generate(new GeminiCall("summary", "test-model", SYSTEM_PROMPT, USER_JSON, null, null, null));
		server.verify();
	}

	@ParameterizedTest(name = "HTTP {0} → {1}")
	@CsvSource({"400, CLIENT_ERROR", "403, CLIENT_ERROR", "429, CLIENT_ERROR", "500, SERVER_ERROR", "503, SERVER_ERROR"})
	@DisplayName("HTTP 오류는 4xx면 CLIENT_ERROR, 5xx면 SERVER_ERROR")
	void httpErrors(int status, Reason expected) {
		server.expect(requestTo(URL))
			.andRespond(withStatus(HttpStatus.valueOf(status)).contentType(MediaType.APPLICATION_JSON).body(ERROR_BODY));

		assertThat(reasonOf(call())).isEqualTo(expected);
	}

	@Test
	@DisplayName("읽기 시간 초과는 TIMEOUT")
	void timeout() {
		server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

		assertThat(reasonOf(call())).isEqualTo(Reason.TIMEOUT);
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', value = {
		"candidates 없음|{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}",
		"candidates 빈 배열|{\"candidates\":[]}",
		"parts 없음|{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}",
		"text가 공백|{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"  \"}]}}]}",
		"thought만 있음|{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{}\",\"thought\":true}]}}]}"
	})
	@DisplayName("candidates가 없거나 text가 비면 EMPTY")
	void empty(String caseName, String body) {
		server.expect(requestTo(URL)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

		assertThat(reasonOf(call())).isEqualTo(Reason.EMPTY);
	}

	@Test
	@DisplayName("모델이 낸 text가 JSON이 아니면(예: 토큰 한도로 잘림) MALFORMED")
	void malformedText() {
		server.expect(requestTo(URL))
			.andRespond(withSuccess(response("[{\"text\":\"{\\\"type\\\":\\\"cha\"}]"), MediaType.APPLICATION_JSON));

		assertThat(reasonOf(call())).isEqualTo(Reason.MALFORMED);
	}

	@Test
	@DisplayName("응답 본문 자체가 JSON이 아니면 MALFORMED")
	void malformedBody() {
		server.expect(requestTo(URL)).andRespond(withSuccess("<html>oops</html>", MediaType.TEXT_HTML));

		assertThat(reasonOf(call())).isEqualTo(Reason.MALFORMED);
	}

	@Test
	@DisplayName("키가 비어 있으면 호출하지 않고 NO_API_KEY")
	void noApiKey() {
		RestGeminiClient noKeyClient = clientWithKey("  ");

		assertThat(reasonOfCall(noKeyClient)).isEqualTo(Reason.NO_API_KEY);
		server.verify(); // 기대한 요청이 없으므로 요청이 하나라도 나갔다면 실패한다
	}

	@Test
	@DisplayName("실패 로그와 예외 메시지에는 키, 요청·응답 본문이 없고 정해진 항목만 남는다")
	void failureLogHasNoSecrets(CapturedOutput output) {
		server.expect(requestTo(URL))
			.andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(ERROR_BODY));

		GeminiClientException e = catchThrowableOfType(GeminiClientException.class, () -> client.generate(call()));

		assertThat(e.getMessage()).isEqualTo("CLIENT_ERROR");
		assertThat(e.getCause()).isNull();
		assertThat(output.getAll())
			.contains("purpose=interpret", "model=test-model", "reason=CLIENT_ERROR", "status=400", "elapsedMs=")
			.doesNotContain(TEST_KEY, SYSTEM_PROMPT, "비밀 질문 원문", "응답 본문 비밀");
	}

	private Reason reasonOf(GeminiCall call) {
		return catchThrowableOfType(GeminiClientException.class, () -> client.generate(call)).getReason();
	}

	private static Reason reasonOfCall(RestGeminiClient target) {
		return catchThrowableOfType(GeminiClientException.class, () -> target.generate(call())).getReason();
	}

}
