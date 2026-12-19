package com.whatif.domain.ai.service.prompt;

/**
 * Gemini에 맡기는 작업 5가지. 작업마다 시스템 지시문과 출력 스키마가 정해져 있다.
 * 설명(explain)은 지시문 하나를 쓰고, 새 버전을 만들었는지에 따라 스키마만 다르다.
 */
public enum AiTask {

	INTERPRET("interpret", "interpret"),
	EXPLAIN_CHANGE("explain", "explain-change"),
	EXPLAIN_ANSWER("explain", "explain-answer"),
	SUMMARY("summary", "summary"),
	SCENARIO_NAME("scenario-name", "scenario-name");

	private final String promptName;
	private final String schemaName;

	AiTask(String promptName, String schemaName) {
		this.promptName = promptName;
		this.schemaName = schemaName;
	}

	/** Gemini 호출의 purpose 값이자 로그에 남기는 이름. */
	public String purpose() {
		return schemaName;
	}

	String promptPath() {
		return "ai/prompts/" + promptName + ".system.txt";
	}

	String schemaPath() {
		return "ai/schema/gemini/" + schemaName + ".response-schema.json";
	}

}
