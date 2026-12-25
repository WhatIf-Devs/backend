package com.whatif.global.client.gemini;

import lombok.Getter;

/**
 * Gemini 호출 실패. 결과 코드(AI503_1 등)로 바꾸는 일은 호출한 도메인 서비스가 한다.
 * 메시지에는 Reason 이름만 넣고 원인 예외도 담지 않는다. HTTP 오류 예외에는 응답 본문이 들어 있기 때문이다.
 */
@Getter
public class GeminiClientException extends RuntimeException {

	public enum Reason {
		NO_API_KEY,   // GEMINI_API_KEY가 비어 있음
		TIMEOUT,      // 연결 또는 읽기 시간 초과
		CLIENT_ERROR, // 4xx (요청 형식, 키 오류, 한도 초과 429 포함)
		SERVER_ERROR, // 5xx, 연결 실패 등 그 밖의 통신 오류
		EMPTY,        // candidates가 없거나 text가 비어 있음
		MALFORMED     // 응답 또는 모델이 낸 text가 JSON이 아님
	}

	private final Reason reason;

	public GeminiClientException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

}
