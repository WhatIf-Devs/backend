package com.whatif.domain.ai.service.generation;

import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * 문장 생성 결과.
 *
 * @param texts           필드별 문장. 끝내 검사를 통과하지 못한 필드는 null (Map 값으로 null이 들어간다)
 * @param calls           Gemini를 부른 횟수 (1~3). canRetry가 false이거나 재생성 중 예외가 나면 일찍 멈춘다
 * @param failureReasons  null로 끝난 필드의 마지막 실패 이유 이름 (예: "amount_mismatch", "timeout").
 *                        금액 같은 원문은 들어 있지 않다
 * @param acceptedOutputs 필드 이름 → 그 필드가 통과한 시도의 출력 전체. 실패한 필드는 없다.
 *                        EXPLAIN_ANSWER의 highlightMonths처럼 문장 밖의 값을 꺼낼 때 쓴다 (값 검사는 호출하는 쪽에서)
 */
public record GeneratedText(Map<String, String> texts, int calls, Map<String, String> failureReasons,
	Map<String, JsonNode> acceptedOutputs) {

	public boolean allPassed() {
		return failureReasons.isEmpty();
	}

	// AI 답변 원문이 로그에 찍히지 않게 texts·acceptedOutputs의 내용은 보이지 않는다
	@Override
	public String toString() {
		return "GeneratedText[calls=" + calls + ", failureReasons=" + failureReasons + "]";
	}

}
