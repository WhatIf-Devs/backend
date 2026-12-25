package com.whatif.domain.ai.service.generation;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.springframework.stereotype.Component;

import com.whatif.domain.ai.service.prompt.AiPrompt;
import com.whatif.domain.ai.service.prompt.AiTask;
import com.whatif.domain.ai.service.prompt.PromptLoader;
import com.whatif.domain.ai.service.validation.AllowedNumbers;
import com.whatif.domain.ai.service.validation.AnswerKind;
import com.whatif.domain.ai.service.validation.AnswerValidator;
import com.whatif.domain.ai.service.validation.ValidationResult;
import com.whatif.global.client.gemini.GeminiCall;
import com.whatif.global.client.gemini.GeminiClient;
import com.whatif.global.client.gemini.GeminiClientException;
import com.whatif.global.client.gemini.GeminiProperties;

import lombok.RequiredArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 설명·요약·이름처럼 사람이 읽는 문장을 Gemini로 만들고 검사한다 (정책표 9장).
 * 검사에 실패한 필드만 다시 만들고(최대 2회, 호출은 3번까지), 그래도 실패한 필드는 null로 돌려준다.
 * null이면 FE가 기본 문장을 쓴다. 이미 통과한 필드는 다시 만든 답으로 바꾸지 않는다.
 * 재생성은 매번 canRetry가 true일 때만 하고, 재생성 도중 Gemini 오류가 나면 거기서 멈춘다.
 */
@Component
@RequiredArgsConstructor
public class AiTextGenerator {

	static final int MAX_REGENERATIONS = 2;
	// 생략하면 gemini-4-hydrogen은 high로 동작해 느려질 수 있다. 값은 PR J 시험에서 확정한다
	static final String THINKING_LEVEL = "LOW";

	private final GeminiClient geminiClient;
	private final PromptLoader promptLoader;
	private final GeminiProperties geminiProperties;
	private final JsonMapper jsonMapper;
	// 검증기는 상태가 없는 규칙 모음이라 빈으로 두지 않고 여기서 만든다
	private final AnswerValidator answerValidator = new AnswerValidator();

	/**
	 * @param task     answer 계열 작업 (EXPLAIN_CHANGE, EXPLAIN_ANSWER, SUMMARY, SCENARIO_NAME)
	 * @param userJson Gemini에 넘길 입력 JSON
	 * @param fields   검사할 필드 이름과 종류 (예: answerText → CHANGE_ANSWER)
	 * @param allowed  문장에 써도 되는 숫자
	 * @param canRetry 재생성(두 번째 호출부터) 직전마다 확인한다. false면 멈추고 남은 필드는 null (예: 남은 시간 부족)
	 * @throws GeminiClientException 첫 호출의 키 없음·시간 초과·HTTP 오류. 형식이 깨진 답(EMPTY, MALFORMED)은 다시 만든다.
	 *                               재생성 도중의 오류는 던지지 않고 멈춘다 (통과한 필드는 유지, 나머지는 null)
	 */
	public GeneratedText generate(AiTask task, String userJson, Map<String, AnswerKind> fields,
		AllowedNumbers allowed, BooleanSupplier canRetry) {
		AiPrompt prompt = promptLoader.get(task);
		GeminiCall call = new GeminiCall(task.purpose(), geminiProperties.answerModel(),
			prompt.systemInstruction(), userJson, prompt.responseSchema(), null, THINKING_LEVEL);

		Map<String, String> accepted = new LinkedHashMap<>();
		Map<String, JsonNode> acceptedOutputs = new LinkedHashMap<>();
		Map<String, String> lastFailure = new LinkedHashMap<>();
		int calls = 0;
		while (calls <= MAX_REGENERATIONS && accepted.size() < fields.size()) {
			if (calls > 0 && !canRetry.getAsBoolean()) {
				break;
			}
			calls++;
			JsonNode answer;
			try {
				answer = requestAnswer(call);
			} catch (GeminiClientException e) {
				if (calls == 1) {
					throw e;
				}
				// 재생성 단계의 오류는 남은 필드가 끝내 실패한 것으로 본다 (02 change는 그 필드만 null인 성공 응답)
				String reason = e.getReason().name().toLowerCase(Locale.ROOT);
				fields.keySet().stream()
					.filter(name -> !accepted.containsKey(name))
					.forEach(name -> lastFailure.put(name, reason));
				break;
			}
			for (Map.Entry<String, AnswerKind> field : fields.entrySet()) {
				if (accepted.containsKey(field.getKey())) {
					continue;
				}
				String text = textOf(answer, field.getKey());
				ValidationResult result = answerValidator.validate(text, allowed, field.getValue());
				if (result.passed()) {
					accepted.put(field.getKey(), text);
					acceptedOutputs.put(field.getKey(), answer);
					lastFailure.remove(field.getKey());
				} else {
					lastFailure.put(field.getKey(), firstReason(result));
				}
			}
		}

		Map<String, String> texts = new LinkedHashMap<>();
		fields.keySet().forEach(name -> texts.put(name, accepted.get(name)));
		return new GeneratedText(texts, calls, lastFailure, acceptedOutputs);
	}

	// 빈 답이나 JSON이 아닌 답은 실패한 시도로 보고 다시 만든다. null이면 모든 필드가 이번 시도에서 실패한다
	private JsonNode requestAnswer(GeminiCall call) {
		try {
			return jsonMapper.readTree(geminiClient.generate(call));
		} catch (GeminiClientException e) {
			if (e.getReason() == GeminiClientException.Reason.EMPTY
				|| e.getReason() == GeminiClientException.Reason.MALFORMED) {
				return null;
			}
			throw e;
		} catch (JacksonException e) {
			return null;
		}
	}

	private static String textOf(JsonNode answer, String field) {
		if (answer == null || !answer.isObject()) {
			return null;
		}
		JsonNode value = answer.get(field);
		return value != null && value.isString() ? value.asString() : null;
	}

	// 로그에 남길 수 있게 이유 이름만 꺼낸다 ("amount_mismatch:130만원" → "amount_mismatch")
	private static String firstReason(ValidationResult result) {
		String reason = result.reasons().getFirst();
		int colon = reason.indexOf(':');
		return colon < 0 ? reason : reason.substring(0, colon);
	}

}
