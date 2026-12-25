package com.whatif.domain.ai.service.generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.whatif.domain.ai.service.prompt.AiTask;
import com.whatif.domain.ai.service.prompt.PromptLoader;
import com.whatif.domain.ai.service.validation.AllowedNumbers;
import com.whatif.domain.ai.service.validation.AnswerKind;
import com.whatif.global.client.gemini.GeminiCall;
import com.whatif.global.client.gemini.GeminiClient;
import com.whatif.global.client.gemini.GeminiClientException;
import com.whatif.global.client.gemini.GeminiProperties;
import com.whatif.global.client.gemini.GeminiProperties.Mode;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 도커·키 없이 가짜 Gemini로 재생성 규칙을 확인한다. */
class AiTextGeneratorTest {

	private static final String OK_ANSWER = "다음 달부터 월 50만원씩 모으면 12개월 뒤 1,050만원이에요.";
	private static final String OK_SUMMARY = "목표보다 50만원 더 모여요.";
	private static final String WRONG_AMOUNT = "기존보다 130만원 더 쌓여요.";
	private static final String FORBIDDEN = "반드시 목표를 달성해요.";

	private static final AllowedNumbers ALLOWED = new AllowedNumbers(
		Set.of(new BigDecimal("50"), new BigDecimal("1050"), new BigDecimal("120")),
		Set.of(new BigDecimal("105")), Set.of("2027-10"), Set.of(12), Set.of(1, 2));
	private static final Map<String, AnswerKind> CHANGE_FIELDS = fields();

	private final Deque<Object> replies = new ArrayDeque<>();
	private int calls;
	private GeminiCall lastCall;

	private final GeminiClient fakeGemini = call -> {
		calls++;
		lastCall = call;
		Object reply = replies.isEmpty() ? json(WRONG_AMOUNT, FORBIDDEN) : replies.poll();
		if (reply instanceof RuntimeException e) {
			throw e;
		}
		return (String)reply;
	};

	private final AiTextGenerator generator = new AiTextGenerator(fakeGemini, new PromptLoader(),
		new GeminiProperties(Mode.FAKE, null, "http://localhost", "test-model", "test-model",
		Duration.ofSeconds(3), Duration.ofSeconds(20)), JsonMapper.builder().build());

	@Test
	@DisplayName("첫 답이 통과하면 한 번만 부른다")
	void firstAnswerPasses() {
		replies.add(json(OK_ANSWER, OK_SUMMARY));

		GeneratedText result = generate();

		assertThat(result.texts()).containsEntry("answerText", OK_ANSWER).containsEntry("summaryText", OK_SUMMARY);
		assertThat(result.calls()).isEqualTo(1);
		assertThat(result.allPassed()).isTrue();
	}

	@Test
	@DisplayName("계속 실패하면 재생성은 2회까지만 하고(호출 3번) 필드를 null로 돌려준다")
	void stopsAfterTwoRegenerations() {
		GeneratedText result = generate();

		assertThat(calls).isEqualTo(3);
		assertThat(result.calls()).isEqualTo(3);
		assertThat(result.texts()).containsEntry("answerText", null).containsEntry("summaryText", null);
		assertThat(result.failureReasons())
			.containsEntry("answerText", "amount_mismatch")
			.containsEntry("summaryText", "forbidden_phrase");
	}

	@Test
	@DisplayName("두 번째 재생성에서 통과하면 그 문장을 쓴다")
	void passesOnLastRegeneration() {
		replies.add(json(WRONG_AMOUNT, FORBIDDEN));
		replies.add(json(WRONG_AMOUNT, FORBIDDEN));
		replies.add(json(OK_ANSWER, OK_SUMMARY));

		GeneratedText result = generate();

		assertThat(result.calls()).isEqualTo(3);
		assertThat(result.allPassed()).isTrue();
	}

	@Test
	@DisplayName("한 필드만 실패하면 그 필드만 null이고, 먼저 통과한 필드는 바꾸지 않는다")
	void onlyFailedFieldBecomesNull() {
		replies.add(json(OK_ANSWER, FORBIDDEN));
		replies.add(json(WRONG_AMOUNT, FORBIDDEN));
		replies.add(json(WRONG_AMOUNT, FORBIDDEN));

		GeneratedText result = generate();

		assertThat(result.texts()).containsEntry("answerText", OK_ANSWER).containsEntry("summaryText", null);
		assertThat(result.failureReasons()).containsOnlyKeys("summaryText");
	}

	@Test
	@DisplayName("JSON이 아닌 답이나 빈 답은 실패한 시도로 보고 다시 만든다")
	void malformedAnswerIsRetried() {
		replies.add("이건 JSON이 아니에요");
		replies.add(new GeminiClientException(GeminiClientException.Reason.EMPTY));
		replies.add(json(OK_ANSWER, OK_SUMMARY));

		GeneratedText result = generate();

		assertThat(result.calls()).isEqualTo(3);
		assertThat(result.allPassed()).isTrue();
	}

	@Test
	@DisplayName("시간 초과는 다시 만들지 않고 그대로 알린다 (서비스가 AI503_1로 바꾼다)")
	void timeoutIsNotRetried() {
		replies.add(new GeminiClientException(GeminiClientException.Reason.TIMEOUT));

		assertThatThrownBy(this::generate).isInstanceOf(GeminiClientException.class);
		assertThat(calls).isEqualTo(1);
	}

