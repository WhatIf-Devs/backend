package com.whatif.domain.ai.service.generation;

import java.util.Map;

/**
 * 문장 생성 결과.
 *
 * @param texts           필드별 문장. 끝내 검사를 통과하지 못한 필드는 null (Map 값으로 null이 들어간다)
 * @param calls           Gemini를 부른 횟수 (1~3)
 * @param failureReasons  null로 끝난 필드의 마지막 실패 이유 이름. 금액 같은 원문은 들어 있지 않다
 */
public record GeneratedText(Map<String, String> texts, int calls, Map<String, String> failureReasons) {

	public boolean allPassed() {
		return failureReasons.isEmpty();
	}

}
