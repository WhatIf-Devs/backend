package com.whatif.global.client.gemini;

import java.util.Objects;

/**
 * Gemini 호출 한 번의 입력.
 *
 * @param purpose        로그·가짜 모드에서 쓰는 호출 목적 (예: "interpret")
 * @param responseSchema 출력 스키마 JSON 문자열. null이면 보내지 않는다
 * @param temperature    null이면 모델 기본값
 * @param thinkingLevel  null이면 보내지 않는다 (예: "low")
 */
public record GeminiCall(
	String purpose,
	String model,
	String systemPrompt,
	String userJson,
	String responseSchema,
	Double temperature,
	String thinkingLevel
) {

	public GeminiCall {
		Objects.requireNonNull(purpose, "purpose");
		Objects.requireNonNull(model, "model");
		Objects.requireNonNull(systemPrompt, "systemPrompt");
		Objects.requireNonNull(userJson, "userJson");
	}

	// 사용자 입력이 든 프롬프트가 로그에 찍히지 않게 글자 수만 보인다
	@Override
	public String toString() {
		return "GeminiCall[purpose=" + purpose + ", model=" + model
			+ ", systemPromptLength=" + systemPrompt.length() + ", userJsonLength=" + userJson.length() + "]";
	}

}
