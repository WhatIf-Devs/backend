package com.whatif.domain.ai.service.validation;

import java.util.Arrays;

/**
 * 검증할 AI 문장의 종류. 종류마다 최대 문장 수와 최대 글자 수가 달라요.
 * 값은 ai/tests/reference/validate_answer.py 의 LIMITS 와 같아요.
 */
public enum AnswerKind {

	CHANGE_ANSWER("change.answerText", 2, 120),
	CHANGE_SUMMARY("change.summaryText", 1, 80),
	EXPLAIN_RESULT("explainResult", 3, 160),
	EXPLAIN_TERM("explainTerm", 3, 160),
	SUMMARY("summary", 1, 80),
	SCENARIO_NAME("scenarioName", null, 30);

	private final String key;
	private final Integer maxSentences;
	private final int maxLength;

	AnswerKind(String key, Integer maxSentences, int maxLength) {
		this.key = key;
		this.maxSentences = maxSentences;
		this.maxLength = maxLength;
	}

	public String key() {
		return key;
	}

	/** 문장 수 제한이 없으면 null 이에요. */
	public Integer maxSentences() {
		return maxSentences;
	}

	public int maxLength() {
		return maxLength;
	}

	public static AnswerKind fromKey(String key) {
		return Arrays.stream(values())
			.filter(kind -> kind.key.equals(key))
			.findFirst()
			.orElseThrow(() -> new IllegalArgumentException("알 수 없는 문장 종류: " + key));
	}

}