	@Test
	@DisplayName("canRetry가 false면 한 번만 부르고 실패한 필드는 null로 돌려준다")
	void noRetryWhenCanRetryIsFalse() {
		replies.add(json(OK_ANSWER, FORBIDDEN));

		GeneratedText result = generate(() -> false);

		assertThat(calls).isEqualTo(1);
		assertThat(result.calls()).isEqualTo(1);
		assertThat(result.texts()).containsEntry("answerText", OK_ANSWER).containsEntry("summaryText", null);
		assertThat(result.failureReasons()).containsOnly(Map.entry("summaryText", "forbidden_phrase"));
	}

	@Test
	@DisplayName("재생성 1번 뒤 canRetry가 false가 되면 두 번째 호출에서 멈춘다")
	void stopsWhenCanRetryTurnsFalse() {
		Deque<Boolean> retries = new ArrayDeque<>(List.of(true, false));

		GeneratedText result = generate(retries::poll);

		assertThat(calls).isEqualTo(2);
		assertThat(result.calls()).isEqualTo(2);
		assertThat(result.texts()).containsEntry("answerText", null).containsEntry("summaryText", null);
	}

	@Test
	@DisplayName("answerText가 두 번째 시도에서 통과하면 acceptedOutputs에 두 번째 출력이 담긴다")
	void acceptedOutputIsFromPassingAttempt() {
		replies.add(json(WRONG_AMOUNT, OK_SUMMARY));
		replies.add(json(OK_ANSWER, FORBIDDEN));

		GeneratedText result = generate();

		assertThat(result.acceptedOutputs().get("answerText").get("answerText").asString()).isEqualTo(OK_ANSWER);
		assertThat(result.acceptedOutputs().get("summaryText").get("summaryText").asString()).isEqualTo(OK_SUMMARY);
	}

	@Test
	@DisplayName("실패한 필드는 acceptedOutputs에 넣지 않는다")
	void failedFieldIsNotInAcceptedOutputs() {
		replies.add(json(OK_ANSWER, FORBIDDEN));

		GeneratedText result = generate(() -> false);

		assertThat(result.acceptedOutputs()).containsOnlyKeys("answerText");
	}

	@Test
	@DisplayName("EXPLAIN_ANSWER 출력에서 highlightMonths 배열을 꺼낼 수 있다")
	void highlightMonthsCanBeRead() {
		replies.add(JsonMapper.builder().build().writeValueAsString(
			Map.of("answerText", OK_ANSWER, "highlightMonths", List.of("2027-10"))));

		GeneratedText result = generator.generate(AiTask.EXPLAIN_ANSWER, "{}",
			Map.of("answerText", AnswerKind.EXPLAIN_RESULT), ALLOWED, () -> true);

		JsonNode months = result.acceptedOutputs().get("answerText").get("highlightMonths");
		assertThat(months.isArray()).isTrue();
		assertThat(months.get(0).asString()).isEqualTo("2027-10");
	}

	@Test
	@DisplayName("재생성 중 시간 초과가 나면 통과한 필드는 유지하고 나머지는 null, 이유는 timeout")
	void timeoutDuringRegenerationKeepsAcceptedFields() {
		replies.add(json(OK_ANSWER, FORBIDDEN));
		replies.add(new GeminiClientException(GeminiClientException.Reason.TIMEOUT));

		GeneratedText result = generate();

		assertThat(calls).isEqualTo(2);
		assertThat(result.texts()).containsEntry("answerText", OK_ANSWER).containsEntry("summaryText", null);
		assertThat(result.failureReasons()).containsOnly(Map.entry("summaryText", "timeout"));
	}

	@Test
	@DisplayName("Gemini 호출에 thinkingLevel LOW를 넣는다")
	void sendsThinkingLevelLow() {
		replies.add(json(OK_ANSWER, OK_SUMMARY));

		generate();

		assertThat(lastCall.thinkingLevel()).isEqualTo("LOW");
	}

	@Test
	@DisplayName("toString에 답변 문장이 나오지 않는다")
	void toStringHidesAnswerText() {
		replies.add(json(OK_ANSWER, FORBIDDEN));

		String text = generate(() -> false).toString();

		assertThat(text).doesNotContain(OK_ANSWER).doesNotContain("answerText=")
			.contains("calls=1").contains("forbidden_phrase");
	}

	private GeneratedText generate() {
		return generate(() -> true);
	}

	private GeneratedText generate(BooleanSupplier canRetry) {
		return generator.generate(AiTask.EXPLAIN_CHANGE, "{}", CHANGE_FIELDS, ALLOWED, canRetry);
	}

	private static String json(String answerText, String summaryText) {
		return JsonMapper.builder().build().writeValueAsString(
			Map.of("answerText", answerText, "summaryText", summaryText));
	}

	private static Map<String, AnswerKind> fields() {
		Map<String, AnswerKind> fields = new LinkedHashMap<>();
		fields.put("answerText", AnswerKind.CHANGE_ANSWER);
		fields.put("summaryText", AnswerKind.CHANGE_SUMMARY);
		return fields;
	}

}
